package org.tabletopbanker.server

import org.tabletopbanker.engine.Board
import java.math.BigInteger
import java.util.zip.Deflater
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Codes leave ids out, because people only see names. */
internal fun Board.withoutIds() = copy(
    schema = null,
    sets = sets.map { set -> set.copy(id = "", streets = set.streets.map { it.copy(id = "") }) },
    transport = transport.copy(places = transport.places.map { it.copy(id = "") }),
    utilities = utilities.copy(places = utilities.places.map { it.copy(id = "") }),
)

class BoardCodeTest {
    private val board = Board.bundled().copy(schema = null, name = "Kitchen table")

    @Test
    fun aBoardComesBackTheSame() {
        val code = BoardCode.of(board)
        assertEquals(board.withoutIds(), BoardShelf.read(code).withoutIds())
        assertTrue(code.length < 1153, "${code.length} characters make the code too dense to scan easily.")
        assertTrue(code.all { it in "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789:" })
    }

    @Test
    fun accentsAndSymbolsSurvive() {
        val odd = board.copy(name = "Café “Zoë” 🎲", currency = "€")
        assertEquals(odd.withoutIds(), BoardShelf.read(BoardCode.of(odd)).withoutIds())
    }

    @Test
    fun aScannedBoardStillHasToFollowTheRules() {
        val broken = board.copy(startingCash = 0, transport = board.transport.copy(price = 0))
        val problem = assertFailsWith<IllegalArgumentException> { BoardShelf.read(BoardCode.of(broken)) }
        assertEquals("Starting cash must be more than zero.\nTransport needs a price.", problem.message)
    }

    @Test
    fun aBoardWithoutStationsUtilitiesOrFeesFits() {
        val small = board.copy(transport = board.transport.copy(rents = emptyList(), places = emptyList()),
            utilities = board.utilities.copy(diceMultipliers = emptyList(), places = emptyList()), fees = emptyList())
        assertEquals(small.withoutIds(), BoardShelf.read(BoardCode.of(small)).withoutIds())
    }

    @Test
    fun otherCodesAreRefusedWithAReason() {
        val code = BoardCode.of(board)
        val wrong = listOf("https://example.org/menu", "TB1:", "TB1:HELLO", "TB1:-5", "TB1:!?", code.dropLast(200), code.replaceRange(300, 310, "0000000000"), "TB1:" + "Z".repeat(9000), bomb())
        for (text in wrong) {
            val problem = assertFailsWith<IllegalArgumentException>(text.take(30)) { BoardShelf.read(text) }
            assertTrue("not a board from this app" in problem.message!!, problem.message)
        }
    }

    /** A short code that would unpack to megabytes. */
    private fun bomb(): String {
        val packed = ByteArray(20_000)
        val size = Deflater(9).run { setInput(ByteArray(2_000_000)); finish(); deflate(packed) }
        return "TB1:" + BigInteger(1, packed.copyOf(size)).toString(36).uppercase()
    }
}
