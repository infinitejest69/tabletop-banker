package org.tabletopbanker.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

typealias PlayerId = String

/** Somewhere money can be. */
@Serializable
sealed interface Account {
    @Serializable
    @SerialName("bank")
    data object Bank : Account

    @Serializable
    @SerialName("pot")
    data object Pot : Account

    @Serializable
    @SerialName("player")
    data class Player(val id: PlayerId) : Account
}

/**
 * Something a player wants to do. The host fills in [by] from the phone that sent it.
 *
 * [id] stays the same when a phone sends the command again, so it is only applied once.
 * [override] means the player has seen the warnings and wants to go ahead.
 */
@Serializable
data class Command(val id: String, val by: PlayerId, val action: Action, val override: Boolean = false)

@Serializable
sealed interface Action

/** The banker has to approve these, unless the banker asks or the bank is automatic. */
@Serializable
sealed interface BankAction : Action

/** The player pays these without asking anyone. */
@Serializable
sealed interface Payment : Action

@Serializable
@SerialName("collect-payday")
data object CollectPayday : BankAction

@Serializable
@SerialName("collect-from-bank")
data class CollectFromBank(val amount: Long, val note: String = "") : BankAction

/** Takes everything in the centre pot. */
@Serializable
@SerialName("collect-pot")
data object CollectPot : BankAction

@Serializable
@SerialName("keep-release-card")
data object KeepReleaseCard : BankAction

@Serializable
@SerialName("buy")
data class Buy(val property: String) : BankAction

/** Builds or sells until each street has [level] buildings, where 5 is a hotel. The streets must share a set. */
@Serializable
@SerialName("set-level")
data class SetLevel(val streets: List<String>, val level: Int) : BankAction

@Serializable
@SerialName("mortgage")
data class Mortgage(val property: String) : BankAction

@Serializable
@SerialName("pay-off-mortgage")
data class PayOffMortgage(val property: String) : BankAction

/** Puts a property nobody owns up for auction, or in the queue if one is already running. */
@Serializable
@SerialName("start-auction")
data class StartAuction(val property: String) : BankAction

/**
 * Takes [player] out of the game early. Their cash goes to the bank, and their property is put up for auction
 * if [auction] is set. Players ask for themselves, and the banker can do it for someone who has gone.
 */
@Serializable
@SerialName("leave-game")
data class LeaveGame(val player: PlayerId, val auction: Boolean) : BankAction

/** Ends the game now. Whoever is worth the most wins. */
@Serializable
@SerialName("end-game")
data object EndGame : BankAction

/** The banker makes someone else the banker. */
@Serializable
@SerialName("hand-over-bank")
data class HandOverBank(val to: PlayerId) : Action

/** [property] makes sure a slow phone does not bid on the next auction by mistake. */
@Serializable
@SerialName("bid")
data class Bid(val property: String, val amount: Long) : Action

/** What one player puts into a trade. */
@Serializable
data class Side(val cash: Long = 0, val properties: List<String> = emptyList(), val releaseCards: Int = 0) {
    val isEmpty: Boolean get() = cash == 0L && properties.isEmpty() && releaseCards == 0
}

/** Offers [give] for [get]. [answering] is the trade this replaces, which makes it a counter-offer. */
@Serializable
@SerialName("offer-trade")
data class OfferTrade(val to: PlayerId, val give: Side, val get: Side, val answering: Int? = null) : Action

/** Reverses everything in the log entry with this number, once everyone affected agrees. */
@Serializable
@SerialName("undo")
data class Undo(val entry: Int) : Action

/** Pays the same [amount] to each of [to]. */
@Serializable
@SerialName("pay")
data class Pay(val to: List<Account>, val amount: Long, val note: String = "") : Payment

/** One of the fees listed on the board, by name. */
@Serializable
@SerialName("pay-fee")
data class PayFee(val name: String) : Payment

/** A card that charges for every building the player owns. */
@Serializable
@SerialName("pay-repairs")
data class PayRepairs(val perHouse: Long, val perHotel: Long) : Payment

/**
 * [dice] is only needed for utilities. [card] means a card sent the player there, at a special rate:
 * double for transport, and the highest multiplier for utilities.
 */
@Serializable
@SerialName("pay-rent")
data class PayRent(val property: String, val dice: Int? = null, val card: Boolean = false) : Payment

/** Sent by the owner. The player who landed there has to approve it. */
@Serializable
@SerialName("charge-rent")
data class ChargeRent(val property: String, val from: PlayerId, val dice: Int? = null, val card: Boolean = false) : Action

/** Asks each of [from] for the same [amount]. Each of them approves their own part. */
@Serializable
@SerialName("ask-for-money")
data class AskForMoney(val from: List<PlayerId>, val amount: Long, val note: String = "") : Action

@Serializable
@SerialName("use-release-card")
data object UseReleaseCard : Action

@Serializable
@SerialName("approve")
data class Approve(val request: Int) : Action

@Serializable
@SerialName("decline")
data class Decline(val request: Int) : Action

/** Takes back a request the player made. */
@Serializable
@SerialName("withdraw")
data class Withdraw(val request: Int) : Action

@Serializable
@SerialName("go-bankrupt")
data class GoBankrupt(val debt: Debt) : Action

/** What a player cannot pay. */
@Serializable
sealed interface Debt {
    @Serializable
    @SerialName("bill")
    data class Bill(val request: Int) : Debt

    @Serializable
    @SerialName("payment")
    data class Owed(val payment: Payment) : Debt
}
