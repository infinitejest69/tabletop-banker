package org.tabletopbanker.engine

/** Works out how to put back everything one log [entry] changed, starting from [state]. */
internal class Reversal(private val state: GameState, private val entry: Entry) {
    val money = entry.events.filterIsInstance<MoneyMoved>()
    val properties = entry.events.filterIsInstance<PropertyMoved>()
    private val levels = entry.events.filterIsInstance<LevelChanged>()
    private val mortgages = entry.events.filterIsInstance<MortgageChanged>()
    private val cards = entry.events.filterIsInstance<ReleaseCardsMoved>()

    /** Players whose money, property or cards would change. */
    val affected: Set<PlayerId> = buildSet {
        for (moved in money) for (account in listOf(moved.from, moved.to)) if (account is Account.Player) add(account.id)
        for (moved in properties) addAll(listOfNotNull(moved.from, moved.to))
        for (moved in cards) addAll(listOfNotNull(moved.from, moved.to))
    }

    /** The bank or the centre pot is on one side of it. */
    val withBank: Boolean =
        money.any { it.from !is Account.Player || it.to !is Account.Player } ||
            properties.any { it.from == null || it.to == null } || cards.any { it.from == null || it.to == null }

    fun events(): List<Event> =
        cards.map { ReleaseCardsMoved(it.to, it.from, it.count) } +
            mortgages.map { MortgageChanged(it.property, !it.mortgaged) } +
            levels.map { LevelChanged(it.property, it.to, it.from) } +
            properties.map { PropertyMoved(it.property, it.to, it.from) } +
            money.map { it.copy(from = it.to, to = it.from, reason = Reason.UNDO) } +
            Undone(entry.number)

    /** Why it cannot be undone, usually because something later depends on it. Null if it can. */
    fun problem(): String? {
        if (entry.number in state.undone) return "That has already been undone."
        if (entry.events.any { it is GameStarted || it is PlayerOut || it is PlayerLeft || it is Undone } || affected.isEmpty()) return "That cannot be undone."
        affected.mapNotNull(state::player).find { it.out }?.let { return "${it.name} is out of the game." }
        propertyProblem()?.let { return it }

        val after = events().fold(state, GameState::after)
        after.players.find { it.cash < after.setAside(it.id) }?.let { return "${it.name} has spent the money since then." }
        if (after.pot < 0) return "The centre pot has been collected since then."
        if (after.players.any { it.releaseCards < 0 }) return "The release card has been used since then."
        if (after.players.sumOf { it.releaseCards } > state.board.releaseCards) return "The release card has been taken since then."
        val shortOfHouses = after.housesLeft < 0 && after.housesLeft < state.housesLeft
        val shortOfHotels = after.hotelsLeft < 0 && after.hotelsLeft < state.hotelsLeft
        if (shortOfHouses || shortOfHotels) return "The bank does not have enough buildings left."
        return null
    }

    private fun propertyProblem(): String? {
        fun changed(property: String) = "${state.board.property(property).name} has changed since then."
        for (moved in properties) {
            val holding = state.holdings[moved.property]
            if (holding?.owner != moved.to) return changed(moved.property)
            if (moved.from != null || holding == null) continue
            // It goes back to the bank, which only takes it as it was sold.
            val built = state.board.property(moved.property).group.any { id ->
                state.holdings[id]?.let { it.owner == holding.owner && it.level > 0 } ?: false
            }
            if (holding.mortgaged || built) return changed(moved.property)
        }
        for (change in levels) {
            val holding = state.holdings[change.property]
            if (holding?.level != change.to || holding.mortgaged) return changed(change.property)
        }
        for (change in mortgages) {
            val holding = state.holdings[change.property]
            if (holding?.mortgaged != change.mortgaged || holding.level > 0) return changed(change.property)
        }
        // Money for buildings and loans goes back to whoever got it, so they must still own the property.
        for (moved in money) {
            if (moved.reason !in ABOUT_OWN_PROPERTY) continue
            val owner = (moved.from as? Account.Player ?: moved.to as? Account.Player)?.id
            val property = moved.property ?: continue
            if (state.holdings[property]?.owner != owner) return changed(property)
        }
        return null
    }

    private companion object {
        val ABOUT_OWN_PROPERTY = setOf(Reason.BUILDING, Reason.SALE, Reason.MORTGAGE, Reason.MORTGAGE_PAID_OFF)
    }
}
