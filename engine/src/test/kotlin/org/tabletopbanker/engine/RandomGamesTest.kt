package org.tabletopbanker.engine

import kotlinx.serialization.json.Json
import kotlin.random.Random
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Plays games of random commands, sensible and not, and checks after each one that the books still balance. */
class RandomGamesTest {
    private val properties = testBoard.properties.keys.toList()
    private val accepted = mutableMapOf<KClass<out Action>, Int>()
    private var finished = 0
    private var bankruptcies = 0
    private var refusals = 0
    private var auctionsWon = 0
    private var trades = 0
    private var undone = 0

    @Test
    fun moneyAlwaysBalances() {
        repeat(GAMES) { seed ->
            try {
                play(Random(seed), saved = seed % 50 == 0)
            } catch (problem: Throwable) {
                throw AssertionError("Game $seed: ${problem.message}", problem)
            }
        }
        println("$GAMES games: ${accepted.values.sum()} accepted, $refusals refused, $bankruptcies bankruptcies, $finished finished")
        // A rule the random players never manage to use would not really be tested here.
        val all = setOf(
            CollectPayday::class, CollectFromBank::class, CollectPot::class, KeepReleaseCard::class, Buy::class, SetLevel::class,
            Mortgage::class, PayOffMortgage::class, Pay::class, PayFee::class, PayRepairs::class, PayRent::class, ChargeRent::class,
            AskForMoney::class, UseReleaseCard::class, Approve::class, Decline::class, Withdraw::class, GoBankrupt::class,
            LeaveGame::class, EndGame::class, HandOverBank::class, StartAuction::class, Bid::class, OfferTrade::class, Undo::class,
        )
        for (action in all) assertTrue(accepted.getOrDefault(action, 0) >= 100, "${action.simpleName}: ${accepted[action]}")
        println("$auctionsWon auctions won, $trades trades for cash, $undone undone")
        assertTrue(minOf(auctionsWon, trades, undone) >= 100, "Too few to test.")
        assertTrue(finished >= 100, "Only $finished games finished.")
    }

    private fun play(random: Random, saved: Boolean) {
        val ids = listOf(ANN, BEN, CAT, "dan").take(random.nextInt(2, 5))
        val settings = Settings(random.nextLong(200, 1500), 100, centrePot = random.nextBoolean(), automaticBank = random.nextBoolean())
        val board = testBoard.copy(houses = random.nextInt(5, 31), hotels = random.nextInt(1, 11))
        val game = Game.start(board, settings, ids.map { NewPlayer(it, it) }, ANN, at = 0)
        repeat(COMMANDS) { turn ->
            val clock = turn * 2500L
            val auctioned = game.state
            game.settle(clock)?.let {
                checkBooks(auctioned, game.state, it)
                if (game.state.lastAuction?.winner != null) auctionsWon++
            }
            val before = game.state
            val by = ids.random(random)
            val command = Command("t$turn", by, action(random, before, ids, by, game.log.size), override = random.nextInt(3) > 0)
            when (val decision = game.submit(command, clock)) {
                is Decision.Accepted -> {
                    accepted.merge(command.action::class, 1, Int::plus)
                    if (command.action is GoBankrupt) bankruptcies++
                    if (decision.entry.events.any { it is Undone }) undone++
                    if (decision.entry.events.any { it is MoneyMoved && it.reason == Reason.TRADE }) trades++
                    checkBooks(before, game.state, decision.entry)
                }
                else -> {
                    refusals++
                    assertEquals(before, game.state)
                }
            }
            check(game.state)
        }
        if (game.state.winner != null) finished++
        assertEquals(game.state, Game.replay(game.log).state)
        if (saved) assertEquals(ids.toSet(), Statistics.of(game.log).standings.map { it.player }.toSet())
        if (saved) assertEquals(game.log, Json.decodeFromString<List<Entry>>(Json.encodeToString(game.log)))
    }

    /** Adds up the events separately, without using the engine's own arithmetic. */
    private fun checkBooks(before: GameState, after: GameState, entry: Entry) {
        val moved = entry.events.filterIsInstance<MoneyMoved>()
        fun change(account: Account) = moved.sumOf { (if (it.to == account) it.amount else 0) - (if (it.from == account) it.amount else 0) }
        assertEquals(before.bank + change(Account.Bank), after.bank)
        assertEquals(before.pot + change(Account.Pot), after.pot)
        for (player in before.players) assertEquals(player.cash + change(Account.Player(player.id)), after.player(player.id)!!.cash)
    }

    private fun check(state: GameState) {
        assertEquals(0, state.bank + state.pot + state.players.sumOf { it.cash }, "Money appeared or disappeared.")
        assertTrue(state.pot >= 0)
        assertTrue(state.settings.centrePot || state.pot == 0L)
        for (player in state.players) {
            assertTrue(player.cash >= 0 && player.releaseCards >= 0, "$player")
            if (player.out) assertTrue(player.cash == 0L && player.releaseCards == 0 && state.ownedBy(player.id).isEmpty(), "$player")
        }
        assertTrue(state.players.sumOf { it.releaseCards } <= state.board.releaseCards)
        for ((property, holding) in state.holdings) {
            assertTrue(holding.level in 0..5 && !(holding.mortgaged && holding.level > 0), "$property: $holding")
            assertTrue(holding.level == 0 || state.board.property(property).set != null, "$property has buildings.")
            assertTrue(state.player(holding.owner)?.out == false, "$property belongs to someone who is out.")
        }
        assertEquals(state.requests.size, state.requests.map { it.id }.toSet().size)
        for (request in state.requests) {
            assertTrue(state.player(request.by)?.out == false)
            when (val ask = request.ask) {
                is Ask.OfBank -> Unit
                is Ask.OfPlayer -> assertTrue(state.player(ask.from)?.out == false)
                is Ask.Trade -> assertTrue(state.player(ask.with)?.out == false)
                is Ask.ToUndo -> assertTrue(ask.waitingFor.isNotEmpty() && ask.waitingFor.all { state.player(it)?.out == false || it == state.banker })
            }
        }
        for (player in state.players) assertTrue(player.cash >= state.setAside(player.id), "$player cannot pay their bid.")
        val forSale = state.auctionQueue + listOfNotNull(state.auction?.property)
        assertTrue(forSale.none { it in state.holdings } && forSale.toSet().size == forSale.size, "$forSale")
        val left = state.players.filter { !it.out }
        if (left.size == 1) assertEquals(left.single().id, state.winner)
        if (state.winner != null) assertTrue(left.any { it.id == state.winner } && state.requests.isEmpty())
    }

    private fun action(random: Random, state: GameState, ids: List<PlayerId>, by: PlayerId, entries: Int): Action {
        val property = if (random.nextInt(4) > 0) state.holdings.keys.randomOrNull(random) ?: properties.random(random) else properties.random(random)
        val someone = ids.random(random)
        val amount = random.nextLong(-5, 400)
        val dice = if (random.nextInt(5) > 0) random.nextInt(1, 14) else null
        val card = random.nextInt(4) == 0
        // Most answers go to a request this player can deal with, or games would stall.
        val request = (
            state.requests.filter {
                when (val ask = it.ask) {
                    is Ask.OfBank -> by == state.banker
                    is Ask.OfPlayer -> ask.from == by
                    is Ask.Trade -> ask.with == by
                    is Ask.ToUndo -> by in ask.waitingFor
                }
            }.randomOrNull(random) ?: state.requests.randomOrNull(random)
            )?.id ?: 1
        val payments = listOf(
            Pay(listOf(Account.Bank, Account.Pot, Account.Player(someone)).shuffled(random).take(random.nextInt(0, 3)), amount),
            PayFee(testBoard.fees.random(random).name),
            PayRepairs(random.nextLong(0, 60), random.nextLong(0, 200)),
            PayRent(property, dice, card),
        )
        fun side(owner: PlayerId) = Side(
            if (random.nextInt(3) == 0) maxOf(0, amount) else 0,
            state.ownedBy(owner).keys.shuffled(random).take(random.nextInt(0, 3)),
            if (random.nextInt(6) == 0) 1 else 0,
        )
        when (random.nextInt(600)) {
            0 -> return LeaveGame(someone, random.nextBoolean())
            1 -> return EndGame
            2, 3 -> return HandOverBank(someone)
        }
        return when (random.nextInt(32)) {
            24 -> StartAuction(properties.random(random))
            25, 26 -> state.auction?.let { Bid(it.property, it.bid + amount / 4) } ?: Bid(property, amount)
            27, 28 -> OfferTrade(someone, side(by), side(someone), request.takeIf { random.nextInt(4) == 0 })
            // Mostly something recent, which nothing else depends on yet.
            29, 30, 31 -> Undo(maxOf(0, entries - random.nextInt(1, 6)))
            0 -> CollectPayday
            1 -> CollectFromBank(amount)
            2 -> CollectPot
            3 -> KeepReleaseCard
            4 -> UseReleaseCard
            5, 6, 7 -> Buy(properties.random(random))
            8, 9 -> SetLevel((testBoard.property(property).group).shuffled(random).take(random.nextInt(1, 4)), random.nextInt(-1, 7))
            10 -> Mortgage(property)
            11 -> PayOffMortgage(property)
            12, 13 -> payments.random(random)
            14 -> payments.last()
            15 -> ChargeRent(property, someone, dice, card)
            16 -> AskForMoney(ids.shuffled(random).take(random.nextInt(0, 3)), amount * 3)
            17, 18, 19 -> Approve(request)
            20 -> Decline(request)
            21 -> Withdraw(state.requests.filter { it.by == by }.randomOrNull(random)?.id ?: request)
            22 -> GoBankrupt(Debt.Bill(request))
            else -> GoBankrupt(Debt.Owed(payments.random(random)))
        }
    }

    private companion object {
        const val GAMES = 3000
        const val COMMANDS = 400
    }
}
