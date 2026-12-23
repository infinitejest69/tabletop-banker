package org.tabletopbanker.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AuctionTest {
    private val table = Table()

    @Test
    fun theHighestBidWinsAndPaysAtOnce() {
        table.gets(BEN, StartAuction(PEBBLE))
        table.does(BEN, Bid(PEBBLE, 10))
        table.refused(CAT, Bid(PEBBLE, 10), "Ben has already bid 10.")
        table.refused(BEN, Bid(PEBBLE, 20), "You already have the highest bid.")
        table.refused(CAT, Bid(PEBBLE, 1001), "You only have 1000.")
        table.refused(CAT, Bid(FERRY, 50), "That auction is over.")
        table.does(CAT, Bid(PEBBLE, 60))
        assertNull(table.settle())
        table.waitSeconds(20)
        assertNotNull(table.settle())
        assertEquals(Holding(CAT), table.state.holdings[PEBBLE])
        assertEquals(940, table.cash(CAT))
        assertEquals(1000, table.cash(BEN))
        assertEquals(AuctionEnded(PEBBLE, CAT, 60), table.state.lastAuction)
        assertNull(table.settle())
    }

    @Test
    fun aLateBidLeavesTimeToAnswerIt() {
        table.gets(ANN, StartAuction(PEBBLE))
        val end = table.state.auction!!.endsAt
        table.waitSeconds(5)
        table.does(BEN, Bid(PEBBLE, 10))
        assertEquals(end, table.state.auction!!.endsAt)
        table.waitSeconds(13)
        val entry = table.does(CAT, Bid(PEBBLE, 20))
        assertEquals(entry.at + 10_000, table.state.auction!!.endsAt)
        table.waitSeconds(10)
        // The time is up, even if the host has not noticed yet.
        table.refused(BEN, Bid(PEBBLE, 30), "That auction is over.")
    }

    @Test
    fun withNoBidsTheBankKeepsItAndTheNextOneStarts() {
        table.gets(BEN, StartAuction(PEBBLE))
        table.gets(CAT, StartAuction(FERRY))
        table.refused(CAT, StartAuction(FERRY), "North Ferry is waiting to be auctioned.")
        table.refused(CAT, Buy(PEBBLE), "Pebble Row is being auctioned now.")
        table.waitSeconds(20)
        table.settle()
        assertEquals(emptyMap(), table.state.holdings)
        assertEquals(FERRY, table.state.auction?.property)
        assertEquals(emptyList(), table.state.auctionQueue)
        table.gets(CAT, Buy(PEBBLE))
        table.refused(CAT, StartAuction(PEBBLE), "Cat already owns Pebble Row.")
    }

    @Test
    fun theLeaderCannotSpendTheirBid() {
        table.gets(ANN, StartAuction(PEBBLE))
        table.does(BEN, Bid(PEBBLE, 900))
        table.does(BEN, Pay(listOf(Account.Bank), 100))
        table.refused(BEN, Pay(listOf(Account.Bank), 1), WAIT)
        table.refused(BEN, GoBankrupt(Debt.Owed(Pay(listOf(Account.Bank), 5000))), WAIT)
        table.does(CAT, Bid(PEBBLE, 901))
        table.does(BEN, Pay(listOf(Account.Bank), 1))
    }

    @Test
    fun aRestartGivesTheAuctionAFreshClock() {
        table.gets(ANN, StartAuction(PEBBLE))
        table.does(BEN, Bid(PEBBLE, 30))
        val game = Game.replay(table.game.log)
        assertNotNull(game.carryOn(at = 9_000_000))
        assertNull(game.settle(9_019_999))
        assertEquals(Auction(PEBBLE, 9_020_000, 30, BEN), game.state.auction)
        assertNotNull(game.settle(9_020_000))
        assertEquals(BEN, game.state.holdings[PEBBLE]?.owner)
        assertEquals(game.state, Game.replay(game.log).state)
    }

    private companion object {
        const val WAIT = "Your bid is set aside until the auction finishes. Try again then."
    }
}
