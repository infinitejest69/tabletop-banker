package org.tabletopbanker.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EndingTest {
    private val table = Table()

    @Test
    fun netWorthCountsPropertyLoansAndBuildings() {
        table.gets(BEN, Buy(PEBBLE))
        table.gets(BEN, Buy(NETMENDER))
        assertEquals(1000, table.state.netWorth(BEN))
        table.gets(BEN, SetLevel(listOf(PEBBLE), 1), override = true)
        assertEquals(1000, table.state.netWorth(BEN))
        table.gets(BEN, SetLevel(listOf(PEBBLE), 0))
        assertEquals(980, table.state.netWorth(BEN))
        table.gets(BEN, Mortgage(PEBBLE))
        assertEquals(980, table.state.netWorth(BEN))
    }

    @Test
    fun aTimedGameEndsWithTheRichestPlayerWinning() {
        val table = Table(Settings(1000, 200, minutes = 60))
        table.gets(CAT, CollectPayday)
        table.does(BEN, AskForMoney(listOf(ANN), 5))
        table.wait(59)
        assertNull(table.settle())
        table.does(ANN, StartAuction(PEBBLE))
        table.does(ANN, StartAuction(FERRY))
        table.wait(1)
        // The auction that is running finishes, and the next one does not start.
        table.settle()
        assertNull(table.state.auction)
        assertNull(table.state.winner)
        assertNotNull(table.settle())
        assertEquals(CAT, table.state.winner)
        assertEquals(emptyList(), table.state.requests)
        assertNull(table.settle())
        assertFailsWith<IllegalArgumentException> { Table(Settings(1000, 200, minutes = 5)) }
    }

    @Test
    fun timeStopsWhileTheGameIsPutAway() {
        val table = Table(Settings(1000, 200, minutes = 60))
        val game = Game.replay(table.game.log)
        game.carryOn(at = 86_400_000)
        assertEquals(86_400_000L + 60 * 60_000, game.state.endsAt)
        assertNull(game.settle(86_400_000L + 59 * 60_000))
        assertNotNull(game.settle(86_400_000L + 60 * 60_000))
    }

    @Test
    fun theBankerAlwaysDecidesWhenToEnd() {
        val table = Table(Settings(1000, 200, automaticBank = true))
        table.does(BEN, CollectPayday)
        table.does(BEN, EndGame)
        assertNull(table.state.winner)
        table.does(ANN, Approve(table.request()))
        assertEquals(BEN, table.state.winner)
    }

    @Test
    fun aPlayerLeavesAndTheirPropertyIsAuctionedOrReturned() {
        for (auction in listOf(true, false)) {
            val table = Table()
            table.owns(BEN, *SLATE.toTypedArray())
            table.gets(BEN, SetLevel(SLATE, 1))
            table.gets(BEN, KeepReleaseCard)
            table.does(CAT, AskForMoney(listOf(BEN), 5))
            table.refused(CAT, LeaveGame(BEN, auction), "Only the banker can take someone else out.")
            table.does(BEN, LeaveGame(BEN, auction))
            assertTrue(!table.state.player(BEN)!!.out)
            table.does(ANN, Approve(table.request()))
            val ben = table.state.player(BEN)!!
            assertEquals(Player(BEN, "Ben", out = true), ben)
            assertEquals(emptyMap(), table.state.holdings)
            assertEquals(emptyList(), table.state.requests)
            assertEquals(if (auction) PEBBLE else null, table.state.auction?.property)
            assertEquals(if (auction) listOf(NETMENDER) else emptyList(), table.state.auctionQueue)
            table.refused(ANN, Undo(table.game.log.last().number), "That cannot be undone.")
            table.does(ANN, LeaveGame(CAT, auction))
            assertEquals(ANN, table.state.winner)
        }
    }

    @Test
    fun theBankerHandsOverTheBank() {
        val fee = table.does(BEN, PayFee("Harbour dues"))
        table.does(BEN, Undo(fee.number))
        table.does(BEN, CollectPayday)
        table.refused(BEN, HandOverBank(CAT), "Only the banker can do that.")
        table.does(ANN, HandOverBank(CAT))
        assertEquals(CAT, table.state.banker)
        // The payday still waits. The undo needed Ann, so it has to be asked for again.
        assertEquals(1, table.state.requests.size)
        table.refused(ANN, Approve(table.request()), "Only the banker can answer that.")
        table.does(CAT, Approve(table.request()))
    }

    @Test
    fun aBankerWhoIsOutCanStillRunAndHandOverTheBank() {
        table.does(ANN, GoBankrupt(Debt.Owed(Pay(listOf(Account.Bank), 1001))))
        table.refused(ANN, LeaveGame(ANN, true), "You are out of the game.")
        table.does(ANN, HandOverBank(BEN))
        table.refused(ANN, EndGame, "You are out of the game.")
        table.does(BEN, EndGame)
        assertEquals(BEN, table.state.winner)
    }

    @Test
    fun anotherPhoneTakesOverWithAHigherTerm() {
        table.does(CAT, CollectPayday)
        val copy = Game.replay(table.game.log)
        copy.takeOver(BEN, at = 1000)
        assertEquals(2 to BEN, copy.state.term to copy.state.banker)
        assertEquals(table.state.players, copy.state.players)
        assertEquals(copy.state, Game.replay(copy.log).state)
    }

    @Test
    fun statisticsTellHowItWent() {
        table.owns(ANN, PEBBLE, FERRY)
        table.does(BEN, PayRent(PEBBLE))
        table.does(CAT, PayRent(FERRY))
        val wrong = table.does(BEN, PayRent(FERRY), override = true)
        table.does(BEN, Undo(wrong.number))
        table.does(ANN, Approve(table.request()))
        table.does(CAT, GoBankrupt(Debt.Owed(Pay(listOf(Account.Bank), 5000))))
        table.wait(600)
        repeat(3) { table.waitSeconds(20).also { table.settle() } }
        table.does(ANN, EndGame)

        val statistics = Statistics.of(table.game.log)
        assertEquals(listOf(ANN, BEN, CAT), statistics.standings.map { it.player })
        assertEquals(listOf(false, false, true), statistics.standings.map { it.out })
        assertEquals(996, statistics.standings[1].worth)
        assertEquals(listOf(Statistics.Earner(FERRY, 30), Statistics.Earner(PEBBLE, 4)), statistics.earners)
        assertEquals(listOf(1000L, 1000L, 1000L), statistics.worth.first().worth)
        assertEquals(listOf(table.state.netWorth(ANN), 996L, 0L), statistics.worth.last().worth)
        assertTrue(statistics.worth.last().minute in 10..12, "The break should not count: ${statistics.worth.last()}")
    }
}
