package org.tabletopbanker.engine

import kotlin.test.Test
import kotlin.test.assertEquals

class UndoTest {
    private val table = Table()

    private fun undone(vararg agree: String, by: String = agree.first(), number: Int = table.game.log.last().number) {
        table.does(by, Undo(number))
        agree.filter { it != by }.forEach { table.does(it, Approve(table.request())) }
    }

    @Test
    fun aPaymentBetweenPlayersNeedsTheOtherToAgree() {
        val entry = table.does(BEN, Pay(listOf(Account.Player(CAT)), 50))
        table.refused(ANN, Undo(entry.number), "Only the players it affects can undo that.")
        table.does(BEN, Undo(entry.number))
        assertEquals(950, table.cash(BEN))
        table.refused(CAT, Undo(entry.number), "Someone has already asked to undo that.")
        table.refused(ANN, Approve(table.request()), "Nobody is waiting for your answer to that.")
        table.does(CAT, Approve(table.request()))
        assertEquals(listOf(1000L, 1000L), listOf(table.cash(BEN), table.cash(CAT)))
        table.refused(BEN, Undo(entry.number), "That has already been undone.")
        table.refused(BEN, Undo(table.game.log.last().number), "That cannot be undone.")
    }

    @Test
    fun everyoneAffectedHasToAgree() {
        val entry = table.does(ANN, Pay(listOf(Account.Player(BEN), Account.Player(CAT)), 50))
        table.does(ANN, Undo(entry.number))
        table.does(CAT, Approve(table.request()))
        table.refused(CAT, Approve(table.request()), "Nobody is waiting for your answer to that.")
        assertEquals(1050, table.cash(CAT))
        table.does(BEN, Approve(table.request()))
        assertEquals(1000, table.cash(CAT))

        val again = table.does(ANN, Pay(listOf(Account.Player(BEN), Account.Player(CAT)), 50))
        table.does(ANN, Undo(again.number))
        table.does(BEN, Decline(table.request()))
        assertEquals(emptyList(), table.state.requests)
        assertEquals(1050, table.cash(CAT))
    }

    @Test
    fun theBankerAgreesWhenTheBankIsInvolved() {
        table.does(BEN, PayFee("Harbour dues"))
        val paid = 1000 - table.cash(BEN)
        undone(BEN, ANN)
        assertEquals(1000, table.cash(BEN))
        assertEquals(0, table.state.pot)
        assertEquals(true, paid > 0)

        // The banker can undo their own at once, and so can anyone with an automatic bank.
        table.does(ANN, CollectPayday)
        undone(ANN)
        assertEquals(1000, table.cash(ANN))
        val quick = Table(Settings(1000, 200, automaticBank = true))
        quick.does(BEN, CollectPayday)
        quick.does(BEN, Undo(quick.game.log.last().number))
        assertEquals(1000, quick.cash(BEN))
    }

    @Test
    fun propertyBuildingsAndMortgagesGoBack() {
        table.owns(BEN, *SLATE.toTypedArray())
        val before = table.state
        for (action in listOf(SetLevel(SLATE, 3), Mortgage(PEBBLE))) {
            table.gets(BEN, action)
            undone(BEN, ANN)
            assertEquals(before.holdings, table.state.holdings)
            assertEquals(before.players, table.state.players)
        }
        table.gets(CAT, Buy(FERRY))
        undone(CAT, ANN)
        assertEquals(before.holdings, table.state.holdings)
        assertEquals(before.players, table.state.players)
    }

    @Test
    fun aTradeGoesBackCompletely() {
        table.owns(BEN, PEBBLE)
        table.gets(CAT, KeepReleaseCard)
        val before = table.state
        table.does(BEN, OfferTrade(CAT, Side(properties = listOf(PEBBLE)), Side(cash = 80, releaseCards = 1)))
        table.does(CAT, Approve(table.request()))
        undone(BEN, CAT)
        assertEquals(before.players, table.state.players)
        assertEquals(before.holdings, table.state.holdings)
    }

    @Test
    fun laterEventsCanBlockAnUndo() {
        table.gets(BEN, Buy(PEBBLE))
        val bought = table.game.log.last().number
        table.gets(BEN, Buy(NETMENDER))
        table.gets(BEN, SetLevel(SLATE, 1))
        val built = table.game.log.last().number
        table.refused(BEN, Undo(bought), "Pebble Row has changed since then.")
        table.gets(BEN, SetLevel(SLATE, 0))
        table.refused(BEN, Undo(built), "Pebble Row has changed since then.")

        val gift = table.does(BEN, Pay(listOf(Account.Player(CAT)), 50))
        table.setCash(CAT, 20)
        table.refused(BEN, Undo(gift.number), "Cat has spent the money since then.")

        val fee = table.does(BEN, Pay(listOf(Account.Pot), 10))
        table.gets(CAT, CollectPot)
        table.refused(BEN, Undo(fee.number), "The centre pot has been collected since then.")
        table.refused(BEN, Undo(999), "There is nothing to undo there.")
        table.refused(ANN, Undo(0), "That cannot be undone.")
    }

    @Test
    fun bankruptcyIsFinal() {
        val gift = table.does(BEN, Pay(listOf(Account.Player(CAT)), 50))
        table.does(CAT, Undo(gift.number))
        val out = table.does(BEN, GoBankrupt(Debt.Owed(Pay(listOf(Account.Bank), 1001))))
        assertEquals(emptyList(), table.state.requests)
        table.refused(ANN, Undo(out.number), "That cannot be undone.")
        table.refused(CAT, Undo(gift.number), "Ben is out of the game.")
    }

    @Test
    fun rentPaidAgainAfterAnUndoIsNotADoublePayment() {
        table.owns(ANN, PEBBLE)
        table.does(BEN, PayRent(PEBBLE))
        undone(BEN, ANN)
        table.does(BEN, PayRent(PEBBLE))
    }
}
