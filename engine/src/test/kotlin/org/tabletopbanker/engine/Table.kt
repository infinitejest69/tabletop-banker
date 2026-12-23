package org.tabletopbanker.engine

import kotlin.test.assertEquals
import kotlin.test.assertIs

const val ANN = "ann"
const val BEN = "ben"
const val CAT = "cat"

/** The bundled board, with short names for the properties the tests use. */
val testBoard: Board = Board.parse(java.io.File(System.getProperty("boards"), "saltmarsh-bay.json").readText())
const val PEBBLE = "pebble-row" // Slate, costs 55, builds for 40
const val NETMENDER = "netmender-lane" // Slate, costs 70
const val COCKLE = "cockle-steps" // Coral, costs 95
const val FERRY = "north-ferry"
const val TRAMWAY = "hill-tramway"
const val POWER = "tidal-power"
const val BROADBAND = "bay-broadband"
val SLATE = listOf(PEBBLE, NETMENDER)

/** A game with Ann as the banker, and short ways to play it. Everyone starts with 1,000. */
class Table(
    settings: Settings = Settings(startingCash = 1000, payday = 200),
    board: Board = testBoard,
    players: List<String> = listOf(ANN, BEN, CAT),
) {
    val game = Game.start(board, settings, players.map { NewPlayer(it, it.replaceFirstChar(Char::uppercase)) }, ANN, at = 0)
    val state get() = game.state
    private var commands = 0
    private var clock = 0L

    fun wait(minutes: Int) {
        clock += minutes * 60_000L
    }

    fun waitSeconds(seconds: Int) {
        clock += seconds * 1000L
    }

    /** What the host does by itself as time passes. */
    fun settle(): Entry? = game.settle(clock)

    fun submit(by: PlayerId, action: Action, override: Boolean = false) =
        game.submit(Command("c${commands++}", by, action, override), at = ++clock)

    fun does(by: PlayerId, action: Action, override: Boolean = false): Entry =
        assertIs<Decision.Accepted>(submit(by, action, override), "$by: $action").entry

    fun refused(by: PlayerId, action: Action, reason: String, override: Boolean = false) = unchanged {
        assertEquals(Decision.Refused(reason), submit(by, action, override))
    }

    fun warned(by: PlayerId, action: Action, vararg warnings: String) = unchanged {
        assertEquals(Decision.Warned(warnings.toList()), submit(by, action))
    }

    fun cannotPay(by: PlayerId, action: Action, owed: Long, couldRaise: Long) = unchanged {
        assertEquals(Decision.CannotPay(owed, cash(by), couldRaise), submit(by, action))
    }

    private fun unchanged(attempt: () -> Unit) {
        val before = state
        val entries = game.log.size
        attempt()
        assertEquals(before, state)
        assertEquals(entries, game.log.size)
    }

    fun cash(player: PlayerId) = state.player(player)!!.cash

    fun request() = state.requests.last().id

    /** Asks the bank, and has the banker approve. */
    fun gets(by: PlayerId, action: BankAction, override: Boolean = false) {
        does(by, action, override)
        if (by != state.banker && !state.settings.automaticBank) does(state.banker, Approve(request()))
    }

    /** Gives properties away without changing anyone's cash. */
    fun owns(player: PlayerId, vararg properties: String) = properties.forEach {
        gets(player, CollectFromBank(state.board.property(it).price))
        gets(player, Buy(it))
    }

    fun setCash(player: PlayerId, amount: Long) {
        val spare = cash(player) - amount
        if (spare > 0) does(player, Pay(listOf(Account.Bank), spare)) else if (spare < 0) gets(player, CollectFromBank(-spare))
    }
}
