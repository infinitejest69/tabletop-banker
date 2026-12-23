package org.tabletopbanker.engine

import kotlin.test.Test
import kotlin.test.assertEquals

class TradeTest {
    private val table = Table()

    @Test
    fun bothSidesSwapWhenTheOtherPlayerAgrees() {
        table.owns(ANN, PEBBLE)
        table.owns(BEN, FERRY)
        table.gets(BEN, Mortgage(FERRY))
        table.gets(BEN, KeepReleaseCard)
        val cash = table.cash(BEN)
        table.does(ANN, OfferTrade(BEN, Side(cash = 100, properties = listOf(PEBBLE)), Side(properties = listOf(FERRY), releaseCards = 1)))
        table.refused(CAT, Approve(table.request()), "Only Ben can answer that.")
        table.does(BEN, Approve(table.request()))
        assertEquals(Holding(BEN), table.state.holdings[PEBBLE])
        assertEquals(Holding(ANN, mortgaged = true), table.state.holdings[FERRY])
        assertEquals(listOf(900L, cash + 100), listOf(table.cash(ANN), table.cash(BEN)))
        assertEquals(1, table.state.player(ANN)!!.releaseCards)
        assertEquals(emptyList(), table.state.requests)
    }

    @Test
    fun aCounterOfferReplacesTheOffer() {
        table.owns(ANN, PEBBLE)
        table.does(ANN, OfferTrade(BEN, Side(properties = listOf(PEBBLE)), Side(cash = 300)))
        val first = table.request()
        val less = OfferTrade(ANN, Side(cash = 200), Side(properties = listOf(PEBBLE)), answering = first)
        table.refused(CAT, less, "That trade is not yours to answer.")
        table.does(BEN, less)
        assertEquals(listOf(Request(first + 1, BEN, Ask.Trade(ANN, less.give, less.get))), table.state.requests)
        table.refused(BEN, Approve(first), "That request has already been dealt with.")
        table.does(ANN, Approve(table.request()))
        assertEquals(1200, table.cash(ANN))
    }

    @Test
    fun tradesThatMakeNoSenseAreRefused() {
        table.owns(ANN, PEBBLE)
        table.refused(ANN, OfferTrade(BEN, Side(), Side()), "Choose something to trade.")
        table.refused(ANN, OfferTrade(BEN, Side(cash = 5), Side(cash = 6)), "Only one side of a trade can pay cash.")
        table.refused(ANN, OfferTrade(BEN, Side(cash = 1001), Side()), "You only have 1000.")
        table.refused(ANN, OfferTrade(BEN, Side(cash = -1), Side()), "Enter an amount from 1 to 1000000.")
        table.refused(ANN, OfferTrade(BEN, Side(), Side(properties = listOf(PEBBLE))), "Ben does not own Pebble Row.")
        table.refused(ANN, OfferTrade(BEN, Side(releaseCards = 1), Side()), "Ann does not have that many release cards.")
        table.refused(ANN, OfferTrade(ANN, Side(cash = 5), Side()), "Choose someone other than yourself.")
    }

    @Test
    fun everythingIsCheckedAgainWhenTheyAgree() {
        table.owns(ANN, PEBBLE)
        table.does(ANN, OfferTrade(BEN, Side(properties = listOf(PEBBLE)), Side(cash = 1500)))
        table.cannotPay(BEN, Approve(table.request()), owed = 1500, couldRaise = 0)
        table.refused(BEN, GoBankrupt(Debt.Bill(table.request())), "That bill is not yours.")
        table.does(ANN, OfferTrade(CAT, Side(properties = listOf(PEBBLE)), Side(cash = 10)))
        table.does(CAT, Approve(table.request()))
        table.gets(BEN, CollectFromBank(600))
        table.refused(BEN, Approve(table.request()), "Ann does not own Pebble Row.")
    }

    @Test
    fun buildingsComeWithAWarning() {
        table.owns(ANN, *SLATE.toTypedArray())
        table.gets(ANN, SetLevel(SLATE, 1))
        val offer = OfferTrade(BEN, Side(properties = listOf(PEBBLE)), Side(cash = 10))
        table.warned(ANN, offer, "The Slate set has buildings. They stay on their streets.")
        table.does(ANN, offer, override = true)
        table.does(BEN, Approve(table.request()))
        assertEquals(Holding(BEN, level = 1), table.state.holdings[PEBBLE])
    }

    @Test
    fun bankruptcyCancelsOffers() {
        table.does(ANN, OfferTrade(BEN, Side(cash = 5), Side()))
        table.does(BEN, GoBankrupt(Debt.Owed(Pay(listOf(Account.Bank), 1001))))
        assertEquals(emptyList(), table.state.requests)
    }
}
