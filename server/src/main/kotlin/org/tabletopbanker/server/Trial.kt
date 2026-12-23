package org.tabletopbanker.server

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable

/** Sent by a phone. [id] stays the same when the phone sends the command again. */
@Serializable
data class Command(val id: String, val add: Int)

/** Sent to every phone. [applied] tells a phone which of its commands arrived. */
@Serializable
data class Snapshot(val count: Int, val phones: Int, val applied: List<String>)

/**
 * The shared counter for milestone 0. It proves the parts the game relies on: one host decides,
 * every phone sees the same state, and a command sent twice counts once.
 */
class Trial {
    private val current = MutableStateFlow(Snapshot(count = 0, phones = 0, applied = emptyList()))
    val state: StateFlow<Snapshot> = current.asStateFlow()

    fun apply(command: Command) {
        if (command.add !in -1..1 || command.id.length !in 1..MAX_ID) return
        current.update {
            if (command.id in it.applied) it
            else it.copy(count = it.count + command.add, applied = (it.applied + command.id).takeLast(REMEMBERED))
        }
    }

    fun joined() = current.update { it.copy(phones = it.phones + 1) }

    fun left() = current.update { it.copy(phones = it.phones - 1) }

    private companion object {
        const val REMEMBERED = 200
        const val MAX_ID = 64
    }
}
