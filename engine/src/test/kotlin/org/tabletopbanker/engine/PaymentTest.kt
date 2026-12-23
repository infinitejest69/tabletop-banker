package org.tabletopbanker.engine

import kotlin.test.Test
import kotlin.test.assertEquals

class PaymentTest {
    private val table = Table()
    private fun to(player: PlayerId) = Account.Player(player)

    @Test
    fun oneAmountGoesToSeveralAtOnce() {
        table.does(BEN, Pay(listOf(to(ANN), to(CAT), Account.Bank, Account.Pot), 10))
        assertEquals(listOf(1010L, 960L, 1010L), table.state.players.map { it.cash })
        assertEquals(10, table.state.pot)
        table.refused(BEN, Pay(emptyList(), 10), "Choose each person to pay once.")
        table.refused(BEN, Pay(listOf(to(ANN), to(ANN)), 10), "Choose each person to pay once.")
        table.refused(BEN, Pay(listOf(to(BEN)), 10), "Choose someone other than yourself.")
        table.refused(BEN, Pay(listOf(to("dan")), 10), "That player is not in this game.")
        table.refused(BEN, Pay(listOf(to(ANN)), -10), "Enter an amount from 1 to 1000000.")
        table.cannotPay(BEN, Pay(listOf(to(ANN), to(CAT)), 500), owed = 1000, couldRaise = 0)
        table.refused("dan", Pay(listOf(to(ANN)), 10), "That player is not in this game.")
    }

    @Test
    fun eachPlayerApprovesTheirOwnPartOfARequest() {
        table.does(ANN, AskForMoney(listOf(BEN, CAT), 10, "Birthday"))
        table.refused(CAT, Approve(1), "Only Ben can answer that.")
        table.refused(ANN, Approve(1), "Only Ben can answer that.")
        table.does(BEN, Approve(1))
        table.does(CAT, Decline(2))
        assertEquals(listOf(1010L, 990L, 1000L), table.state.players.map { it.cash })
        table.refused(ANN, AskForMoney(emptyList(), 10), "Choose each player to ask once.")
        table.refused(ANN, AskForMoney(listOf(ANN), 10), "Choose someone other than yourself.")
        table.refused(ANN, AskForMoney(listOf(BEN), 0), "Enter an amount from 1 to 1000000.")
    }

    @Test
    fun feesGoToThePotOnlyWhenItIsInPlay() {
        table.does(BEN, PayFee("Harbour dues"))
        assertEquals(150, table.state.pot)
        table.refused(BEN, PayFee("Window tax"), "The board has no fee with that name.")

        val noPot = Table(Settings(1000, 200, centrePot = false))
        noPot.does(BEN, PayFee("Harbour dues"))
        assertEquals(0, noPot.state.pot)
        assertEquals(850, noPot.cash(BEN))
        noPot.refused(BEN, Pay(listOf(Account.Pot), 5), "This game has no centre pot.")
        table.setCash(BEN, 100)
        table.cannotPay(BEN, PayFee("Harbour dues"), owed = 150, couldRaise = 0)
    }

    @Test
    fun repairsAreWorkedOutFromBuildings() {
        table.refused(ANN, PayRepairs(25, 100), "There is nothing to repair.")
        table.owns(ANN, *SLATE.toTypedArray())
        table.does(ANN, SetLevel(listOf(PEBBLE), 5), override = true)
        table.does(ANN, SetLevel(listOf(NETMENDER), 3), override = true)
        table.does(ANN, PayRepairs(25, 100))
        assertEquals(175, table.state.pot)
        table.refused(ANN, PayRepairs(-1, 100), "Enter an amount from 1 to 1000000.")
    }

    @Test
    fun streetRentFollowsWhatIsBuilt() {
        table.refused(BEN, PayRent(PEBBLE), "Nobody owns Pebble Row.")
        table.owns(ANN, PEBBLE)
        fun rent(property: String = PEBBLE) = table.also { it.wait(3) }.does(BEN, PayRent(property)).events.filterIsInstance<MoneyMoved>().single().amount
        assertEquals(4, rent())
        table.owns(ANN, NETMENDER)
        assertEquals(8, rent())
        for ((level, expected) in listOf(1 to 20L, 2 to 50L, 3 to 115L, 4 to 150L, 5 to 180L)) {
            table.does(ANN, SetLevel(SLATE, level))
            assertEquals(expected, rent())
        }
        table.refused(ANN, PayRent(PEBBLE), "You own Pebble Row.")
        table.refused(BEN, PayRent(PEBBLE, card = true), "Cards only change the rent for transport and utilities.")
    }

    @Test
    fun transportAndUtilityRentFollowsHowManyAreOwned() {
        table.owns(ANN, FERRY, POWER)
        fun rent(action: PayRent) = table.also { it.wait(3) }.does(BEN, action).events.filterIsInstance<MoneyMoved>().single().amount
        assertEquals(30, rent(PayRent(FERRY)))
        assertEquals(60, rent(PayRent(FERRY, card = true)))
        assertEquals(35, rent(PayRent(POWER, dice = 7)))
        assertEquals(77, rent(PayRent(POWER, dice = 7, card = true)))
        table.owns(ANN, TRAMWAY, BROADBAND)
        assertEquals(65, rent(PayRent(FERRY)))
        assertEquals(77, rent(PayRent(POWER, dice = 7)))
        for (dice in listOf(null, 1, 13)) table.refused(BEN, PayRent(POWER, dice), "Enter the dice total, from 2 to 12.")
    }

    @Test
    fun mortgagedPropertyEarnsNothing() {
        table.owns(ANN, PEBBLE)
        table.does(ANN, Mortgage(PEBBLE))
        table.refused(BEN, PayRent(PEBBLE), "Pebble Row is mortgaged, so there is no rent.")
        table.refused(ANN, ChargeRent(PEBBLE, BEN), "Pebble Row is mortgaged, so there is no rent.")
    }

    @Test
    fun theOwnerCanSendABillAndTheAmountIsFixed() {
        table.owns(BEN, PEBBLE)
        table.does(BEN, ChargeRent(PEBBLE, CAT))
        table.owns(BEN, NETMENDER)
        table.refused(BEN, Approve(table.request()), "Only Cat can answer that.")
        table.does(CAT, Approve(table.request()))
        assertEquals(996, table.cash(CAT))
        table.refused(CAT, ChargeRent(PEBBLE, BEN), "Cat does not own Pebble Row.")
        table.refused(BEN, ChargeRent(PEBBLE, BEN), "Choose someone other than yourself.")
        table.wait(3)
        table.does(BEN, ChargeRent(PEBBLE, CAT))
        table.refused(BEN, ChargeRent(PEBBLE, CAT), "You are already waiting for an answer to that.")
        table.setCash(CAT, 5)
        table.cannotPay(CAT, Approve(table.request()), owed = 8, couldRaise = 0)
    }

    @Test
    fun aBillAndAPaymentForTheSameVisitAreNotBothTakenByAccident() {
        table.owns(ANN, PEBBLE)
        val paid = "Ben paid rent on Pebble Row less than 2 minutes ago."
        table.does(ANN, ChargeRent(PEBBLE, BEN))
        val bill = table.request()
        table.warned(BEN, PayRent(PEBBLE), "Ann has already sent Ben a bill for this. Answer that instead, or you could pay twice.")
        table.does(BEN, PayRent(PEBBLE), override = true)
        table.warned(BEN, Approve(bill), paid)
        table.does(BEN, Decline(bill))
        table.warned(ANN, ChargeRent(PEBBLE, BEN), paid)
        table.warned(BEN, PayRent(PEBBLE), paid)
        assertEquals(996, table.cash(BEN))

        // Someone else landing there is a different visit, and so is Ben coming back later.
        table.does(CAT, PayRent(PEBBLE))
        table.wait(2)
        table.does(BEN, PayRent(PEBBLE))
        assertEquals(992, table.cash(BEN))
    }
}
