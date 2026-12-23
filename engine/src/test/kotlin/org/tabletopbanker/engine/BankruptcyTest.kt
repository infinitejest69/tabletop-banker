package org.tabletopbanker.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BankruptcyTest {
    private val table = Table()

    /** Ben has a hotel, a house, a mortgage, a release card and a little cash. */
    private fun benIsNearlyBroke(cash: Long = 20) {
        table.owns(BEN, *SLATE.toTypedArray(), FERRY)
        table.gets(BEN, SetLevel(listOf(PEBBLE), 5), override = true)
        table.gets(BEN, SetLevel(listOf(NETMENDER), 1), override = true)
        table.gets(BEN, Mortgage(FERRY))
        table.gets(BEN, KeepReleaseCard)
        table.setCash(BEN, cash)
    }

    @Test
    fun whatAPlayerCouldRaiseCountsBuildingsAndMortgages() {
        benIsNearlyBroke()
        // Six buildings at 20, plus mortgages of 27 and 35. The ferry is already mortgaged.
        assertEquals(6 * 20 + 27 + 35, table.state.couldRaise(BEN))
    }

    @Test
    fun aPlayerWhoCouldStillPayIsNotBankrupt() {
        benIsNearlyBroke()
        table.does(CAT, AskForMoney(listOf(BEN), 202))
        table.cannotPay(BEN, Approve(table.request()), owed = 202, couldRaise = 182)
        table.refused(BEN, GoBankrupt(Debt.Bill(table.request())), "You can still pay this. You have 20 and could raise 182.")
        table.refused(CAT, GoBankrupt(Debt.Bill(table.request())), "That bill is not yours.")
        table.refused(BEN, GoBankrupt(Debt.Bill(99)), "That request has already been dealt with.")
    }

    @Test
    fun everythingGoesToThePlayerWhoIsOwed() {
        benIsNearlyBroke()
        table.does(BEN, CollectPayday)
        table.does(ANN, AskForMoney(listOf(BEN), 5))
        table.does(CAT, AskForMoney(listOf(BEN), 203))
        table.does(BEN, GoBankrupt(Debt.Bill(table.request())))

        assertEquals(1020, table.cash(CAT))
        assertEquals(0, table.cash(BEN))
        assertEquals(Holding(CAT, level = 5), table.state.holdings[PEBBLE])
        assertEquals(Holding(CAT, level = 1), table.state.holdings[NETMENDER])
        assertEquals(Holding(CAT, mortgaged = true), table.state.holdings[FERRY])
        assertEquals(1, table.state.player(CAT)!!.releaseCards)
        assertEquals(emptyList(), table.state.requests)
        assertNull(table.state.winner)

        table.refused(BEN, CollectPayday, "You are out of the game.")
        table.refused(CAT, Pay(listOf(Account.Player(BEN)), 5), "Ben is out of the game.")
        table.refused(CAT, AskForMoney(listOf(BEN), 5), "Ben is out of the game.")
    }

    @Test
    fun aDebtToTheBankReturnsEverythingToIt() {
        benIsNearlyBroke(cash = 0)
        table.gets(BEN, SetLevel(SLATE, 0))
        table.gets(BEN, Mortgage(PEBBLE))
        table.gets(BEN, Mortgage(NETMENDER))
        table.setCash(BEN, 40)
        table.does(BEN, GoBankrupt(Debt.Owed(PayFee("Harbour dues"))))
        assertEquals(emptyMap(), table.state.holdings)
        assertEquals(0, table.state.pot)
        assertEquals(0, table.state.player(BEN)!!.releaseCards)

        // Everything Ben had is auctioned, one at a time.
        assertEquals(PEBBLE, table.state.auction!!.property)
        assertEquals(listOf(NETMENDER, FERRY), table.state.auctionQueue)
        table.refused(CAT, Buy(FERRY), "North Ferry is waiting to be auctioned.")
        table.does(CAT, Bid(PEBBLE, 5))
        repeat(3) { table.waitSeconds(20).also { table.settle() } }
        assertNull(table.state.auction)
        assertEquals(mapOf(PEBBLE to Holding(CAT)), table.state.holdings)
    }

    @Test
    fun buildingsAreRemovedWhenTheBankIsOwed() {
        benIsNearlyBroke()
        table.does(BEN, GoBankrupt(Debt.Owed(PayRepairs(perHouse = 200, perHotel = 200))))
        assertEquals(testBoard.houses, table.state.housesLeft)
        assertEquals(testBoard.hotels, table.state.hotelsLeft)
        assertEquals(emptyMap(), table.state.holdings)
    }

    @Test
    fun rentCanBankruptAPlayerDirectly() {
        table.owns(CAT, *SLATE.toTypedArray())
        table.gets(CAT, SetLevel(SLATE, 5))
        table.setCash(BEN, 100)
        table.does(BEN, GoBankrupt(Debt.Owed(PayRent(PEBBLE))))
        assertTrue(table.state.player(BEN)!!.out)
    }

    @Test
    fun aPlayerCannotInventADebtToAFriend() {
        val gift = Pay(listOf(Account.Player(CAT)), 1_000_000)
        table.refused(BEN, GoBankrupt(Debt.Owed(gift)), "Ask them to send you a bill first.")
        val split = Pay(listOf(Account.Bank, Account.Pot), 900)
        table.refused(BEN, GoBankrupt(Debt.Owed(split)), "Pay each person separately first.")
    }

    @Test
    fun aBankerWhoIsOutStillRunsTheBank() {
        table.does(ANN, GoBankrupt(Debt.Owed(Pay(listOf(Account.Bank), 1001))))
        table.does(BEN, CollectPayday)
        table.does(ANN, Approve(table.request()))
        assertEquals(1200, table.cash(BEN))
        table.refused(ANN, CollectPayday, "You are out of the game.")
    }

    @Test
    fun theLastPlayerWinsAndTheGameStops() {
        table.does(BEN, GoBankrupt(Debt.Owed(Pay(listOf(Account.Bank), 1001))))
        table.does(ANN, GoBankrupt(Debt.Owed(Pay(listOf(Account.Bank), 1001))))
        assertEquals(CAT, table.state.winner)
        table.refused(CAT, CollectPayday, "The game is over.")
    }
}
