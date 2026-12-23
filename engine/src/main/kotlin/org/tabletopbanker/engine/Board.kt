package org.tabletopbanker.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Everything the bank needs to know about a board. Amounts are whole units of [currency]. */
@Serializable
data class Board(
    /** Lets editors find the schema. The app does not use it. */
    @SerialName("\$schema") val schema: String? = null,
    val version: Int,
    val name: String,
    val currency: String,
    val startingCash: Int,
    val payday: Int,
    val houses: Int,
    val hotels: Int,
    val fullSetMultiplier: Int,
    val sets: List<StreetSet>,
    val transport: Transport,
    val utilities: Utilities,
    val fees: List<Fee> = emptyList(),
    /** How many cards in the box let a player leave jail. */
    val releaseCards: Int = 2,
) {
    /** Every property, by id. */
    val properties: Map<String, Property> by lazy { Property.all(this) }

    fun property(id: String): Property = properties.getValue(id)

    /** Returns every problem found, so someone typing in a board can fix them together. */
    fun problems(): List<String> = buildList {
        fun check(ok: Boolean, message: String) {
            if (!ok) add(message)
        }
        check(version == VERSION, "Board version $version is not supported.")
        check(name.isNotBlank() && name.length <= LONGEST_NAME, "The board needs a name of up to $LONGEST_NAME letters.")
        check(currency.isNotBlank() && currency.length <= 3, "The currency needs a sign of up to 3 letters.")
        val names = sets.map { it.name } + sets.flatMap { set -> set.streets.map { it.name } } +
            (transport.places + utilities.places).map { it.name } + fees.map { it.name }
        check(names.all { it.isNotBlank() && it.length <= LONGEST_NAME }, "Every set, property and fee needs a name of up to $LONGEST_NAME letters.")
        val amounts = listOf(startingCash, payday, transport.price, utilities.price) + transport.rents + utilities.diceMultipliers +
            fees.map { it.amount } + sets.flatMap { set -> set.streets.flatMap { it.rents + it.price } + set.buildCost }
        check(amounts.all { it <= Rules.MOST_MONEY }, "Amounts can be up to ${Rules.MOST_MONEY}.")
        check(houses <= 1000 && hotels <= 1000 && releaseCards <= 100 && fullSetMultiplier <= 100, "One of the limits is too high.")
        check(names.size <= MOST_NAMES, "The board has too many sets, properties and fees.")
        check(startingCash > 0, "Starting cash must be more than zero.")
        check(payday >= 0, "Payday cannot be negative.")
        check(houses >= 0 && hotels >= 0, "The house and hotel limits cannot be negative.")
        check(releaseCards >= 0, "The number of release cards cannot be negative.")
        check(fullSetMultiplier >= 1, "The full set multiplier must be at least 1.")
        check(sets.isNotEmpty(), "The board needs at least one set.")
        for (set in sets) {
            check(COLOR.matches(set.color), "${set.name} needs a colour such as #3B34C9.")
            check(set.streets.isNotEmpty(), "${set.name} has no streets.")
            check(set.buildCost > 0, "${set.name} needs a building cost.")
            for (street in set.streets) {
                check(street.price > 0, "${street.name} needs a price.")
                check(street.rents.size == RENT_LEVELS, "${street.name} needs $RENT_LEVELS rents.")
                check(street.rents.all { it > 0 }, "${street.name} has a rent of zero or less.")
                check(street.rents == street.rents.sorted(), "${street.name} has rents that go down.")
            }
        }
        check(transport.price > 0, "Transport needs a price.")
        check(transport.rents.size == transport.places.size, "Transport needs one rent for each place.")
        check(transport.rents.all { it > 0 }, "Transport has a rent of zero or less.")
        check(utilities.price > 0, "Utilities need a price.")
        check(utilities.diceMultipliers.size == utilities.places.size, "Utilities need one multiplier for each place.")
        check(utilities.diceMultipliers.all { it > 0 }, "Utilities have a multiplier of zero or less.")
        check(fees.all { it.amount > 0 }, "Every fee must be more than zero.")

        val ids = sets.flatMap { set -> set.streets.map { it.id } } +
            transport.places.map { it.id } + utilities.places.map { it.id }
        check(ids.none { it.isBlank() }, "Every property needs an id.")
        duplicates(ids).forEach { add("The property id $it is used twice.") }
        duplicates(fees.map { it.name }).forEach { add("The fee $it is there twice.") }
        duplicates(sets.map { it.id }).forEach { add("The set id $it is used twice.") }
    }

    companion object {
        const val VERSION = 1
        private const val LONGEST_NAME = 40
        private const val MOST_NAMES = 100
        private val COLOR = Regex("#[0-9A-Fa-f]{6}")

        /** The board that comes with the app. */
        fun bundled(): Board = parse(checkNotNull(Board::class.java.getResource("/boards/saltmarsh-bay.json")).readText())

        /** No buildings, one to four houses, then a hotel. */
        const val RENT_LEVELS = 6

        /** The building level that means a hotel. */
        const val HOTEL = RENT_LEVELS - 1

        fun parse(text: String): Board {
            val board = Json.decodeFromString<Board>(text)
            val problems = board.problems()
            require(problems.isEmpty()) { problems.joinToString("\n") }
            return board
        }

        private fun duplicates(values: List<String>) =
            values.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
    }
}

@Serializable
data class StreetSet(
    val id: String,
    val name: String,
    val color: String,
    val buildCost: Int,
    val streets: List<Street>,
)

@Serializable
data class Street(val id: String, val name: String, val price: Int, val rents: List<Int>)

@Serializable
data class Place(val id: String, val name: String)

/** Rent depends on how many places the owner holds. */
@Serializable
data class Transport(val price: Int, val rents: List<Int>, val places: List<Place>)

/** Rent is the dice total times a multiplier, which depends on how many places the owner holds. */
@Serializable
data class Utilities(val price: Int, val diceMultipliers: List<Int>, val places: List<Place>)

@Serializable
data class Fee(val name: String, val amount: Int)
