package org.tabletopbanker.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.tabletopbanker.engine.Entry
import org.tabletopbanker.engine.Game
import org.tabletopbanker.engine.GameState
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.util.UUID

/** Which game a phone runs, and which takeover it dates from. Anyone on the wifi may ask for this. */
@Serializable
data class GameTag(val id: String, val term: Int, val host: String) {
    /** Whether this phone runs a later version of the same game. */
    fun replaces(other: GameTag): Boolean =
        id.isNotEmpty() && id == other.id && compareValuesBy(this, other, { it.term }, { it.host }) > 0

    companion object {
        fun of(state: GameState) = GameTag(state.id, state.term, state.host)

        /** What the phone at [address] runs, or null if it does not answer or runs nothing. */
        suspend fun at(address: String): GameTag? = withContext(Dispatchers.IO) {
            try {
                val (code, text) = fetch("http://$address/game", WAIT_MS)
                if (code == HttpURLConnection.HTTP_OK) protocol.decodeFromString<GameTag>(text) else null
            } catch (_: IOException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }

        private const val WAIT_MS = 1500
    }
}

/** News for a phone that keeps a copy: everything from entry number [from]. */
@Serializable
data class CopyNews(
    val tag: GameTag,
    /** Changes with every save. The phone sends it back to wait for the next one. */
    val version: Long,
    val from: Int,
    val seats: List<SavedSeat>,
    val entries: List<Entry>,
)

/** Keeps a copy of a game that another phone hosts, so this phone can take over if that one is lost. */
class CopyKeeper(folder: File, private val phone: String) {
    private val store = GameStore(File(folder, "copy"))

    /** The address of the host the copy came from. */
    private val source = File(folder, "copy-source")

    enum class Status {
        /** The host has not asked this phone to keep a copy. */
        NONE,
        KEEPING,

        /** The host has been silent for a while, and this phone could take over. */
        HOST_LOST,
    }

    private val current = MutableStateFlow(Status.NONE)
    val status: StateFlow<Status> = current.asStateFlow()

    private var tag: GameTag? = null
    private var version = 0L
    private var entries = 0
    private var seats = emptyList<SavedSeat>()

    /** The copy, if there is one and its game is not over. */
    fun kept(): SavedGame? = store.read()

    fun forget() = store.delete()

    /** Follows the host at [address] until it is cancelled. */
    suspend fun follow(address: String): Nothing {
        current.value = Status.NONE
        // The host may be lost while this app was closed, so a copy from the same host is still good.
        tag = withContext(Dispatchers.IO) {
            val kept = if (source.isFile && source.readText() == address) store.load() else null
            if (kept == null) store.delete()
            source.writeText(address)
            kept?.let { GameTag.of(Game.replay(it.log).state) }
        }
        version = 0
        entries = 0
        var heard = System.nanoTime()
        while (true) {
            val status = withContext(Dispatchers.IO) { ask(address) }
            if (status != Status.HOST_LOST) heard = System.nanoTime()
            when (status) {
                Status.KEEPING -> current.value = status
                Status.NONE -> {
                    if (tag != null) withContext(Dispatchers.IO) { store.delete() }
                    tag = null
                    current.value = status
                    delay(ASK_AGAIN_MS)
                }
                Status.HOST_LOST -> {
                    if (tag != null && System.nanoTime() - heard > LOST_NS) current.value = status
                    delay(RETRY_MS)
                }
            }
        }
    }

    /** Waits for news from the host and keeps it. */
    private fun ask(address: String): Status {
        val asked = tag
        val url = "http://$address/copy?id=${asked?.id.orEmpty()}&term=${asked?.term ?: 0}&version=$version&from=$entries"
        return try {
            val (code, text) = fetch(url, GameHost.COPY_WAIT.inWholeMilliseconds.toInt() + 3000, phone)
            when (code) {
                HttpURLConnection.HTTP_OK -> if (keep(protocol.decodeFromString<CopyNews>(text))) Status.KEEPING else Status.NONE
                HttpURLConnection.HTTP_NO_CONTENT -> Status.KEEPING
                else -> Status.NONE
            }
        } catch (_: IOException) {
            Status.HOST_LOST
        } catch (_: IllegalArgumentException) {
            Status.HOST_LOST
        }
    }

    /** Returns false if it cannot be saved here. The next try then starts from the beginning. */
    private fun keep(news: CopyNews): Boolean {
        try {
            if (news.from == 0) {
                store.begin(news.seats, news.entries)
            } else {
                require(news.tag == tag && news.from == entries) { "Part of the game is missing." }
                news.entries.forEach(store::add)
                if (news.seats != seats) store.add(news.seats)
            }
        } catch (_: IOException) {
            return false
        }
        tag = news.tag
        version = news.version
        seats = news.seats
        entries = news.from + news.entries.size
        return true
    }

    /**
     * Turns the copy into this phone's own game, saved in [target] and ready to host.
     * Returns the reason if it cannot. Stop following the host first.
     */
    suspend fun takeOver(target: GameStore, at: Long): String? {
        val copy = withContext(Dispatchers.IO) { kept() } ?: return "This phone has no copy of the game."
        val host = source.readText()
        val game = Game.replay(copy.log)
        val old = GameTag.of(game.state)
        if (GameTag.at(host)?.id == old.id) return "The host is back, so nobody has to take over."
        val others = copy.seats.filter { it.phone != phone }.mapNotNull { it.keeper }.distinct().map { "$it:${GameHost.PORT}" }
        if (others.any { GameTag.at(it)?.replaces(old) == true }) return "Another phone has already taken over. This one will join it."

        val mine = copy.seats.filter { it.phone == phone }.map { it.id }
        val banker = mine.find { game.state.player(it)?.out == false } ?: mine.firstOrNull() ?: return "Nobody on this phone is in the game."
        game.carryOn(at)
        game.takeOver(banker, at, UUID.randomUUID().toString())
        withContext(Dispatchers.IO) {
            target.retire()
            target.begin(copy.seats.map { it.copy(host = it.phone == phone, keeper = it.keeper.takeIf { _ -> it.phone != phone }) }, game.log)
            store.delete()
        }
        return null
    }

    private companion object {
        const val LOST_NS = 8_000_000_000L
        const val RETRY_MS = 1000L
        const val ASK_AGAIN_MS = 3000L
    }
}

/** The status code and the text of the answer. */
private fun fetch(url: String, waitMs: Int, phone: String? = null): Pair<Int, String> {
    val connection = URI(url).toURL().openConnection() as HttpURLConnection
    return try {
        connection.connectTimeout = 1500
        connection.readTimeout = waitMs
        connection.useCaches = false
        phone?.let { connection.setRequestProperty(GameHost.PHONE_HEADER, it) }
        val code = connection.responseCode
        code to if (code == HttpURLConnection.HTTP_OK) connection.inputStream.use { it.readBytes().decodeToString() } else ""
    } finally {
        connection.disconnect()
    }
}
