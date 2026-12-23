package org.tabletopbanker.server

import kotlinx.serialization.SerializationException
import org.tabletopbanker.engine.Board
import org.tabletopbanker.engine.Fee
import org.tabletopbanker.engine.Place
import org.tabletopbanker.engine.Street
import org.tabletopbanker.engine.StreetSet
import org.tabletopbanker.engine.Transport
import org.tabletopbanker.engine.Utilities
import java.math.BigInteger
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * A board as text that is short enough for a QR code. The fewer squares a code has, the easier it is to scan,
 * so this leaves out names of fields and ids, and only uses digits and capitals, which QR codes pack tightly.
 * If the order of the lines ever changes, use a new [START].
 */
object BoardCode {
    private const val START = "TB1:"
    private const val RADIX = 36
    private const val LONGEST = 4296
    private const val MOST_BYTES = 65_536

    fun isCode(text: String) = text.startsWith(START)

    fun of(board: Board): String {
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        try {
            deflater.setInput(lines(board).joinToString("\n").toByteArray())
            deflater.finish()
            val packed = ByteArray(MOST_BYTES)
            val size = deflater.deflate(packed)
            // The first byte is never zero, so the number keeps all of them.
            return START + BigInteger(1, packed.copyOf(size)).toString(RADIX).uppercase()
        } finally {
            deflater.end()
        }
    }

    /** Fails if the code is damaged. The board still needs its own check, because anyone can make a code. */
    fun read(code: String): Board = try {
        board(unpack(code).split("\n").map { it.split("\t") }.iterator())
    } catch (problem: DataFormatException) {
        throw SerializationException("The code is damaged.", problem)
    } catch (problem: IllegalArgumentException) {
        throw SerializationException("The code is damaged.", problem)
    } catch (problem: IndexOutOfBoundsException) {
        throw SerializationException("The code is damaged.", problem)
    } catch (problem: NoSuchElementException) {
        throw SerializationException("The code is damaged.", problem)
    }

    private fun lines(board: Board): List<String> = buildList {
        fun line(vararg fields: Any) = add(fields.joinToString("\t") { it.toString().replace(Regex("[\t\n]"), " ") })
        with(board) { line(name, currency, startingCash, payday, houses, hotels, fullSetMultiplier, releaseCards, sets.size) }
        for (set in board.sets) {
            line(set.name, set.color, set.buildCost, set.streets.size)
            for (street in set.streets) line(street.name, street.price, *street.rents.toTypedArray())
        }
        with(board.transport) {
            line(price, *rents.toTypedArray())
            line(*places.map { it.name }.toTypedArray())
        }
        with(board.utilities) {
            line(price, *diceMultipliers.toTypedArray())
            line(*places.map { it.name }.toTypedArray())
        }
        for (fee in board.fees) line(fee.name, fee.amount)
    }

    private fun board(lines: Iterator<List<String>>): Board {
        var made = 0
        fun id() = "p${++made}"
        fun numbers(fields: List<String>) = fields.map { it.toInt() }
        fun places() = lines.next().filter { it.isNotEmpty() }.map { Place(id(), it) }
        val top = lines.next()
        val rules = numbers(top.drop(2))
        val sets = List(rules[6].also { require(it in 0..LONGEST) }) { at ->
            val (name, color, cost, streets) = lines.next()
            StreetSet("s$at", name, color, cost.toInt(), List(streets.toInt().also { require(it in 0..LONGEST) }) {
                val street = lines.next()
                val amounts = numbers(street.drop(1))
                Street(id(), street[0], amounts[0], amounts.drop(1))
            })
        }
        val transport = numbers(lines.next()).let { Transport(it[0], it.drop(1), places()) }
        val utilities = numbers(lines.next()).let { Utilities(it[0], it.drop(1), places()) }
        val fees = lines.asSequence().map { Fee(it[0], it[1].toInt()) }.toList()
        return Board(
            version = Board.VERSION, name = top[0], currency = top[1],
            startingCash = rules[0], payday = rules[1], houses = rules[2], hotels = rules[3],
            fullSetMultiplier = rules[4], releaseCards = rules[5],
            sets = sets, transport = transport, utilities = utilities, fees = fees,
        )
    }

    /** Never unpacks more than [MOST_BYTES], whatever the code says. */
    private fun unpack(code: String): String {
        require(code.length <= LONGEST)
        val packed = BigInteger(code.removePrefix(START), RADIX).toByteArray().dropWhile { it == 0.toByte() }.toByteArray()
        val inflater = Inflater()
        try {
            inflater.setInput(packed)
            val text = ByteArray(MOST_BYTES)
            val size = inflater.inflate(text)
            require(inflater.finished())
            return String(text, 0, size)
        } finally {
            inflater.end()
        }
    }
}
