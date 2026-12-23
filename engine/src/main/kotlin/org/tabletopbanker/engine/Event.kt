package org.tabletopbanker.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One accepted command and what it changed. [at] is the host's clock, in milliseconds. */
@Serializable
data class Entry(val number: Int, val at: Long, val command: String, val by: PlayerId, val events: List<Event>)

/** Something that happened. Replaying every event, in order, gives the state of the game. */
@Serializable
sealed interface Event

@Serializable
@SerialName("game-started")
data class GameStarted(
    val board: Board,
    val settings: Settings,
    val players: List<NewPlayer>,
    val banker: PlayerId,
    /** Tells copies of this game apart from other games. */
    val id: String = "",
    /** When the game ends by itself, on the host's clock. */
    val endsAt: Long? = null,
) : Event

/** The only event that changes how much money anyone has. */
@Serializable
@SerialName("money-moved")
data class MoneyMoved(
    val from: Account,
    val to: Account,
    val amount: Long,
    val reason: Reason,
    val property: String? = null,
    val note: String = "",
) : Event

/** Null means the bank. Buildings and mortgages stay with the property. */
@Serializable
@SerialName("property-moved")
data class PropertyMoved(val property: String, val from: PlayerId?, val to: PlayerId?) : Event

@Serializable
@SerialName("level-changed")
data class LevelChanged(val property: String, val from: Int, val to: Int) : Event

@Serializable
@SerialName("mortgage-changed")
data class MortgageChanged(val property: String, val mortgaged: Boolean) : Event

/** Null means the card is back in its pile. */
@Serializable
@SerialName("release-cards-moved")
data class ReleaseCardsMoved(val from: PlayerId?, val to: PlayerId?, val count: Int) : Event

@Serializable
@SerialName("request-made")
data class RequestMade(val request: Request) : Event

@Serializable
@SerialName("request-closed")
data class RequestClosed(val request: Int, val outcome: Outcome) : Event

@Serializable
@SerialName("undo-agreed")
data class UndoAgreed(val request: Int, val player: PlayerId) : Event

/** Comes with the events that put everything back. */
@Serializable
@SerialName("undone")
data class Undone(val entry: Int) : Event

@Serializable
@SerialName("auction-queued")
data class AuctionQueued(val property: String) : Event

/** Also sent to give a running auction a fresh clock, after the host was away. */
@Serializable
@SerialName("auction-started")
data class AuctionStarted(val property: String, val endsAt: Long) : Event

@Serializable
@SerialName("bid-made")
data class BidMade(val player: PlayerId, val amount: Long, val endsAt: Long) : Event

/** Nobody bid if [winner] is null. */
@Serializable
@SerialName("auction-ended")
data class AuctionEnded(val property: String, val winner: PlayerId?, val amount: Long) : Event

@Serializable
@SerialName("player-out")
data class PlayerOut(val player: PlayerId, val owedTo: Account) : Event

@Serializable
@SerialName("player-left")
data class PlayerLeft(val player: PlayerId) : Event

@Serializable
@SerialName("banker-changed")
data class BankerChanged(val player: PlayerId) : Event

/**
 * Another phone runs the game from here. The copy with the highest [term] is the real one. If two phones
 * take over at the same moment, [host] decides between them.
 */
@Serializable
@SerialName("host-changed")
data class HostChanged(val term: Int, val host: String = "") : Event

/** Time does not run while the game is put away. */
@Serializable
@SerialName("end-moved")
data class EndMoved(val endsAt: Long) : Event

@Serializable
@SerialName("game-won")
data class GameWon(val player: PlayerId) : Event

@Serializable
enum class Outcome { APPROVED, DECLINED, WITHDRAWN, CANCELLED, COUNTERED }

@Serializable
enum class Reason {
    START, PAYDAY, FROM_BANK, POT, PURCHASE, RENT, BUILDING, SALE, MORTGAGE, MORTGAGE_PAID_OFF, FEE, REPAIRS, OTHER, BANKRUPTCY,
    TRADE, UNDO, LEFT
}
