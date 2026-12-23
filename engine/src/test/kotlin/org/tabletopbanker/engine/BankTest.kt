package org.tabletopbanker.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BankTest {
    private val table = Table()

    @Test
    fun paydayWaitsForTheBanker() {
        table.does(BEN, CollectPayday)
        assertEquals(1000, table.cash(BEN))
        table.refused(BEN, CollectPayday, "You are already waiting for an answer to that.")
        table.refused(BEN, Approve(1), "Only the banker can answer that.")
        table.does(ANN, Approve(1))
        assertEquals(1200, table.cash(BEN))
        table.refused(ANN, Approve(1), "That request has already been dealt with.")
        Table(Settings(1000, 0)).refused(ANN, CollectPayday, "This game has no payday.")
    }

    @Test
    fun theBankersOwnRequestsGoStraightThrough() {
        table.does(ANN, CollectPayday)
        assertEquals(1200, table.cash(ANN))
    }

    @Test
    fun anAutomaticBankApprovesAtOnce() {
        val table = Table(Settings(1000, 200, automaticBank = true))
        table.does(BEN, CollectPayday)
        assertEquals(1200, table.cash(BEN))
        table.warned(BEN, SetLevel(listOf(PEBBLE), 1).also { table.does(BEN, Buy(PEBBLE)) }, "Ben does not own the whole Slate set.")
    }

    @Test
    fun aRequestCanBeDeclinedOrTakenBack() {
        table.does(BEN, CollectPayday)
        table.refused(BEN, Decline(1), "Only the banker can answer that.")
        table.does(ANN, Decline(1))
        table.does(BEN, CollectPayday)
        table.refused(CAT, Withdraw(2), "Only the player who asked can take it back.")
        table.does(BEN, Withdraw(2))
        assertEquals(1000, table.cash(BEN))
        assertEquals(emptyList(), table.state.requests)
    }

    @Test
    fun theBankPaysOutAnAmount() {
        table.gets(BEN, CollectFromBank(75, "Card"))
        assertEquals(1075, table.cash(BEN))
        for (wrong in listOf(0L, -5L, 1_000_001L)) table.refused(BEN, CollectFromBank(wrong), "Enter an amount from 1 to 1000000.")
        table.refused(BEN, CollectFromBank(5, "x".repeat(61)), "Keep the note under 60 letters.")
    }

    @Test
    fun thePotIsCollectedWhole() {
        table.refused(BEN, CollectPot, "The centre pot is empty.")
        table.does(CAT, Pay(listOf(Account.Pot), 50))
        table.does(BEN, CollectPot)
        table.does(CAT, Pay(listOf(Account.Pot), 30))
        table.does(ANN, Approve(1))
        assertEquals(1080, table.cash(BEN))
        assertEquals(0, table.state.pot)
    }

    @Test
    fun releaseCardsAreLimitedAndCanBeUsed() {
        table.refused(BEN, UseReleaseCard, "You have no release card.")
        table.gets(BEN, KeepReleaseCard)
        table.does(ANN, KeepReleaseCard)
        table.refused(CAT, KeepReleaseCard, "Players already hold every release card.")
        table.does(BEN, UseReleaseCard)
        assertEquals(0, table.state.player(BEN)!!.releaseCards)
        table.gets(CAT, KeepReleaseCard)
    }

    @Test
    fun buyingTakesThePriceFromTheBoard() {
        table.gets(BEN, Buy(PEBBLE))
        assertEquals(945, table.cash(BEN))
        assertEquals(Holding(BEN), table.state.holdings[PEBBLE])
        table.refused(CAT, Buy(PEBBLE), "Ben already owns Pebble Row.")
        table.refused(CAT, Buy("nowhere"), "The board has no property called nowhere.")
        table.setCash(CAT, 60)
        table.cannotPay(CAT, Buy(NETMENDER), owed = 70, couldRaise = 0)
    }

    @Test
    fun aRequestIsCheckedAgainWhenItIsApproved() {
        table.does(BEN, Buy(PEBBLE))
        table.does(CAT, Buy(PEBBLE))
        table.does(ANN, Approve(1))
        table.refused(ANN, Approve(2), "Ben already owns Pebble Row.")

        table.does(CAT, Buy(NETMENDER))
        table.setCash(CAT, 10)
        table.refused(ANN, Approve(3), "Cat does not have enough money for that now.")
        table.does(ANN, Decline(3))
        assertNull(table.state.holdings[NETMENDER])
    }
}
