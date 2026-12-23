package org.tabletopbanker.engine

import kotlinx.serialization.Serializable

/** How a finished game went. */
@Serializable
data class Statistics(
    /** Best first. Players who went out come last, and the first to go is at the end. */
    val standings: List<Standing>,
    /** What everyone was worth as the game went on. */
    val worth: List<Moment>,
    /** The properties that earned the most rent, best first. */
    val earners: List<Earner>,
) {
    @Serializable
    data class Standing(val player: PlayerId, val worth: Long, val out: Boolean)

    /** [minute] leaves out long breaks. [worth] is in the order the players joined. */
    @Serializable
    data class Moment(val minute: Int, val worth: List<Long>)

    @Serializable
    data class Earner(val property: String, val rent: Long)

    companion object {
        private const val MOMENTS = 60
        private const val EARNERS = 5
        private const val BREAK_MS = 10 * 60_000L

        fun of(log: List<Entry>): Statistics {
            var state = GameState.after(log.first().events.first() as GameStarted)
            var played = 0L
            var before = log.first().at
            val moments = mutableListOf<Moment>()
            val gone = mutableListOf<PlayerId>()
            for (entry in log) {
                for (event in entry.events) if (event !is GameStarted) {
                    state = state.after(event)
                    if (event is PlayerOut) gone += event.player
                    if (event is PlayerLeft) gone += event.player
                }
                played += (entry.at - before).coerceIn(0, BREAK_MS)
                before = entry.at
                moments += Moment((played / 60_000).toInt(), state.players.map { state.netWorth(it.id) })
            }
            val left = state.players.filter { !it.out }.map { it.id }
                .sortedWith(compareByDescending<PlayerId> { it == state.winner }.thenByDescending { state.netWorth(it) })
            val rent = log.filter { it.number !in state.undone }.flatMap { it.events }
                .filterIsInstance<MoneyMoved>().filter { it.reason == Reason.RENT && it.property != null }
                .groupBy { checkNotNull(it.property) }.map { (property, paid) -> Earner(property, paid.sumOf { it.amount }) }
            return Statistics(
                left.map { Standing(it, state.netWorth(it), out = false) } + gone.reversed().map { Standing(it, 0, out = true) },
                thin(moments),
                rent.sortedByDescending { it.rent }.take(EARNERS),
            )
        }

        /** Enough points for a line, always with the first and the last. */
        private fun thin(moments: List<Moment>): List<Moment> =
            if (moments.size <= MOMENTS) moments
            else List(MOMENTS) { moments[(it.toLong() * (moments.size - 1) / (MOMENTS - 1)).toInt()] }
    }
}
