package org.tabletopbanker.engine

import org.tabletopbanker.engine.Account.Bank
import org.tabletopbanker.engine.Account.Pot
import kotlin.math.abs

/** Ends a decision early. It never leaves this module. */
internal class Stopped(val decision: Decision) : Exception(null, null, false, false)

/** Works out what one [command] does to the game, or why it cannot happen. Nothing here changes [state]. */
internal class Rules(
    private val state: GameState,
    private val command: Command,
    /** The host's clock. */
    private val at: Long,
    private val recent: List<Event>,
    private val log: List<Entry>,
) {
    private val board = state.board

    fun events(): List<Event> {
        val me = state.player(command.by) ?: refuse("That player is not in this game.")
        if (command.id.length !in 1..LONGEST_ID) refuse("That command has no usable id.")
        if (state.winner != null) refuse("The game is over.")
        // A banker who is out still runs the bank.
        val runningTheBank = me.id == state.banker && when (val action = command.action) {
            is LeaveGame -> action.player != me.id
            is HandOverBank, EndGame -> true
            else -> false
        }
        if (me.out && command.action !is Approve && command.action !is Decline && !runningTheBank) refuse("You are out of the game.")
        return when (val action = command.action) {
            is BankAction -> askBank(me, action)
            is Payment -> {
                val payments = payments(me, action)
                afford(me, payments)
                if (action is PayRent) warnUnlessOverridden(paidAlready(me, action.property) + billedAlready(me, action.property))
                payments
            }
            is ChargeRent -> chargeRent(me, action)
            is AskForMoney -> askForMoney(me, action)
            UseReleaseCard -> useReleaseCard(me)
            is Approve -> approve(request(action.request))
            is Decline -> decline(request(action.request))
            is Withdraw -> withdraw(me, request(action.request))
            is GoBankrupt -> goBankrupt(me, action.debt)
            is Bid -> bid(me, action)
            is OfferTrade -> offerTrade(me, action)
            is Undo -> undo(me, action)
            is HandOverBank -> {
                if (me.id != state.banker) refuse("Only the banker can do that.")
                state.newBanker(other(me, action.to).id)
            }
        }
    }

    // The bank

    private class BankResult(val events: List<Event>, val warnings: List<String> = emptyList())

    private fun askBank(me: Player, action: BankAction): List<Event> {
        val result = bank(me, action)
        warnUnlessOverridden(result.warnings)
        // These end the game for someone, so a person always decides.
        val automatic = state.settings.automaticBank && action !is LeaveGame && action !is EndGame
        if (automatic || me.id == state.banker) return result.events
        return listOf(newRequest(me, Ask.OfBank(action), result.warnings))
    }

    private fun bank(player: Player, action: BankAction): BankResult = when (action) {
        CollectPayday -> {
            if (state.settings.payday == 0L) refuse("This game has no payday.")
            BankResult(move(Bank, player.account, state.settings.payday, Reason.PAYDAY))
        }
        is CollectFromBank -> {
            checkAmount(action.amount)
            BankResult(move(Bank, player.account, action.amount, Reason.FROM_BANK, note = checkNote(action.note)))
        }
        CollectPot -> {
            if (state.pot == 0L) refuse("The centre pot is empty.")
            BankResult(move(Pot, player.account, state.pot, Reason.POT))
        }
        KeepReleaseCard -> {
            if (state.players.sumOf { it.releaseCards } >= board.releaseCards) refuse("Players already hold every release card.")
            BankResult(listOf(ReleaseCardsMoved(null, player.id, 1)))
        }
        is Buy -> buy(player, action)
        is SetLevel -> setLevel(player, action)
        is Mortgage -> mortgage(player, action)
        is PayOffMortgage -> payOffMortgage(player, action)
        is StartAuction -> {
            val property = property(action.property)
            checkForSale(property)
            BankResult(auction(listOf(property.id)))
        }
        is LeaveGame -> {
            if (action.player != player.id && player.id != state.banker) refuse("Only the banker can take someone else out.")
            val leaving = state.player(action.player) ?: refuse("That player is not in this game.")
            if (leaving.out) refuse("${leaving.name} is out of the game.")
            if (state.setAside(leaving.id) > 0) refuse("${leaving.name} has a bid in the auction. Wait for it to finish.")
            BankResult(retire(leaving, null, Reason.LEFT, PlayerLeft(leaving.id), action.auction))
        }
        EndGame -> {
            if (state.auction != null) refuse("Wait for the auction to finish.")
            BankResult(listOf(GameWon(state.richest())))
        }
    }

    private fun checkForSale(property: Property) {
        state.holdings[property.id]?.let { refuse("${name(it.owner)} already owns ${property.name}.") }
        if (state.auction?.property == property.id) refuse("${property.name} is being auctioned now.")
        if (property.id in state.auctionQueue) refuse("${property.name} is waiting to be auctioned.")
    }

    /** Starts the first one now if nothing is being auctioned, and queues the rest. */
    private fun auction(properties: List<String>): List<Event> = properties.mapIndexed { index, property ->
        if (index == 0 && state.auction == null) AuctionStarted(property, at + Game.AUCTION_MS) else AuctionQueued(property)
    }

    private fun buy(player: Player, action: Buy): BankResult {
        val property = property(action.property)
        checkForSale(property)
        val payment = move(player.account, Bank, property.price, Reason.PURCHASE, property.id)
        afford(player, payment)
        return BankResult(payment + PropertyMoved(property.id, null, player.id))
    }

    private fun setLevel(player: Player, action: SetLevel): BankResult {
        if (action.level !in 0..Board.HOTEL) refuse("A street has no buildings, 1 to 4 houses, or a hotel.")
        if (action.streets.isEmpty() || action.streets.toSet().size != action.streets.size) refuse("Choose each street once.")
        val streets = action.streets.map { property(it) }
        val set = streets.first().set ?: refuse("You can only build on streets.")
        if (streets.any { it.set?.id != set.id }) refuse("Choose streets from one set.")
        val changes = streets.map { street ->
            val holding = holding(player, street)
            if (holding.mortgaged) refuse("${street.name} is mortgaged.")
            LevelChanged(street.id, holding.level, action.level)
        }.filter { it.from != it.to }
        if (changes.isEmpty()) refuse("Nothing would change.")
        val building = changes.first().to > changes.first().from
        if (changes.any { (it.to > it.from) != building }) refuse("Build and sell in separate requests.")

        val money = changes.flatMap {
            val buildings = abs(it.to - it.from)
            if (building) move(player.account, Bank, buildings * set.buildCost.toLong(), Reason.BUILDING, it.property)
            else move(Bank, player.account, buildings * property(it.property).buildingSale, Reason.SALE, it.property)
        }
        if (building) afford(player, money)
        return BankResult(money + changes, buildingWarnings(player, set, changes, building))
    }

    private fun buildingWarnings(player: Player, set: StreetSet, changes: List<LevelChanged>, building: Boolean) = buildList {
        val after = changes.fold(state) { state, change -> state.after(change) }
        val mine = set.streets.mapNotNull { street -> after.holdings[street.id]?.takeIf { it.owner == player.id } }
        if (building && mine.size < set.streets.size) add("${player.name} does not own the whole ${set.name} set.")
        if (building && mine.any { it.mortgaged }) add("Part of the ${set.name} set is mortgaged.")
        if (mine.maxOf { it.level } - mine.minOf { it.level } > 1) add("The ${set.name} set would not be built evenly.")
        // Swapping a hotel for houses can run out too, so this covers selling as well.
        if (after.housesLeft < 0 && after.housesLeft < state.housesLeft) add("The bank only has ${maxOf(0, state.housesLeft)} houses left.")
        if (after.hotelsLeft < 0 && after.hotelsLeft < state.hotelsLeft) add("The bank only has ${maxOf(0, state.hotelsLeft)} hotels left.")
    }

    private fun mortgage(player: Player, action: Mortgage): BankResult {
        val property = property(action.property)
        val holding = holding(player, property)
        if (holding.mortgaged) refuse("${property.name} is already mortgaged.")
        if (holding.level > 0) refuse("Sell the buildings on ${property.name} first.")
        val built = property.set?.streets.orEmpty().any { street ->
            state.holdings[street.id]?.let { it.owner == player.id && it.level > 0 } ?: false
        }
        return BankResult(
            move(Bank, player.account, property.mortgage, Reason.MORTGAGE, property.id) + MortgageChanged(property.id, true),
            if (built) listOf("The ${property.set?.name} set still has buildings.") else emptyList(),
        )
    }

    private fun payOffMortgage(player: Player, action: PayOffMortgage): BankResult {
        val property = property(action.property)
        if (!holding(player, property).mortgaged) refuse("${property.name} is not mortgaged.")
        val payment = move(player.account, Bank, property.payOff, Reason.MORTGAGE_PAID_OFF, property.id)
        afford(player, payment)
        return BankResult(payment + MortgageChanged(property.id, false))
    }

    // Payments between players, the pot and the bank

    /** Does not check that the player has enough, because a bankrupt player needs to know what they owe. */
    private fun payments(me: Player, payment: Payment): List<MoneyMoved> = when (payment) {
        is Pay -> {
            checkAmount(payment.amount)
            if (payment.to.isEmpty() || payment.to.toSet().size != payment.to.size) refuse("Choose each person to pay once.")
            val note = checkNote(payment.note)
            payment.to.flatMap { to ->
                when (to) {
                    Bank -> Unit
                    Pot -> if (!state.settings.centrePot) refuse("This game has no centre pot.")
                    is Account.Player -> other(me, to.id)
                }
                move(me.account, to, payment.amount, Reason.OTHER, note = note)
            }
        }
        is PayFee -> {
            val fee = board.fees.find { it.name == payment.name } ?: refuse("The board has no fee with that name.")
            move(me.account, feesGoTo, fee.amount.toLong(), Reason.FEE, note = fee.name)
        }
        is PayRepairs -> {
            if (payment.perHouse !in 0..MOST_MONEY || payment.perHotel !in 0..MOST_MONEY) refuse(AMOUNT_HELP)
            val levels = state.ownedBy(me.id).values.map { it.level }
            val total = levels.sumOf { if (it == Board.HOTEL) payment.perHotel else it * payment.perHouse }
            if (total == 0L) refuse("There is nothing to repair.")
            move(me.account, feesGoTo, total, Reason.REPAIRS)
        }
        is PayRent -> {
            val property = property(payment.property)
            val holding = state.holdings[property.id] ?: refuse("Nobody owns ${property.name}.")
            if (holding.owner == me.id) refuse("You own ${property.name}.")
            move(me.account, Account.Player(holding.owner), rent(property, holding, payment.dice, payment.card), Reason.RENT, property.id)
        }
    }

    private val feesGoTo: Account get() = if (state.settings.centrePot) Pot else Bank

    private fun rent(property: Property, holding: Holding, dice: Int?, card: Boolean): Long {
        if (holding.mortgaged) refuse("${property.name} is mortgaged, so there is no rent.")
        val group = property.group.count { state.holdings[it]?.owner == holding.owner }
        return when (property.kind) {
            Property.Kind.STREET -> {
                if (card) refuse("Cards only change the rent for transport and utilities.")
                val rent = property.rents[holding.level].toLong()
                if (holding.level == 0 && group == property.group.size) rent * board.fullSetMultiplier else rent
            }
            Property.Kind.TRANSPORT -> property.rents[group - 1].toLong() * if (card) 2 else 1
            Property.Kind.UTILITY -> {
                if (dice == null || dice !in 2..12) refuse("Enter the dice total, from 2 to 12.")
                dice.toLong() * if (card) property.rents.last() else property.rents[group - 1]
            }
        }
    }

    // A bill and a payment for the same visit can cross, so ask before taking both.

    private fun paidAlready(payer: Player, property: String): List<String> {
        val paid = recent.any { it is MoneyMoved && it.reason == Reason.RENT && it.property == property && it.from == payer.account }
        return if (paid) listOf("${payer.name} paid rent on ${property(property).name} less than 2 minutes ago.") else emptyList()
    }

    private fun billedAlready(payer: Player, property: String): List<String> {
        val bill = state.requests.find { (it.ask as? Ask.OfPlayer)?.let { ask -> ask.from == payer.id && ask.property == property } ?: false }
        return if (bill == null) emptyList() else listOf("${name(bill.by)} has already sent ${payer.name} a bill for this. Answer that instead, or you could pay twice.")
    }

    // Asking other players for money

    private fun chargeRent(me: Player, action: ChargeRent): List<Event> {
        val property = property(action.property)
        val amount = rent(property, holding(me, property), action.dice, action.card)
        val payer = other(me, action.from)
        warnUnlessOverridden(paidAlready(payer, property.id))
        return listOf(newRequest(me, Ask.OfPlayer(payer.id, amount, Reason.RENT, property.id)))
    }

    private fun askForMoney(me: Player, action: AskForMoney): List<Event> {
        checkAmount(action.amount)
        if (action.from.isEmpty() || action.from.toSet().size != action.from.size) refuse("Choose each player to ask once.")
        val note = checkNote(action.note)
        return action.from.mapIndexed { index, id ->
            newRequest(me, Ask.OfPlayer(other(me, id).id, action.amount, Reason.OTHER, note = note), number = state.nextRequest + index)
        }
    }

    private fun newRequest(me: Player, ask: Ask, warnings: List<String> = emptyList(), number: Int = state.nextRequest): RequestMade {
        if (state.requests.any { it.by == me.id && it.ask == ask }) refuse("You are already waiting for an answer to that.")
        return RequestMade(Request(number, me.id, ask, warnings))
    }

    private fun approve(request: Request): List<Event> {
        checkCanAnswer(request)
        val asker = checkNotNull(state.player(request.by))
        val events = when (val ask = request.ask) {
            is Ask.OfBank -> {
                // The game may have moved on since they asked, so check it all again.
                val result = bank(asker, ask.action)
                warnUnlessOverridden(result.warnings - request.warnings.toSet())
                result.events
            }
            is Ask.OfPlayer -> {
                val payer = checkNotNull(state.player(ask.from))
                val payment = move(payer.account, asker.account, ask.amount, ask.reason, ask.property, ask.note)
                afford(payer, payment)
                if (ask.reason == Reason.RENT) warnUnlessOverridden(paidAlready(payer, checkNotNull(ask.property)))
                payment
            }
            is Ask.Trade -> {
                val trade = trade(asker, checkNotNull(state.player(ask.with)), ask.give, ask.get)
                warnUnlessOverridden(trade.warnings - request.warnings.toSet())
                trade.events
            }
            is Ask.ToUndo -> {
                val reversal = reversal(ask.entry)
                if (ask.waitingFor != listOf(command.by)) return listOf(UndoAgreed(request.id, command.by))
                reversal.events()
            }
        }
        return events + RequestClosed(request.id, Outcome.APPROVED)
    }

    private fun decline(request: Request): List<Event> {
        checkCanAnswer(request)
        return listOf(RequestClosed(request.id, Outcome.DECLINED))
    }

    private fun withdraw(me: Player, request: Request): List<Event> {
        if (request.by != me.id) refuse("Only the player who asked can take it back.")
        return listOf(RequestClosed(request.id, Outcome.WITHDRAWN))
    }

    private fun checkCanAnswer(request: Request) {
        when (val ask = request.ask) {
            is Ask.OfBank -> if (command.by != state.banker) refuse("Only the banker can answer that.")
            is Ask.OfPlayer -> if (command.by != ask.from) refuse("Only ${name(ask.from)} can answer that.")
            is Ask.Trade -> if (command.by != ask.with) refuse("Only ${name(ask.with)} can answer that.")
            is Ask.ToUndo -> if (command.by !in ask.waitingFor) refuse("Nobody is waiting for your answer to that.")
        }
    }

    // Auctions

    private fun bid(me: Player, action: Bid): List<Event> {
        val auction = state.auction?.takeIf { it.property == action.property && at < it.endsAt } ?: refuse("That auction is over.")
        checkAmount(action.amount)
        if (auction.bidder == me.id) refuse("You already have the highest bid.")
        if (action.amount <= auction.bid) refuse("${name(checkNotNull(auction.bidder))} has already bid ${auction.bid}.")
        if (action.amount > me.cash) refuse("You only have ${me.cash}.")
        return listOf(BidMade(me.id, action.amount, maxOf(auction.endsAt, at + Game.ANSWER_MS)))
    }

    // Trades

    private fun offerTrade(me: Player, action: OfferTrade): List<Event> {
        val with = other(me, action.to)
        val answered = action.answering?.let { id ->
            request(id).also { if (it.by != with.id || (it.ask as? Ask.Trade)?.with != me.id) refuse("That trade is not yours to answer.") }
        }
        if (action.give.cash > me.cash) refuse("You only have ${me.cash}.")
        val warnings = trade(me, with, action.give, action.get, now = false).warnings
        warnUnlessOverridden(warnings)
        val offer = newRequest(me, Ask.Trade(with.id, action.give, action.get), warnings)
        return if (answered == null) listOf(offer) else listOf(RequestClosed(answered.id, Outcome.COUNTERED), offer)
    }

    /** [give] goes from [me] to [with], and [get] comes back. The money only has to be there when it happens [now]. */
    private fun trade(me: Player, with: Player, give: Side, get: Side, now: Boolean = true): BankResult {
        if (give.isEmpty && get.isEmpty) refuse("Choose something to trade.")
        if (give.cash > 0 && get.cash > 0) refuse("Only one side of a trade can pay cash.")
        val events = side(me, with, give, now) + side(with, me, get, now)
        val sets = (give.properties + get.properties).mapNotNull { property(it).set }.distinctBy { it.id }
        val built = sets.filter { set -> set.streets.any { (state.holdings[it.id]?.level ?: 0) > 0 } }
        return BankResult(events, built.map { "The ${it.name} set has buildings. They stay on their streets." })
    }

    private fun side(from: Player, to: Player, side: Side, now: Boolean): List<Event> {
        if (side.cash !in 0..MOST_MONEY) refuse(AMOUNT_HELP)
        if (side.properties.toSet().size != side.properties.size) refuse("Choose each property once.")
        if (side.releaseCards !in 0..from.releaseCards) refuse("${from.name} does not have that many release cards.")
        val payment = move(from.account, to.account, side.cash, Reason.TRADE)
        if (now) afford(from, payment)
        return buildList {
            addAll(payment)
            for (id in side.properties) {
                holding(from, property(id))
                add(PropertyMoved(id, from.id, to.id))
            }
            if (side.releaseCards > 0) add(ReleaseCardsMoved(from.id, to.id, side.releaseCards))
        }
    }

    // Undo

    private fun undo(me: Player, action: Undo): List<Event> {
        val reversal = reversal(action.entry)
        val bankAgrees = reversal.withBank && !state.settings.automaticBank
        if (me.id !in reversal.affected && !(reversal.withBank && me.id == state.banker)) refuse("Only the players it affects can undo that.")
        if (state.requests.any { (it.ask as? Ask.ToUndo)?.entry == action.entry }) refuse("Someone has already asked to undo that.")
        val waitingFor = (reversal.affected + if (bankAgrees) setOf(state.banker) else emptySet()) - me.id
        if (waitingFor.isEmpty()) return reversal.events()
        return listOf(newRequest(me, Ask.ToUndo(action.entry, waitingFor.toList(), reversal.money, reversal.properties)))
    }

    private fun reversal(number: Int): Reversal {
        val entry = log.getOrNull(number) ?: refuse("There is nothing to undo there.")
        val reversal = Reversal(state, entry)
        reversal.problem()?.let { refuse(it) }
        return reversal
    }

    // Everything else

    private fun useReleaseCard(me: Player): List<Event> {
        if (me.releaseCards == 0) refuse("You have no release card.")
        return listOf(ReleaseCardsMoved(me.id, null, 1))
    }

    private fun goBankrupt(me: Player, debt: Debt): List<Event> {
        if (state.setAside(me.id) > 0) refuse(WAIT_FOR_AUCTION)
        val owed = when (debt) {
            is Debt.Owed -> {
                // Otherwise a player could invent a debt to hand everything to a friend.
                if ((debt.payment as? Pay)?.to?.any { it is Account.Player } == true) refuse("Ask them to send you a bill first.")
                payments(me, debt.payment)
            }
            is Debt.Bill -> {
                val request = request(debt.request)
                val ask = request.ask as? Ask.OfPlayer
                if (ask?.from != me.id) refuse("That bill is not yours.")
                move(me.account, Account.Player(request.by), ask.amount, ask.reason)
            }
        }
        val owedTo = owed.map { it.to }.distinct().singleOrNull() ?: refuse("Pay each person separately first.")
        val total = owed.sumOf { it.amount }
        val worth = me.cash + state.couldRaise(me.id)
        if (worth >= total) refuse("You can still pay this. You have ${me.cash} and could raise ${state.couldRaise(me.id)}.")

        val heir = (owedTo as? Account.Player)?.id
        return retire(me, heir, Reason.BANKRUPTCY, PlayerOut(me.id, owedTo), auction = true)
    }

    /** Takes [player] out of the game. Everything goes to [heir], or to the bank if that is null. */
    private fun retire(player: Player, heir: PlayerId?, reason: Reason, out: Event, auction: Boolean): List<Event> {
        val estate = state.ownedBy(player.id).flatMap { (property, holding) ->
            if (heir != null) return@flatMap listOf(PropertyMoved(property, player.id, heir))
            buildList<Event> {
                if (holding.level > 0) add(LevelChanged(property, holding.level, 0))
                if (holding.mortgaged) add(MortgageChanged(property, false))
                add(PropertyMoved(property, player.id, null))
            }
        }
        val answering = (command.action as? Approve)?.request
        val involved = state.requests.filter { it.id != answering }.filter {
            it.by == player.id || when (val ask = it.ask) {
                is Ask.OfBank -> false
                is Ask.OfPlayer -> ask.from == player.id
                is Ask.Trade -> ask.with == player.id
                // Nobody can undo something that involves a player who is out.
                is Ask.ToUndo -> player.id in Reversal(state, log[ask.entry]).affected
            }
        }
        val left = state.players.filter { !it.out && it.id != player.id }
        return buildList {
            addAll(move(player.account, if (heir != null) Account.Player(heir) else Bank, player.cash, reason))
            addAll(estate)
            if (player.releaseCards > 0) add(ReleaseCardsMoved(player.id, heir, player.releaseCards))
            involved.forEach { add(RequestClosed(it.id, Outcome.CANCELLED)) }
            add(out)
            if (left.size == 1) add(GameWon(left.single().id)) else if (heir == null && auction) addAll(auction(state.ownedBy(player.id).keys.toList()))
        }
    }

    // Checks shared by the rules above

    private val Player.account get() = Account.Player(id)

    private fun move(from: Account, to: Account, amount: Long, reason: Reason, property: String? = null, note: String = "") =
        if (amount == 0L) emptyList() else listOf(MoneyMoved(from, to, amount, reason, property, note))

    private fun afford(player: Player, payments: List<MoneyMoved>) {
        val total = payments.sumOf { it.amount }
        if (total <= player.cash - state.setAside(player.id)) return
        if (total <= player.cash) refuse(if (player.id == command.by) WAIT_FOR_AUCTION else "${player.name} has a bid in the auction. Wait for it to finish.")
        if (player.id != command.by) refuse("${player.name} does not have enough money for that now.")
        throw Stopped(Decision.CannotPay(total, player.cash, state.couldRaise(player.id)))
    }

    private fun property(id: String): Property = board.properties[id] ?: refuse("The board has no property called $id.")

    private fun holding(player: Player, property: Property): Holding =
        state.holdings[property.id]?.takeIf { it.owner == player.id } ?: refuse("${player.name} does not own ${property.name}.")

    private fun other(me: Player, id: PlayerId): Player {
        val player = state.player(id) ?: refuse("That player is not in this game.")
        if (player.id == me.id) refuse("Choose someone other than yourself.")
        if (player.out) refuse("${player.name} is out of the game.")
        return player
    }

    private fun request(id: Int): Request = state.requests.find { it.id == id } ?: refuse("That request has already been dealt with.")

    private fun name(id: PlayerId) = state.player(id)?.name ?: id

    private fun checkAmount(amount: Long) {
        if (amount !in 1..MOST_MONEY) refuse(AMOUNT_HELP)
    }

    private fun checkNote(note: String): String {
        if (note.length > LONGEST_NOTE) refuse("Keep the note under $LONGEST_NOTE letters.")
        return note.trim()
    }

    private fun warnUnlessOverridden(warnings: List<String>) {
        if (warnings.isNotEmpty() && !command.override) throw Stopped(Decision.Warned(warnings))
    }

    private fun refuse(reason: String): Nothing = throw Stopped(Decision.Refused(reason))

    companion object {
        const val MOST_MONEY = 1_000_000L
        private const val AMOUNT_HELP = "Enter an amount from 1 to $MOST_MONEY."
        private const val WAIT_FOR_AUCTION = "Your bid is set aside until the auction finishes. Try again then."
        private const val LONGEST_NOTE = 60
        private const val LONGEST_ID = 64
    }
}
