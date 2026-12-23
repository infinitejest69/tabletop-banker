package org.tabletopbanker.server

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.tabletopbanker.engine.Account
import org.tabletopbanker.engine.Ask
import org.tabletopbanker.engine.Board
import org.tabletopbanker.engine.Command
import org.tabletopbanker.engine.Decision
import org.tabletopbanker.engine.Entry
import org.tabletopbanker.engine.Game
import org.tabletopbanker.engine.GameStarted
import org.tabletopbanker.engine.MoneyMoved
import org.tabletopbanker.engine.NewPlayer
import org.tabletopbanker.engine.PlayerOut
import org.tabletopbanker.engine.PropertyMoved
import org.tabletopbanker.engine.Reason
import org.tabletopbanker.engine.ReleaseCardsMoved
import org.tabletopbanker.engine.Settings
import org.tabletopbanker.engine.Undone
import java.io.IOException

/**
 * The players around one table, from the lobby to the end of the game. It decides which phone may
 * act for which player, and what each phone may see. Safe to use from any thread.
 */
class Table(
    board: Board,
    /** The secret that marks the phone running the game. */
    private val hostPhone: String,
    private val store: GameStore? = null,
    /** Begins with the game in [store], if there is one. */
    carryOn: Boolean = true,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    var board: Board = board
        private set

    /** [phone] is null after the host has freed the seat. */
    private class Seat(val id: String, val name: String, var phone: String?)

    /** Something in a statement. Property that changes hands without money has an amount of 0. */
    private class Payment(
        val number: Int,
        val entry: Int,
        val final: Boolean,
        val moved: MoneyMoved,
        val fromAfter: Long?,
        val toAfter: Long?,
    )

    private val seats = mutableListOf<Seat>()
    private var seatsMade = 0
    private var settings = Settings.from(board)
    private var game: Game? = null
    private val payments = mutableListOf<Payment>()
    private val balances = mutableMapOf<Account, Long>()
    private val handled = mutableSetOf<String>()

    /** Whether everything so far is in the store. */
    private var saved = true
    private val connections = mutableMapOf<String, Int>()
    private val revision = MutableStateFlow(0)

    init {
        if (carryOn) store?.load()?.let(::restore)
    }

    /** Changes whenever a phone might see something new. */
    val changes: StateFlow<Int> = revision.asStateFlow()

    val started: Boolean get() = synchronized(this) { game != null }

    val playing: Boolean get() = synchronized(this) { game?.let { it.state.winner == null } ?: false }

    fun connected(phone: String) = synchronized(this) {
        connections.merge(phone, 1, Int::plus)
        revision.value++
    }

    fun disconnected(phone: String) = synchronized(this) {
        connections.computeIfPresent(phone) { _, count -> if (count > 1) count - 1 else null }
        revision.value++
    }

    /** Ends an auction when its time is up. Call it often. */
    fun tick() = synchronized(this) {
        game?.settle(clock())?.let {
            keep(it)
            revision.value++
        }
        Unit
    }

    private fun keep(entry: Entry) {
        save { it.add(entry) }
        remember(entry)
    }

    fun handle(phone: String, message: Message): Result = synchronized(this) {
        tick()
        val body = message.body
        val result = when {
            message.id.length !in 1..LONGEST_ID -> Result.Refused("That request has no usable id.")
            body is Body.Play -> play(phone, message.id, body)
            message.id in handled -> Result.Done
            else -> arrange(phone, body)?.let { Result.Refused(it) } ?: Result.Done.also { handled += message.id }
        }
        if (result == Result.Done) revision.value++
        result
    }

    private fun play(phone: String, id: String, body: Body.Play): Result {
        val game = game ?: return Result.Refused("The game has not started.")
        if (seats.none { it.id == body.seat && it.phone == phone }) return Result.Refused("Another phone plays for them.")
        return when (val decision = game.submit(Command(id, body.seat, body.action, body.override), clock())) {
            is Decision.Accepted -> Result.Done.also { keep(decision.entry) }
            Decision.Repeated -> Result.Done
            is Decision.Refused -> Result.Refused(decision.reason)
            is Decision.Warned -> Result.Warned(decision.warnings)
            is Decision.CannotPay -> Result.CannotPay(decision.owed, decision.cash, decision.couldRaise)
        }
    }

    /** Everything around the game itself. Returns the reason if it is refused. */
    private fun arrange(phone: String, body: Body): String? {
        val isHost = phone == hostPhone
        return when (body) {
            is Body.Join -> join(phone, body.name.trim().replace(SPACES, " "))
            is Body.Remove -> {
                val seat = seats.find { it.id == body.seat }
                when {
                    game != null -> STARTED
                    seat == null -> null
                    !isHost && seat.phone != phone -> "Only the host can remove other players."
                    else -> null.also { seats -= seat }
                }
            }
            is Body.Change -> when {
                !isHost -> "Only the host can change the settings."
                game != null -> STARTED
                body.settings.startingCash !in 1..MOST_CASH -> "Starting cash must be from 1 to $MOST_CASH."
                body.settings.payday !in 0..MOST_CASH -> "Payday must be from 0 to $MOST_CASH."
                else -> null.also { settings = body.settings }
            }
            Body.Start -> start(isHost)
            Body.Again -> again(isHost)
            is Body.Free -> {
                val seat = seats.find { it.id == body.seat }
                when {
                    !isHost -> "Only the host can do that."
                    seat == null -> "That player is not in this game."
                    seat.id == game?.state?.banker -> "The banker has to stay on the host's phone."
                    else -> null.also { seat.phone = null }.also { saveSeats() }
                }
            }
            is Body.Claim -> {
                val seat = seats.find { it.id == body.seat }
                when {
                    seat == null -> "That player is not in this game."
                    seat.phone == phone -> null
                    seat.phone != null -> "Another phone plays for them."
                    else -> null.also { seat.phone = phone }.also { saveSeats() }
                }
            }
            is Body.Play -> error("Handled by play.")
        }
    }

    private fun join(phone: String, name: String): String? = when {
        game != null -> STARTED
        name.isEmpty() || name.length > LONGEST_NAME -> "Enter a name of up to $LONGEST_NAME letters."
        seats.any { it.name.equals(name, ignoreCase = true) } -> "Someone is already called $name. Choose another name."
        seats.size >= MOST_PLAYERS -> "The table is full."
        else -> null.also { seats += Seat("p${++seatsMade}", name, phone) }
    }

    private fun start(isHost: Boolean): String? {
        if (!isHost) return "Only the host can start the game."
        if (game != null) return STARTED
        val banker = seats.find { it.phone == hostPhone } ?: return "Add yourself as a player first, because the host runs the bank."
        if (seats.size < 2) return "Wait for at least one more player."
        game = Game.start(board, settings, seats.map { NewPlayer(it.id, it.name) }, banker.id, clock()).also { game ->
            game.log.forEach(::remember)
        }
        saved = false
        save {}
        return null
    }

    /** A full disk must not stop the game. The next change then tries to save all of it again. */
    private fun save(change: (GameStore) -> Unit) {
        val store = store ?: return
        val log = game?.log ?: return
        saved = try {
            if (saved) change(store) else store.begin(savedSeats(), log)
            true
        } catch (_: IOException) {
            false
        }
    }

    private fun again(isHost: Boolean): String? {
        if (!isHost) return "Only the host can start a new game."
        if (game?.state?.winner == null) return "This game is not over yet."
        game = null
        payments.clear()
        balances.clear()
        return null
    }

    private fun restore(saved: SavedGame) {
        val replayed = Game.replay(saved.log)
        game = replayed
        board = replayed.state.board
        settings = replayed.state.settings
        saved.seats.mapTo(seats) { Seat(it.id, it.name, if (it.host) hostPhone else it.phone) }
        seatsMade = seats.maxOf { it.id.drop(1).toInt() }
        replayed.log.forEach(::remember)
        replayed.carryOn(clock())?.let(::keep)
    }

    // The host's secret is new every time, so its seats are marked instead.
    private fun savedSeats() = seats.map { SavedSeat(it.id, it.name, it.phone.takeIf { phone -> phone != hostPhone }, it.phone == hostPhone) }

    private fun saveSeats() = save { it.add(savedSeats()) }

    private fun remember(entry: Entry) {
        val bankrupt = entry.events.any { it is PlayerOut }
        val final = bankrupt || entry.events.any { it is GameStarted || it is Undone }
        fun add(moved: MoneyMoved) {
            balances.merge(moved.from, -moved.amount, Long::plus)
            balances.merge(moved.to, moved.amount, Long::plus)
            payments += Payment(payments.size, entry.number, final, moved, balances[moved.from], balances[moved.to])
        }
        val reason = when {
            bankrupt -> Reason.BANKRUPTCY
            entry.events.any { it is Undone } -> Reason.UNDO
            else -> Reason.TRADE
        }
        for (event in entry.events) when (event) {
            is MoneyMoved -> add(event)
            // The bank's own sales already have a payment.
            is PropertyMoved -> handover(event.from, event.to) { from, to -> add(MoneyMoved(from, to, 0, reason, event.property)) }
            is ReleaseCardsMoved -> handover(event.from, event.to) { from, to ->
                add(MoneyMoved(from, to, 0, reason, note = if (event.count == 1) "Release card" else "${event.count} release cards"))
            }
            else -> Unit
        }
    }

    private fun handover(from: String?, to: String?, add: (Account, Account) -> Unit) {
        if (from != null && to != null) add(Account.Player(from), Account.Player(to))
    }

    /** What [phone] may see. Private amounts are left out here, because hiding them on screen would not be enough. */
    fun view(phone: String): Update.View = synchronized(this) {
        val state = game?.state
        val mine = seats.filter { it.phone == phone }.map { it.id }
        val runsBank = state != null && state.banker in mine
        val open = !settings.privateBalances

        fun involves(account: Account) = account is Account.Player && account.id in mine
        fun Payment.line(amountShown: Boolean, after: Long? = null) = Line(
            number, moved.from, moved.to, moved.amount.takeIf { amountShown }, moved.reason,
            moved.property?.let { board.property(it).name }, moved.note, entry,
            when {
                state != null && entry in state.undone -> UndoState.DONE
                final -> UndoState.NEVER
                else -> UndoState.POSSIBLE
            },
            after,
        )

        Update.View(
            started = state != null,
            host = phone == hostPhone,
            banker = state?.banker,
            settings = settings,
            seats = seats.map { seat ->
                val player = state?.player(seat.id)
                SeatView(
                    id = seat.id,
                    name = seat.name,
                    mine = seat.id in mine,
                    online = seat.phone in connections,
                    free = seat.phone == null,
                    cash = player?.cash?.takeIf { open || seat.id in mine },
                    releaseCards = player?.releaseCards ?: 0,
                    out = player?.out ?: false,
                )
            },
            pot = state?.pot ?: 0,
            holdings = state?.holdings.orEmpty(),
            housesLeft = state?.housesLeft ?: board.houses,
            hotelsLeft = state?.hotelsLeft ?: board.hotels,
            requests = state?.requests.orEmpty().filter { request ->
                val ask = request.ask
                request.by in mine || when (ask) {
                    is Ask.OfBank -> open || runsBank
                    is Ask.OfPlayer -> ask.from in mine
                    is Ask.Trade -> ask.with in mine
                    is Ask.ToUndo -> ask.waitingFor.any { it in mine }
                }
            },
            accounts = mine.associateWith { id ->
                val account = Account.Player(id)
                payments.latest { it.moved.from == account || it.moved.to == account }
                    .map { it.line(amountShown = true, after = if (it.moved.from == account) it.fromAfter else it.toAfter) }
            },
            bankLog = payments.latest { it.moved.from !is Account.Player || it.moved.to !is Account.Player }
                .map { it.line(amountShown = open || runsBank || involves(it.moved.from) || involves(it.moved.to)) },
            auction = state?.auction?.let { AuctionView(it.property, maxOf(0, it.endsAt - clock()), it.bid, it.bidder) },
            auctionQueue = state?.auctionQueue.orEmpty(),
            lastAuction = state?.lastAuction,
            winner = state?.winner,
        )
    }

    private fun List<Payment>.latest(wanted: (Payment) -> Boolean): List<Payment> =
        asReversed().asSequence().filter(wanted).take(LINES).toList()

    private companion object {
        const val MOST_PLAYERS = 12
        const val MOST_CASH = 1_000_000L
        const val LONGEST_NAME = 20
        const val LONGEST_ID = 64
        const val LINES = 40
        const val STARTED = "The game has already started."
        val SPACES = Regex("\\s+")
    }
}
