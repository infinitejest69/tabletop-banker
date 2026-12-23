package org.tabletopbanker.engine

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BoardTest {
    private val files = File(System.getProperty("boards"))
        .listFiles { file -> file.name.endsWith(".json") && file.name != "board.schema.json" }!!
    private val board = Board.parse(File(System.getProperty("boards"), "saltmarsh-bay.json").readText())

    @Test
    fun everyBundledBoardIsValid() {
        assertTrue(files.isNotEmpty())
        files.forEach { assertEquals(emptyList(), Board.parse(it.readText()).problems(), it.name) }
    }

    @Test
    fun aStreetWithAMissingRentIsRefused() {
        val set = board.sets.first()
        val street = set.streets.first()
        val broken = board.copy(sets = listOf(set.copy(streets = listOf(street.copy(rents = street.rents.drop(1))))))
        assertContains(broken.problems(), "${street.name} needs 6 rents.")
    }

    @Test
    fun aRepeatedPropertyIdIsRefused() {
        val id = board.sets.first().streets.first().id
        val places = board.utilities.places.map { it.copy(id = id) }
        val broken = board.copy(utilities = board.utilities.copy(places = places))
        assertContains(broken.problems(), "The property id $id is used twice.")
    }

    @Test
    fun anUnknownFieldIsRefusedSoTypingMistakesAreNoticed() {
        assertFailsWith<IllegalArgumentException> { Board.parse("""{"version": 1, "nmae": "Typo"}""") }
    }
}
