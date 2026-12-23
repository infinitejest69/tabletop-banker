package org.tabletopbanker.server

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import org.tabletopbanker.engine.Entry
import org.tabletopbanker.engine.Game
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Who sits where. [host] marks the host's own players. [keeper] is the address of their phone,
 * if it keeps a copy of the game.
 */
@Serializable
data class SavedSeat(val id: String, val name: String, val phone: String?, val host: Boolean = false, val keeper: String? = null)

class SavedGame(val seats: List<SavedSeat>, val log: List<Entry>) {
    /** The secret the host had. Using it again lets the host take its seats back from a phone that took over. */
    val hostPhone: String? get() = seats.find { it.host }?.phone
}

/**
 * Keeps one game in [file], with a line for everything that happens. Each line is on the disk before
 * any phone hears about it, so a crash or a flat battery loses nothing that players have seen.
 */
class GameStore(private val file: File) {
    @Serializable
    private data class Line(val seats: List<SavedSeat>? = null, val entry: Entry? = null)

    /** Like [read], and also drops a damaged last line, so the game can go on in this file. */
    fun load(): SavedGame? = read()?.also { begin(it.seats, it.log) }

    /** The saved game, or null if there is none, it is over, or the file is damaged. Changes nothing. */
    fun read(): SavedGame? {
        if (!file.isFile) return null
        val lines = mutableListOf<Line>()
        for (text in file.readLines()) {
            // Only the last line can be cut short, if the phone died while writing it.
            lines += try {
                protocol.decodeFromString<Line>(text)
            } catch (_: SerializationException) {
                break
            }
        }
        val seats = lines.mapNotNull { it.seats }.lastOrNull() ?: return null
        val log = lines.mapNotNull { it.entry }
        val over = try {
            Game.replay(log).state.winner != null
        } catch (_: IllegalArgumentException) {
            return null
        }
        return if (over) null else SavedGame(seats, log)
    }

    /** Replaces whatever was saved before. */
    fun begin(seats: List<SavedSeat>, log: List<Entry>) {
        val fresh = File(file.path + ".new")
        FileOutputStream(fresh).use { write(it, listOf(Line(seats = seats)) + log.map { entry -> Line(entry = entry) }) }
        Files.move(fresh.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    /** Keeps the file, but stops offering the game, because another phone runs it now. */
    fun retire() {
        if (file.isFile) Files.move(file.toPath(), File(file.path + ".old").toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    fun delete() {
        file.delete()
    }

    fun add(entry: Entry) = add(Line(entry = entry))

    fun add(seats: List<SavedSeat>) = add(Line(seats = seats))

    private fun add(line: Line) = FileOutputStream(file, true).use { write(it, listOf(line)) }

    @Throws(IOException::class)
    private fun write(output: FileOutputStream, lines: List<Line>) {
        output.write(lines.joinToString("") { protocol.encodeToString(it) + "\n" }.toByteArray())
        output.fd.sync()
    }
}
