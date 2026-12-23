package org.tabletopbanker.server

import org.tabletopbanker.engine.Account
import org.tabletopbanker.engine.Bid
import org.tabletopbanker.engine.Board
import org.tabletopbanker.engine.Buy
import org.tabletopbanker.engine.Debt
import org.tabletopbanker.engine.GoBankrupt
import org.tabletopbanker.engine.Pay
import org.tabletopbanker.engine.StartAuction
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GameStoreTest {
    private val folder: File = Files.createTempDirectory("saved-game").toFile()
    private val file = File(folder, "game")
    private var ids = 0
    private var now = 0L

    @AfterTest
    fun tidy() {
        folder.deleteRecursively()
    }

    private fun table(host: String, carryOn: Boolean = true) = Table(Board.bundled(), host, GameStore(file), carryOn) { now }

    private fun Table.does(phone: String, body: Body) = assertEquals(Result.Done, handle(phone, Message("m${ids++}", body)))

    private fun started(): Table = table(HOST).apply {
        does(HOST, Body.Join("Ann"))
        does(GUEST, Body.Join("Ben"))
        assertFalse(file.exists(), "A lobby is not worth saving.")
        does(HOST, Body.Start)
        does(HOST, Body.Play("p1", Buy("pebble-row")))
        does(GUEST, Body.Play("p2", Pay(listOf(Account.Player("p1")), 40)))
    }

    @Test
    fun aGameCarriesOnAfterTheHostRestarts() {
        val before = started().view(GUEST)
        val table = table(NEW_HOST)
        assertEquals(before, table.view(GUEST))
        assertTrue(table.view(NEW_HOST).seats[0].mine, "The host's new secret gets the host's players.")
        table.does(GUEST, Body.Play("p2", Pay(listOf(Account.Pot), 10)))
        assertEquals(10, table(HOST).view(HOST).pot)
    }

    @Test
    fun anAuctionStartsItsClockAgainAfterARestart() {
        started().apply {
            does(HOST, Body.Play("p1", StartAuction("north-ferry")))
            does(GUEST, Body.Play("p2", Bid("north-ferry", 30)))
        }
        now += 3_600_000
        val table = table(NEW_HOST).apply { tick() }
        assertEquals(AuctionView("north-ferry", 20_000, 30, "p2"), table.view(GUEST).auction)
        now += 20_000
        table.tick()
        assertEquals("p2", table(HOST).view(HOST).holdings["north-ferry"]?.owner)
    }

    @Test
    fun theOldGameIsKeptUntilANewOneStarts() {
        started()
        val table = table(HOST, carryOn = false)
        assertFalse(table.started)
        table.does(HOST, Body.Join("Cat"))
        assertEquals(listOf("Ann", "Ben"), GameStore(file).load()?.seats?.map { it.name })
        table.does(HOST, Body.Join("Dan"))
        table.does(HOST, Body.Start)
        assertEquals(listOf("Cat", "Dan"), GameStore(file).load()?.seats?.map { it.name })
    }

    @Test
    fun aSeatThatMovedToAnotherPhoneStaysThere() {
        started().apply {
            does(HOST, Body.Free("p2"))
            does(OTHER, Body.Claim("p2"))
        }
        assertTrue(table(HOST).view(OTHER).seats[1].mine)
        assertFalse(table(HOST).view(GUEST).seats[1].mine)
    }

    @Test
    fun aLineCutShortIsDroppedAndTheGameGoesOn() {
        val table = started()
        val before = table.view(HOST)
        table.does(GUEST, Body.Play("p2", Pay(listOf(Account.Pot), 10)))
        file.writeText(file.readText().dropLast(20))
        val restarted = table(HOST)
        assertEquals(before, restarted.view(HOST))
        restarted.does(GUEST, Body.Play("p2", Pay(listOf(Account.Pot), 25)))
        assertEquals(25, table(HOST).view(HOST).pot)
    }

    @Test
    fun theWholeGameIsSavedAgainAfterAFailure() {
        val table = started()
        val moved = File(folder, "elsewhere")
        assertTrue(file.renameTo(moved) && file.mkdir(), "A folder in its place makes writing fail.")
        table.does(GUEST, Body.Play("p2", Pay(listOf(Account.Pot), 10)))
        assertTrue(file.delete())
        table.does(GUEST, Body.Play("p2", Pay(listOf(Account.Pot), 5)))
        assertEquals(table.view(HOST), table(HOST).view(HOST))
    }

    @Test
    fun aFinishedOrDamagedGameIsNotOffered() {
        val table = started()
        table.does(GUEST, Body.Play("p2", GoBankrupt(Debt.Owed(Pay(listOf(Account.Bank), 1_000_000)))))
        assertNull(GameStore(file).load())
        file.writeText("nonsense")
        assertNull(GameStore(file).load())
        assertFalse(table(HOST).started)

        assertEquals("p1", table.view(HOST).winner)
        assertEquals(Result.Refused("Only the host can start a new game."), table.handle(GUEST, Message("again", Body.Again)))
        table.does(HOST, Body.Again)
        assertEquals(listOf("Ann", "Ben"), table.view(HOST).seats.map { it.name })
        table.does(HOST, Body.Start)
        assertEquals(1600, table.view(HOST).seats[0].cash)
        assertTrue(table(HOST).started)
    }

    private companion object {
        const val HOST = "host-phone-secret"
        const val NEW_HOST = "new-host-phone-secret"
        const val GUEST = "guest-phone-secret"
        const val OTHER = "other-phone-secret"
    }
}
