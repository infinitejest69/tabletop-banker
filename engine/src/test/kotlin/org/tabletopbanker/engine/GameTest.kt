package org.tabletopbanker.engine

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GameTest {
    private val players = listOf(NewPlayer(ANN, "Ann"), NewPlayer(BEN, "Ben"))
    private val settings = Settings.from(testBoard)

    private fun start(settings: Settings = this.settings, players: List<NewPlayer> = this.players, banker: String = ANN) =
        Game.start(testBoard, settings, players, banker, at = 0)

    @Test
    fun everyoneStartsWithTheCashOnTheBoard() {
        val state = start().state
        assertEquals(listOf(1600L, 1600L), state.players.map { it.cash })
        assertEquals(-3200, state.bank)
    }

    @Test
    fun aGameThatCannotWorkIsRefused() {
        fun refused(reason: String, start: () -> Game) =
            assertContains(assertFailsWith<IllegalArgumentException> { start() }.message!!, reason)
        refused("2 to 12 players") { start(players = players.take(1)) }
        refused("same id") { start(players = players + NewPlayer(ANN, "Cat")) }
        refused("same name") { start(players = players + NewPlayer(CAT, " ben ")) }
        refused("needs a name") { start(players = players + NewPlayer(CAT, " ")) }
        refused("banker") { start(banker = CAT) }
        refused("Starting cash") { start(settings.copy(startingCash = 0)) }
        refused("Payday") { start(settings.copy(payday = -1)) }
    }

    @Test
    fun theSameCommandCountsOnce() {
        val game = start()
        val command = Command("tap-1", ANN, CollectPayday)
        game.submit(command, at = 1)
        assertEquals(Decision.Repeated, game.submit(command, at = 2))
        assertEquals(1780, game.state.player(ANN)!!.cash)
        assertEquals(2, game.log.size)
    }

    @Test
    fun aRefusedCommandCanBeTriedAgain() {
        val game = start()
        val command = Command("tap-1", BEN, Approve(1))
        game.submit(command, at = 1)
        game.submit(Command("tap-2", ANN, AskForMoney(listOf(BEN), 5)), at = 2)
        game.submit(command, at = 3)
        assertEquals(1595, game.state.player(BEN)!!.cash)
        assertEquals(Decision.Refused("That command has no usable id."), game.submit(Command("", ANN, CollectPayday), at = 4))
    }

    @Test
    fun aSavedGameCarriesOnWhereItStopped() {
        val table = Table()
        table.owns(BEN, *SLATE.toTypedArray())
        table.gets(BEN, SetLevel(SLATE, 3))
        table.does(BEN, ChargeRent(PEBBLE, CAT))
        val saved = Json.encodeToString(table.game.log)
        val game = Game.replay(Json.decodeFromString(saved))
        assertEquals(table.state, game.state)
        assertEquals(Decision.Repeated, game.submit(Command("c0", BEN, CollectPayday), at = 99))
        game.submit(Command("later", CAT, Approve(table.request())), at = 100)
        assertEquals(885, game.state.player(CAT)!!.cash)
    }

    @Test
    fun aDamagedLogIsRefused() {
        val table = Table()
        repeat(3) { table.does(ANN, CollectPayday) }
        val log = table.game.log
        assertFailsWith<IllegalArgumentException> { Game.replay(emptyList()) }
        assertFailsWith<IllegalArgumentException> { Game.replay(log.drop(1)) }
        assertFailsWith<IllegalArgumentException> { Game.replay(log.filter { it.number != 2 }) }
    }

    @Test
    fun commandsSurviveBeingSentAsText() {
        val command = Command("a", ANN, GoBankrupt(Debt.Owed(Pay(listOf(Account.Pot, Account.Player(BEN)), 5, "Hi"))), override = true)
        assertEquals(command, Json.decodeFromString(Json.encodeToString(command)))
    }
}
