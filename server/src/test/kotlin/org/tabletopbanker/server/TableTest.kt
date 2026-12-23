package org.tabletopbanker.server

import org.tabletopbanker.engine.Account
import org.tabletopbanker.engine.Approve
import org.tabletopbanker.engine.AskForMoney
import org.tabletopbanker.engine.Board
import org.tabletopbanker.engine.CollectFromBank
import org.tabletopbanker.engine.CollectPayday
import org.tabletopbanker.engine.OfferTrade
import org.tabletopbanker.engine.Pay
import org.tabletopbanker.engine.Reason
import org.tabletopbanker.engine.Side
import org.tabletopbanker.engine.Undo
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TableTest {
    private val table = Table(Board.bundled(), HOST) { 0 }
    private var ids = 0

    private fun does(phone: String, body: Body) = assertEquals(Result.Done, table.handle(phone, Message("m${ids++}", body)))

    private fun refused(phone: String, body: Body, reason: String) {
        val before = table.view(HOST)
        assertEquals(Result.Refused(reason), table.handle(phone, Message("m${ids++}", body)))
        assertEquals(before, table.view(HOST))
    }

    /** The host is Ann, who runs the bank. One other phone has Ben and Cat, and another has Dan. */
    private fun fourPlayers() {
        does(HOST, Body.Join("Ann"))
        does(SHARED, Body.Join("Ben"))
        does(SHARED, Body.Join("Cat"))
        does(OTHER, Body.Join("Dan"))
    }

    private fun cash(phone: String) = table.view(phone).seats.map { it.cash }

    @Test
    fun playersJoinAndTheHostStarts() {
        refused(HOST, Body.Start, "Add yourself as a player first, because the host runs the bank.")
        does(HOST, Body.Join("Ann"))
        refused(HOST, Body.Start, "Wait for at least one more player.")
        does(OTHER, Body.Join("  Ben   Jones "))
        refused(OTHER, Body.Start, "Only the host can start the game.")
        does(HOST, Body.Start)
        val view = table.view(OTHER)
        assertEquals(listOf("Ann", "Ben Jones"), view.seats.map { it.name })
        assertEquals(listOf(false, true), view.seats.map { it.mine })
        assertEquals("p1", view.banker)
        refused(OTHER, Body.Join("Late"), "The game has already started.")
        refused(HOST, Body.Remove("p2"), "The game has already started.")
        refused(HOST, Body.Start, "The game has already started.")
        refused(HOST, Body.Change(view.settings), "The game has already started.")
    }

    @Test
    fun namesAreCheckedAndTheTableFillsUp() {
        does(HOST, Body.Join("Ann"))
        refused(OTHER, Body.Join("ANN"), "Someone is already called ANN. Choose another name.")
        for (wrong in listOf("", "  ", "x".repeat(21))) refused(OTHER, Body.Join(wrong), "Enter a name of up to 20 letters.")
        repeat(11) { does(OTHER, Body.Join("Player $it")) }
        refused(OTHER, Body.Join("Too many"), "The table is full.")
    }

    @Test
    fun aJoinSentAgainCountsOnce() {
        repeat(2) { assertEquals(Result.Done, table.handle(OTHER, Message("same", Body.Join("Ben")))) }
        assertEquals(1, table.view(OTHER).seats.size)
    }

    @Test
    fun playersCanLeaveAndTheHostCanRemoveThem() {
        fourPlayers()
        refused(OTHER, Body.Remove("p2"), "Only the host can remove other players.")
        does(OTHER, Body.Remove("p4"))
        does(HOST, Body.Remove("p2"))
        assertEquals(listOf("Ann", "Cat"), table.view(HOST).seats.map { it.name })
    }

    @Test
    fun onlyTheHostChangesTheSettings() {
        val settings = table.view(HOST).settings
        refused(OTHER, Body.Change(settings.copy(startingCash = 5)), "Only the host can change the settings.")
        refused(HOST, Body.Change(settings.copy(startingCash = 0)), "Starting cash must be from 1 to 1000000.")
        refused(HOST, Body.Change(settings.copy(payday = -1)), "Payday must be from 0 to 1000000.")
        does(HOST, Body.Change(settings.copy(startingCash = 2000)))
        fourPlayers()
        does(HOST, Body.Start)
        assertEquals(listOf<Long?>(2000, 2000, 2000, 2000), cash(OTHER))
    }

    @Test
    fun aPhoneCanOnlyPlayForItsOwnPlayers() {
        fourPlayers()
        val pay = Pay(listOf(Account.Bank), 50)
        refused(OTHER, Body.Play("p4", pay), "The game has not started.")
        does(HOST, Body.Start)
        refused(OTHER, Body.Play("p2", pay), "Another phone plays for them.")
        refused(OTHER, Body.Play("p1", Approve(1)), "Another phone plays for them.")
        does(SHARED, Body.Play("p2", pay))
        does(SHARED, Body.Play("p3", pay))
        assertEquals(listOf<Long?>(1600, 1550, 1550, 1600), cash(OTHER))
    }

    @Test
    fun privateAmountsNeverLeaveTheHost() {
        fourPlayers()
        does(HOST, Body.Change(table.view(HOST).settings.copy(privateBalances = true)))
        does(HOST, Body.Start)
        does(SHARED, Body.Play("p2", Pay(listOf(Account.Bank), 777)))
        does(SHARED, Body.Play("p2", Pay(listOf(Account.Player("p1")), 555)))
        does(SHARED, Body.Play("p2", CollectFromBank(333)))
        does(SHARED, Body.Play("p2", AskForMoney(listOf("p1"), 111)))

        assertEquals(listOf(null, 268L, 1600L, null), cash(SHARED))
        val seen = protocol.encodeToString(table.view(OTHER))
        for (secret in listOf("777", "555", "333", "111", "268")) assertFalse(secret in seen, "$secret in $seen")
        assertEquals(null, table.view(OTHER).bankLog.first().amount)
        assertTrue(table.view(OTHER).requests.isEmpty())

        // The banker sees what goes through the bank, but still not the balance.
        val banker = table.view(HOST)
        assertEquals(777, banker.bankLog.first().amount)
        assertEquals(2, banker.requests.size)
        assertNull(banker.seats[1].cash)
    }

    @Test
    fun onlyTheTwoPlayersSeeATradeAndItCanBeUndone() {
        fourPlayers()
        does(HOST, Body.Start)
        val offer = OfferTrade("p2", Side(cash = 50), Side())
        does(HOST, Body.Play("p1", offer))
        val seen = listOf(HOST, SHARED, OTHER).map { table.view(it).requests.size }
        assertEquals(listOf(1, 1, 0), seen)
        val trade = table.view(SHARED).requests.single().id
        does(SHARED, Body.Play("p2", Approve(trade)))
        val line = table.view(HOST).accounts.getValue("p1").first()
        assertEquals(Reason.TRADE to UndoState.POSSIBLE, line.reason to line.undo)

        does(HOST, Body.Play("p1", Undo(line.entry)))
        does(SHARED, Body.Play("p2", Approve(table.view(SHARED).requests.single().id)))
        val (back, traded) = table.view(HOST).accounts.getValue("p1")
        assertEquals(Reason.UNDO to UndoState.NEVER, back.reason to back.undo)
        assertEquals(UndoState.DONE, traded.undo)
        assertEquals(1600L, back.after)
    }

    @Test
    fun theHostPicksAndSavesBoards() {
        val folder = Files.createTempDirectory("boards").toFile()
        try {
            val table = Table(Board.bundled(), HOST, shelf = BoardShelf(folder)) { 0 }
            fun tries(phone: String, body: Body) = table.handle(phone, Message("m${ids++}", body))
            val mine = protocol.encodeToString(Board.bundled().copy(name = "Home", startingCash = 900))
            assertEquals(Result.Refused("Only the host can change the board."), tries(OTHER, Body.SaveBoard(mine)))
            assertEquals(Result.Done, tries(HOST, Body.SaveBoard(mine)))
            assertEquals("Home" to 900L, table.board.name to table.view(HOST).settings.startingCash)
            assertEquals(listOf("Saltmarsh Bay", "Home"), table.view(HOST).boards)
            assertEquals(emptyList(), table.view(OTHER).boards)

            val nonsense = "That is not a board from this app. Copy all of the text, or scan the code under Share."
            assertEquals(Result.Refused(nonsense), tries(HOST, Body.SaveBoard("hello")))
            val wrong = protocol.encodeToString(Board.bundled().copy(name = "Odd", startingCash = 0, payday = -1))
            assertEquals(Result.Refused("Starting cash must be more than zero.\nPayday cannot be negative."), tries(HOST, Body.SaveBoard(wrong)))
            val same = "Saltmarsh Bay comes with the app. Give yours another name."
            assertEquals(Result.Refused(same), tries(HOST, Body.SaveBoard(protocol.encodeToString(Board.bundled()))))

            assertEquals(listOf("Home"), BoardShelf(folder).all().map { it.name })
            assertEquals(Result.Done, tries(HOST, Body.DeleteBoard("Home")))
            assertEquals("Saltmarsh Bay", table.board.name)
            assertEquals(emptyList(), BoardShelf(folder).all())
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun aPlayersListShowsTheBalanceAfterEachPayment() {
        fourPlayers()
        does(HOST, Body.Start)
        does(OTHER, Body.Play("p4", Pay(listOf(Account.Player("p2"), Account.Pot), 100, "Card")))
        does(HOST, Body.Play("p1", CollectPayday))
        val view = table.view(OTHER)
        assertEquals(setOf("p4"), view.accounts.keys)
        assertEquals(listOf<Long?>(1400, 1500, 1600), view.accounts.getValue("p4").map { it.after })
        assertEquals(100, view.pot)
        // The payment to Ben is between players, so it is not in the bank's log.
        assertEquals(6, view.bankLog.size)
        assertEquals(1700, table.view(SHARED).accounts.getValue("p2").first().after)
    }

    @Test
    fun anotherPhoneCanTakeOverAPlayerTheHostFrees() {
        fourPlayers()
        does(HOST, Body.Start)
        refused(NEW, Body.Claim("p4"), "Another phone plays for them.")
        refused(OTHER, Body.Free("p2"), "Only the host can do that.")
        refused(HOST, Body.Free("p1"), "${table.view(HOST).seats[0].name} runs the bank. Make someone else the banker first.")
        does(HOST, Body.Free("p4"))
        assertTrue(table.view(NEW).seats[3].free)
        refused(OTHER, Body.Play("p4", CollectPayday), "Another phone plays for them.")
        does(NEW, Body.Claim("p4"))
        does(NEW, Body.Play("p4", CollectPayday))
        refused(OTHER, Body.Claim("p4"), "Another phone plays for them.")
    }

    private companion object {
        const val HOST = "host-phone-secret"
        const val SHARED = "shared-phone-secret"
        const val OTHER = "other-phone-secret"
        const val NEW = "new-phone-secret"
    }
}
