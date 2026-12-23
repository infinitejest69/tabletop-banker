package org.tabletopbanker.server

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.tabletopbanker.engine.Account
import org.tabletopbanker.engine.Action
import org.tabletopbanker.engine.AuctionEnded
import org.tabletopbanker.engine.Board
import org.tabletopbanker.engine.Holding
import org.tabletopbanker.engine.Reason
import org.tabletopbanker.engine.Request
import org.tabletopbanker.engine.Settings

/** The messages between phones and the host. web/src/protocol.ts has the same shapes. */
val protocol = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
}

/**
 * The first message on every connection. [phone] is a secret the phone made up and keeps,
 * so the host knows which players it holds after a lost connection.
 */
@Serializable
data class Hello(val phone: String)

/** Something a phone asks for. [id] stays the same when it is sent again, so it only happens once. */
@Serializable
data class Message(val id: String, val body: Body)

@Serializable
sealed interface Body {
    /** Adds a player to this phone, before the game starts. */
    @Serializable
    @SerialName("join")
    data class Join(val name: String) : Body

    /** Removes a player before the game starts. */
    @Serializable
    @SerialName("remove")
    data class Remove(val seat: String) : Body

    @Serializable
    @SerialName("settings")
    data class Change(val settings: Settings) : Body

    @Serializable
    @SerialName("start")
    data object Start : Body

    /** The host lets another phone take over a player. */
    @Serializable
    @SerialName("free")
    data class Free(val seat: String) : Body

    /** Takes over a player the host has freed. */
    @Serializable
    @SerialName("claim")
    data class Claim(val seat: String) : Body

    /** Back to the lobby with the same players, once the game is over. */
    @Serializable
    @SerialName("again")
    data object Again : Body

    @Serializable
    @SerialName("play")
    data class Play(val seat: String, val action: Action, val override: Boolean = false) : Body
}

/** Everything the host sends. */
@Serializable
sealed interface Update {
    @Serializable
    @SerialName("board")
    data class ForBoard(val board: Board) : Update

    /** Sent regularly, so a phone notices when the connection is dead. [address] is where others can join. */
    @Serializable
    @SerialName("beat")
    data class Beat(val address: String?) : Update

    @Serializable
    @SerialName("reply")
    data class Reply(val id: String, val result: Result) : Update

    /** The whole table, as one phone may see it. */
    @Serializable
    @SerialName("table")
    data class View(
        val started: Boolean,
        /** This is the phone running the game. */
        val host: Boolean,
        val banker: String?,
        val settings: Settings,
        val seats: List<SeatView>,
        val pot: Long,
        /** Properties not listed here belong to the bank. */
        val holdings: Map<String, Holding>,
        val housesLeft: Int,
        val hotelsLeft: Int,
        val requests: List<Request>,
        /** For each player on this phone, their latest payments, newest first. */
        val accounts: Map<String, List<Line>>,
        /** The latest payments with the bank and the centre pot, newest first. */
        val bankLog: List<Line>,
        val auction: AuctionView?,
        /** Properties to auction next. */
        val auctionQueue: List<String>,
        val lastAuction: AuctionEnded?,
        val winner: String?,
    ) : Update
}

/** Phones have their own clocks, so this says how long is [left] in milliseconds. */
@Serializable
data class AuctionView(val property: String, val left: Long, val bid: Long, val bidder: String?)

@Serializable
data class SeatView(
    val id: String,
    val name: String,
    /** This phone plays for them. */
    val mine: Boolean,
    val online: Boolean,
    /** No phone plays for them, so another one can take over. */
    val free: Boolean,
    /** Null when balances are private and this is someone else's. */
    val cash: Long?,
    val releaseCards: Int,
    val out: Boolean,
)

/**
 * One payment, or one property or release card that changed hands, with an [amount] of 0. The amount is
 * null when it is private. [after] is the balance it left, in a player's own list. Everything that
 * happened at once has the same [entry], and is undone together.
 */
@Serializable
data class Line(
    val id: Int,
    val from: Account,
    val to: Account,
    val amount: Long?,
    val reason: Reason,
    val property: String?,
    val note: String,
    val entry: Int,
    val undo: UndoState,
    val after: Long? = null,
)

@Serializable
enum class UndoState { POSSIBLE, NEVER, DONE }

@Serializable
sealed interface Result {
    @Serializable
    @SerialName("done")
    data object Done : Result

    @Serializable
    @SerialName("refused")
    data class Refused(val reason: String) : Result

    /** Send it again, with a new id and override, to go ahead. */
    @Serializable
    @SerialName("warned")
    data class Warned(val warnings: List<String>) : Result

    @Serializable
    @SerialName("cannot-pay")
    data class CannotPay(val owed: Long, val cash: Long, val couldRaise: Long) : Result
}
