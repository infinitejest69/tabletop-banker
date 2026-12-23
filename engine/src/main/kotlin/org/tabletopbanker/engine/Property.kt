package org.tabletopbanker.engine

/** One thing a player can own, with everything the rules need to know about it. */
class Property internal constructor(
    val id: String,
    val name: String,
    val kind: Kind,
    val price: Long,
    /** For streets, by building level. Otherwise by how many of the group the owner holds. */
    val rents: List<Int>,
    /** Every property in the same set, including this one. */
    val group: List<String>,
    /** Only streets have a set. */
    val set: StreetSet?,
) {
    enum class Kind { STREET, TRANSPORT, UTILITY }

    /** What the bank lends on it. */
    val mortgage: Long get() = price / 2

    /** The loan and 10% interest, rounded up. */
    val payOff: Long get() = mortgage + (mortgage + 9) / 10

    /** What the bank pays for each building. */
    val buildingSale: Long get() = (set?.buildCost ?: 0) / 2L

    internal companion object {
        fun all(board: Board): Map<String, Property> = buildList {
            for (set in board.sets) for (street in set.streets) {
                add(Property(street.id, street.name, Kind.STREET, street.price.toLong(), street.rents, set.streets.map { it.id }, set))
            }
            fun places(kind: Kind, price: Int, rents: List<Int>, places: List<Place>) = places.forEach { place ->
                add(Property(place.id, place.name, kind, price.toLong(), rents, places.map { it.id }, null))
            }
            places(Kind.TRANSPORT, board.transport.price, board.transport.rents, board.transport.places)
            places(Kind.UTILITY, board.utilities.price, board.utilities.diceMultipliers, board.utilities.places)
        }.associateBy { it.id }
    }
}
