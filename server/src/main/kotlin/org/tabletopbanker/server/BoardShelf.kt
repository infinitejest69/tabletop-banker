package org.tabletopbanker.server

import kotlinx.serialization.SerializationException
import org.tabletopbanker.engine.Board
import java.io.File
import java.io.IOException

/** The boards people entered on this phone, one file each in [folder]. */
class BoardShelf(private val folder: File) {
    fun all(): List<Board> = folder.listFiles { file -> file.extension == "json" }.orEmpty().mapNotNull {
        try {
            Board.parse(it.readText())
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IOException) {
            null
        }
    }.sortedBy { it.name.lowercase() }

    /** Replaces a board with the same name. */
    fun save(board: Board) {
        folder.mkdirs()
        file(board.name).writeText(protocol.encodeToString(board))
    }

    fun delete(name: String) {
        file(name).delete()
    }

    // Names can hold anything, so the file is named after their bytes.
    private fun file(name: String) =
        File(folder, name.trim().lowercase().toByteArray().joinToString("") { "%02x".format(it) }.take(200) + ".json")

    companion object {
        /** Reads a typed, pasted or scanned board. Fails with a reason people can act on. */
        fun read(text: String): Board = try {
            Board.parse(if (BoardCode.isCode(text)) protocol.encodeToString(BoardCode.read(text)) else text)
        } catch (_: SerializationException) {
            throw IllegalArgumentException("That is not a board from this app. Copy all of the text, or scan the code under Share.")
        }
    }
}
