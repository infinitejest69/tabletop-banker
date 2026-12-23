package org.tabletopbanker.engine

/** The answer to a command. Only [Accepted] changes the game. */
sealed interface Decision {
    data class Accepted(val entry: Entry) : Decision

    /** This command was applied earlier, so there is nothing more to do. */
    data object Repeated : Decision

    data class Refused(val reason: String) : Decision

    /** Allowed, but against the usual rules. Send it again with override to go ahead. */
    data class Warned(val warnings: List<String>) : Decision

    /** The player is short. They are bankrupt if [cash] and [couldRaise] together do not cover [owed]. */
    data class CannotPay(val owed: Long, val cash: Long, val couldRaise: Long) : Decision
}

/** A game in progress: the log of what happened, and the state it leads to. Use it from one thread at a time. */
class Game private constructor(entries: List<Entry>) {
    private val entries = mutableListOf<Entry>()
    private val applied = mutableSetOf<String>()

    var state: GameState
        private set

    /** Everything needed to save the game and carry on later. */
    val log: List<Entry> get() = entries.toList()

    init {
        val first = requireNotNull(entries.firstOrNull()) { "The log is empty." }
        val start = requireNotNull(first.events.firstOrNull() as? GameStarted) { "The log does not begin with a new game." }
        state = GameState.after(start)
        record(first, first.events.drop(1))
        entries.drop(1).forEach { record(it, it.events) }
    }

    fun submit(command: Command, at: Long): Decision {
        if (command.id in applied) return Decision.Repeated
        val events = try {
            Rules(state, command, at, recent(at), entries).events()
        } catch (stopped: Stopped) {
            return stopped.decision
        }
        val entry = Entry(entries.size, at, command.id, command.by, events)
        record(entry, events)
        return Decision.Accepted(entry)
    }

    /** Ends the auction once its time is up. The host calls this often, and it returns null when there is nothing to do. */
    fun settle(at: Long): Entry? {
        val timeUp = state.winner == null && state.endsAt.let { it != null && at >= it }
        // An auction that is already running finishes first.
        if (state.auction == null && timeUp) return hostDid(at) { add(GameWon(state.richest())) }
        val auction = state.auction?.takeIf { at >= it.endsAt } ?: return null
        val bidder = auction.bidder
        return hostDid(at) {
            if (bidder != null) {
                add(MoneyMoved(Account.Player(bidder), Account.Bank, auction.bid, Reason.PURCHASE, auction.property))
                add(PropertyMoved(auction.property, null, bidder))
            }
            add(AuctionEnded(auction.property, bidder, auction.bid))
            if (!timeUp) state.auctionQueue.firstOrNull()?.let { add(AuctionStarted(it, at + AUCTION_MS)) }
        }
    }

    /** After the host was away, a running auction gets a fresh clock, and a timed game gets the lost time back. */
    fun carryOn(at: Long): Entry? {
        if (state.winner != null) return null
        val away = at - entries.last().at
        val events = listOfNotNull(
            state.auction?.let { AuctionStarted(it.property, at + AUCTION_MS) },
            state.endsAt?.takeIf { away > 0 }?.let { EndMoved(it + away) },
        )
        return if (events.isEmpty()) null else hostDid(at) { addAll(events) }
    }

    /** Another phone, where [banker] plays, runs the game from its copy because the host has gone. */
    fun takeOver(banker: PlayerId, at: Long, host: String = ""): Entry = hostDid(at) {
        add(HostChanged(state.term + 1, host))
        if (banker != state.banker) addAll(state.newBanker(banker))
    }

    private fun hostDid(at: Long, events: MutableList<Event>.() -> Unit): Entry =
        Entry(entries.size, at, "host-${entries.size}", state.banker, buildList(events)).also { record(it, it.events) }

    /** What happened in the last couple of minutes, to notice rent that is about to be paid twice. */
    private fun recent(at: Long): List<Event> =
        entries.asReversed().asSequence().takeWhile { at - it.at < SAME_VISIT_MS }
            .filter { it.number !in state.undone }.flatMap { it.events }.toList()

    private fun record(entry: Entry, events: List<Event>) {
        require(entry.number == entries.size) { "Entry ${entry.number} is out of order." }
        state = events.fold(state, GameState::after)
        entries += entry
        applied += entry.command
    }

    companion object {
        const val START = "start"

        fun start(board: Board, settings: Settings, players: List<NewPlayer>, banker: PlayerId, at: Long, id: String = ""): Game {
            val problems = board.problems()
            require(problems.isEmpty()) { problems.joinToString("\n") }
            require(players.size in 2..MOST_PLAYERS) { "A game needs 2 to $MOST_PLAYERS players." }
            require(players.map { it.id }.toSet().size == players.size) { "Two players have the same id." }
            require(players.all { it.name.isNotBlank() && it.name.length <= LONGEST_NAME }) { "Every player needs a name of up to $LONGEST_NAME letters." }
            require(players.map { it.name.trim().lowercase() }.toSet().size == players.size) { "Two players have the same name." }
            require(players.any { it.id == banker }) { "The banker has to be one of the players." }
            require(settings.startingCash in 1..Rules.MOST_MONEY) { "Starting cash must be from 1 to ${Rules.MOST_MONEY}." }
            require(settings.payday in 0..Rules.MOST_MONEY) { "Payday must be from 0 to ${Rules.MOST_MONEY}." }

            require(settings.minutes == null || settings.minutes in MINUTES) { "A timed game lasts from ${MINUTES.first} to ${MINUTES.last} minutes." }

            val events = listOf(GameStarted(board, settings, players, banker, id, settings.minutes?.let { at + it * 60_000L })) + players.map {
                MoneyMoved(Account.Bank, Account.Player(it.id), settings.startingCash, Reason.START)
            }
            return Game(listOf(Entry(0, at, START, banker, events)))
        }

        /** Rebuilds a game from its [log], for example after a restart. */
        fun replay(log: List<Entry>): Game = Game(log)

        val MINUTES = 10..1440
        internal const val AUCTION_MS = 20_000L

        /** A bid always leaves at least this long to answer it. */
        internal const val ANSWER_MS = 10_000L
        private const val SAME_VISIT_MS = 120_000L
        private const val MOST_PLAYERS = 12
        private const val LONGEST_NAME = 30
    }
}
