package org.tabletopbanker.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What the host chooses before the game. */
@Serializable
data class Settings(
    val startingCash: Long,
    val payday: Long,
    /** Fees and repairs go to the pot when it is in play, and to the bank when it is not. */
    val centrePot: Boolean = true,
    /** Approves every request to the bank straight away. */
    val automaticBank: Boolean = false,
    /** Players only see their own balance. The rules ignore this, and the host leaves the amounts out. */
    val privateBalances: Boolean = false,
    /** The game ends by itself after this many minutes, and whoever is worth the most wins. */
    val minutes: Int? = null,
) {
    companion object {
        fun from(board: Board) = Settings(board.startingCash.toLong(), board.payday.toLong())
    }
}

@Serializable
data class NewPlayer(val id: PlayerId, val name: String)

@Serializable
data class Player(
    val id: PlayerId,
    val name: String,
    val cash: Long = 0,
    val releaseCards: Int = 0,
    val out: Boolean = false,
)

/** A property someone owns. [level] is 1 to 4 for houses and 5 for a hotel. */
@Serializable
data class Holding(val owner: PlayerId, val level: Int = 0, val mortgaged: Boolean = false)

/** Something waiting for an answer. [warnings] are the ones the player who asked chose to override. */
@Serializable
data class Request(val id: Int, val by: PlayerId, val ask: Ask, val warnings: List<String> = emptyList())

@Serializable
sealed interface Ask {
    /** The banker answers this. */
    @Serializable
    @SerialName("bank")
    data class OfBank(val action: BankAction) : Ask

    /** [from] answers this. The amount is fixed when they are asked. */
    @Serializable
    @SerialName("money")
    data class OfPlayer(
        val from: PlayerId,
        val amount: Long,
        val reason: Reason,
        val property: String? = null,
        val note: String = "",
    ) : Ask

    /** [with] answers this. */
    @Serializable
    @SerialName("trade")
    data class Trade(val with: PlayerId, val give: Side, val get: Side) : Ask

    /** Everyone in [waitingFor] has to agree. The rest says what would be reversed. */
    @Serializable
    @SerialName("undo")
    data class ToUndo(
        val entry: Int,
        val waitingFor: List<PlayerId>,
        val money: List<MoneyMoved>,
        val properties: List<PropertyMoved>,
    ) : Ask
}

/** The highest bid so far, on the host's clock. [bidder] is null until someone bids. */
@Serializable
data class Auction(val property: String, val endsAt: Long, val bid: Long = 0, val bidder: PlayerId? = null)

@Serializable
data class GameState(
    val board: Board,
    val settings: Settings,
    val banker: PlayerId,
    val players: List<Player>,
    /** What the bank has taken in, less what it has paid out. Usually negative. */
    val bank: Long = 0,
    val pot: Long = 0,
    /** Properties not listed here belong to the bank. */
    val holdings: Map<String, Holding> = emptyMap(),
    val requests: List<Request> = emptyList(),
    val nextRequest: Int = 1,
    val auction: Auction? = null,
    /** Properties to auction next. */
    val auctionQueue: List<String> = emptyList(),
    val lastAuction: AuctionEnded? = null,
    /** The numbers of the log entries that were reversed. */
    val undone: Set<Int> = emptySet(),
    val winner: PlayerId? = null,
    val id: String = "",
    /** Goes up every time another phone takes over the game. */
    val term: Int = 1,
    /** Made up by the phone that took over. */
    val host: String = "",
    val endsAt: Long? = null,
) {
    fun player(id: PlayerId): Player? = players.find { it.id == id }

    fun ownedBy(id: PlayerId): Map<String, Holding> = holdings.filterValues { it.owner == id }

    /** What the player leading an auction has to keep, because they pay as soon as it ends. */
    fun setAside(id: PlayerId): Long = auction?.takeIf { it.bidder == id }?.bid ?: 0

    val housesLeft: Int get() = board.houses - holdings.values.sumOf { if (it.level < Board.HOTEL) it.level else 0 }

    val hotelsLeft: Int get() = board.hotels - holdings.values.count { it.level == Board.HOTEL }

    /** Cash a player could get by selling every building and mortgaging every property. */
    fun couldRaise(id: PlayerId): Long = ownedBy(id).entries.sumOf { (key, holding) ->
        val property = board.property(key)
        holding.level * property.buildingSale + if (holding.mortgaged) 0 else property.mortgage
    }

    /** Cash, property at its price less any loan, and buildings at what they cost. */
    fun netWorth(id: PlayerId): Long = (player(id)?.cash ?: 0) + ownedBy(id).entries.sumOf { (key, holding) ->
        val property = board.property(key)
        property.price - (if (holding.mortgaged) property.mortgage else 0) + holding.level * (property.set?.buildCost ?: 0).toLong()
    }

    /** Who wins if the game ends now. More cash decides a tie, and then the order they joined. */
    internal fun richest(): PlayerId =
        players.filter { !it.out }.maxWith(compareBy({ netWorth(it.id) }, { it.cash }, { -players.indexOf(it) })).id

    /** An undo that waited for the old banker has to be asked for again. */
    internal fun newBanker(player: PlayerId): List<Event> =
        requests.filter { (it.ask as? Ask.ToUndo)?.waitingFor?.contains(banker) ?: false }.map { RequestClosed(it.id, Outcome.CANCELLED) } +
            BankerChanged(player)

    fun after(event: Event): GameState = when (event) {
        is GameStarted -> error("A game can only start once.")
        is MoneyMoved -> {
            require(event.amount > 0) { "Only a positive amount can move." }
            add(event.from, -event.amount).add(event.to, event.amount)
        }
        is PropertyMoved -> {
            require(holdings[event.property]?.owner == event.from) { "${event.property} is not theirs to move." }
            val holding = holdings[event.property]
            copy(
                holdings = when (event.to) {
                    null -> holdings - event.property
                    else -> holdings + (event.property to (holding?.copy(owner = event.to) ?: Holding(event.to)))
                },
            )
        }
        is LevelChanged -> change(event.property) { it.copy(level = event.to) }
        is MortgageChanged -> change(event.property) { it.copy(mortgaged = event.mortgaged) }
        is ReleaseCardsMoved -> copy(
            players = players.map {
                when (it.id) {
                    event.from -> it.copy(releaseCards = it.releaseCards - event.count)
                    event.to -> it.copy(releaseCards = it.releaseCards + event.count)
                    else -> it
                }
            },
        )
        is RequestMade -> copy(requests = requests + event.request, nextRequest = event.request.id + 1)
        is RequestClosed -> copy(requests = requests.filter { it.id != event.request })
        is PlayerOut -> copy(players = players.map { if (it.id == event.player) it.copy(out = true) else it })
        is PlayerLeft -> copy(players = players.map { if (it.id == event.player) it.copy(out = true) else it })
        is GameWon -> copy(winner = event.player, auction = null, auctionQueue = emptyList(), requests = emptyList())
        is BankerChanged -> copy(banker = event.player)
        is HostChanged -> copy(term = event.term, host = event.host)
        is EndMoved -> copy(endsAt = event.endsAt)
        is UndoAgreed -> copy(
            requests = requests.map {
                val ask = it.ask
                if (it.id == event.request && ask is Ask.ToUndo) it.copy(ask = ask.copy(waitingFor = ask.waitingFor - event.player)) else it
            },
        )
        is Undone -> copy(undone = undone + event.entry)
        is AuctionQueued -> copy(auctionQueue = auctionQueue + event.property)
        is AuctionStarted -> copy(
            auction = auction?.copy(endsAt = event.endsAt) ?: Auction(event.property, event.endsAt),
            auctionQueue = auctionQueue - event.property,
        )
        is BidMade -> copy(auction = auction?.copy(endsAt = event.endsAt, bid = event.amount, bidder = event.player))
        is AuctionEnded -> copy(auction = null, lastAuction = event)
    }

    private fun add(account: Account, amount: Long): GameState = when (account) {
        Account.Bank -> copy(bank = bank + amount)
        Account.Pot -> copy(pot = pot + amount)
        is Account.Player -> {
            require(player(account.id) != null) { "There is no player ${account.id}." }
            copy(players = players.map { if (it.id == account.id) it.copy(cash = it.cash + amount) else it })
        }
    }

    private fun change(property: String, change: (Holding) -> Holding): GameState =
        copy(holdings = holdings + (property to change(holdings.getValue(property))))

    companion object {
        fun after(start: GameStarted) = GameState(
            board = start.board,
            settings = start.settings,
            banker = start.banker,
            players = start.players.map { Player(it.id, it.name) },
            id = start.id,
            endsAt = start.endsAt,
        )
    }
}
