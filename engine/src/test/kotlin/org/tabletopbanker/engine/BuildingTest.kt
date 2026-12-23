package org.tabletopbanker.engine

import kotlin.test.Test
import kotlin.test.assertEquals

class BuildingTest {
    private val table = Table()

    @Test
    fun aWholeSetGoesStraightToHotelsAndBack() {
        table.owns(ANN, *SLATE.toTypedArray())
        table.does(ANN, SetLevel(SLATE, 5))
        assertEquals(1000 - 10 * 40, table.cash(ANN))
        assertEquals(testBoard.hotels - 2, table.state.hotelsLeft)
        assertEquals(testBoard.houses, table.state.housesLeft)
        table.does(ANN, SetLevel(SLATE, 0))
        assertEquals(1000 - 10 * 40 + 10 * 20, table.cash(ANN))
    }

    @Test
    fun impossibleBuildingIsRefused() {
        table.owns(ANN, PEBBLE, FERRY)
        table.owns(BEN, NETMENDER)
        table.refused(ANN, SetLevel(listOf(PEBBLE), 6), "A street has no buildings, 1 to 4 houses, or a hotel.")
        table.refused(ANN, SetLevel(emptyList(), 1), "Choose each street once.")
        table.refused(ANN, SetLevel(listOf(PEBBLE, PEBBLE), 1), "Choose each street once.")
        table.refused(ANN, SetLevel(listOf(FERRY), 1), "You can only build on streets.")
        table.refused(ANN, SetLevel(listOf(PEBBLE, COCKLE), 1), "Choose streets from one set.")
        table.refused(ANN, SetLevel(listOf(NETMENDER), 1), "Ann does not own Netmender Lane.")
        table.refused(ANN, SetLevel(listOf(PEBBLE), 0), "Nothing would change.")
        table.setCash(ANN, 30)
        // Pebble Row lends 27 and the ferry lends 95.
        val action = SetLevel(listOf(PEBBLE), 1)
        assertEquals(Decision.CannotPay(owed = 40, cash = 30, couldRaise = 122), table.submit(ANN, action, override = true))
    }

    @Test
    fun buildingAndSellingTogetherIsRefused() {
        table.owns(ANN, *SLATE.toTypedArray())
        table.does(ANN, SetLevel(listOf(PEBBLE), 2), override = true)
        table.refused(ANN, SetLevel(SLATE, 1), "Build and sell in separate requests.")
    }

    @Test
    fun usualRulesWarnAndCanBeOverridden() {
        table.owns(ANN, PEBBLE)
        table.warned(ANN, SetLevel(listOf(PEBBLE), 1), "Ann does not own the whole Slate set.")
        table.owns(ANN, NETMENDER)
        table.warned(ANN, SetLevel(listOf(PEBBLE), 2), "The Slate set would not be built evenly.")
        table.does(ANN, SetLevel(listOf(PEBBLE), 1))
        table.warned(ANN, Mortgage(NETMENDER), "The Slate set still has buildings.")
        table.does(ANN, Mortgage(NETMENDER), override = true)
        table.warned(
            ANN, SetLevel(listOf(PEBBLE), 2),
            "Part of the Slate set is mortgaged.", "The Slate set would not be built evenly.",
        )
        table.does(ANN, SetLevel(listOf(PEBBLE), 2), override = true)
        assertEquals(2, table.state.holdings[PEBBLE]!!.level)
    }

    @Test
    fun theBankRunsOutOfBuildings() {
        val table = Table(board = testBoard.copy(houses = 7, hotels = 1))
        table.owns(ANN, *SLATE.toTypedArray())
        table.warned(ANN, SetLevel(SLATE, 4), "The bank only has 7 houses left.")
        table.warned(ANN, SetLevel(SLATE, 5), "The bank only has 1 hotels left.")
        table.does(ANN, SetLevel(SLATE, 5), override = true)
        table.warned(ANN, SetLevel(SLATE, 4), "The bank only has 7 houses left.")
        table.does(ANN, SetLevel(SLATE, 3))
        assertEquals(1, table.state.housesLeft)
    }

    @Test
    fun theBankerSeesTheWarningsAndAnyNewOnes() {
        val table = Table(board = testBoard.copy(houses = 3))
        table.owns(BEN, PEBBLE)
        table.does(BEN, SetLevel(listOf(PEBBLE), 1), override = true)
        assertEquals(listOf("Ben does not own the whole Slate set."), table.state.requests.single().warnings)

        table.owns(ANN, COCKLE)
        table.does(ANN, SetLevel(listOf(COCKLE), 3), override = true)
        val waiting = table.state.requests.single().id
        table.warned(ANN, Approve(waiting), "The bank only has 0 houses left.")
        table.does(ANN, Approve(waiting), override = true)
        assertEquals(1, table.state.holdings[PEBBLE]!!.level)
    }

    @Test
    fun mortgagesLendHalfAndCostTenPercentToPayOff() {
        table.owns(BEN, PEBBLE)
        table.refused(BEN, PayOffMortgage(PEBBLE), "Pebble Row is not mortgaged.")
        table.gets(BEN, Mortgage(PEBBLE))
        assertEquals(1027, table.cash(BEN))
        table.refused(BEN, Mortgage(PEBBLE), "Pebble Row is already mortgaged.")
        table.refused(BEN, SetLevel(listOf(PEBBLE), 1), "Pebble Row is mortgaged.")
        table.refused(CAT, PayOffMortgage(PEBBLE), "Cat does not own Pebble Row.")
        table.gets(BEN, PayOffMortgage(PEBBLE))
        assertEquals(1027 - 27 - 3, table.cash(BEN))

        table.gets(BEN, SetLevel(listOf(PEBBLE), 1), override = true)
        table.refused(BEN, Mortgage(PEBBLE), "Sell the buildings on Pebble Row first.")
        table.refused(CAT, Mortgage(PEBBLE), "Cat does not own Pebble Row.")
    }

    @Test
    fun payingOffAMortgageNeedsTheMoney() {
        table.owns(ANN, PEBBLE)
        table.does(ANN, Mortgage(PEBBLE))
        table.setCash(ANN, 29)
        table.cannotPay(ANN, PayOffMortgage(PEBBLE), owed = 30, couldRaise = 0)
    }
}
