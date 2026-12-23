package org.tabletopbanker.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.tabletopbanker.engine.Account
import org.tabletopbanker.engine.Approve
import org.tabletopbanker.engine.Board
import org.tabletopbanker.engine.CollectPayday
import org.tabletopbanker.engine.Pay
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** The target for milestone 5: the host's phone dies, and the game goes on with nothing lost. */
class TakeoverTest {
    private val folder: File = Files.createTempDirectory("takeover").toFile()
    private var ids = 0

    @AfterTest
    fun tidy() {
        folder.deleteRecursively()
    }

    private fun store(name: String) = GameStore(File(folder, name))

    private fun Table.does(phone: String, body: Body) = assertEquals(Result.Done, handle(phone, Message("m${ids++}", body)))

    private fun host(table: Table) = GameHost(table, findAddress = { null }) { null }

    private suspend fun until(condition: () -> Boolean) = withTimeout(20.seconds) { while (!condition()) delay(20) }

    @Test
    fun theGameGoesOnWhenTheHostIsLost() = runBlocking(Dispatchers.Default) {
        val table = Table(Board.bundled(), ANN, store("ann"))
        listOf(ANN to "Ann", BEN to "Ben", CAT to "Cat").forEach { (phone, name) -> table.does(phone, Body.Join(name)) }
        table.does(ANN, Body.Start)
        val first = host(table)
        val address = "127.0.0.1:${first.start(port = 0)}"

        val keeper = CopyKeeper(folder, BEN)
        val following: Job = launch { keeper.follow(address) }
        // Nothing leaves the host until it says so.
        until { table.view(ANN).seats[1].canKeep }
        assertNull(store("copy").read())
        assertFalse(table.view(ANN).seats[2].canKeep)
        assertEquals(Result.Refused("Only the host can do that."), table.handle(BEN, Message("x", Body.KeepCopy("p2", true))))
        table.does(ANN, Body.KeepCopy("p2", true))
        keeper.status.first { it == CopyKeeper.Status.KEEPING }
        assertEquals(listOf("127.0.0.1:8080"), table.view(CAT).keepers)

        repeat(30) { table.does(CAT, Body.Play("p3", Pay(listOf(Account.Player("p1")), it + 1L))) }
        table.does(CAT, Body.Play("p3", CollectPayday))
        val before = table.view(CAT)
        until { store("copy").read()?.log?.size == 32 }
        assertEquals("The host is back, so nobody has to take over.", keeper.takeOver(store("ben"), at = 0))

        first.stop()
        withTimeout(20.seconds) { keeper.status.first { it == CopyKeeper.Status.HOST_LOST } }
        following.cancelAndJoin()
        // The copy is still there after the app restarts, while the host is gone.
        val restarted = CopyKeeper(folder, BEN)
        val again = launch { restarted.follow(address) }
        withTimeout(20.seconds) { restarted.status.first { it == CopyKeeper.Status.HOST_LOST } }
        again.cancelAndJoin()
        assertNull(restarted.takeOver(store("ben"), at = System.currentTimeMillis()))

        val taken = Table(Board.bundled(), BEN, store("ben"))
        val after = taken.view(CAT)
        assertEquals(before.seats.map { it.cash }, after.seats.map { it.cash })
        assertEquals(before.accounts, after.accounts)
        assertEquals(before.requests, after.requests)
        assertEquals("p2", after.banker)
        assertTrue(taken.view(BEN).host)
        assertEquals(listOf("p1"), taken.view(ANN).seats.filter { it.mine }.map { it.id }, "Ann gets her seat back when she joins.")
        taken.does(BEN, Body.Play("p2", Approve(after.requests.single().id)))

        // Ann's phone comes back with the old game. It finds the new one, and stops.
        val second = host(taken)
        val newAddress = "127.0.0.1:${second.start(port = 0)}"
        assertEquals(ANN, store("ann").read()?.hostPhone)
        val returning = Table(Board.bundled(), ANN, store("ann"))
        assertTrue(returning.started)
        val old = host(returning).apply { nearby = listOf(newAddress) }
        assertEquals(newAddress, old.findNewerHost())
        assertEquals(newAddress, returning.view(ANN).movedTo)
        assertNull(returning.tag())
        assertEquals(
            Result.Refused("Another phone runs this game now."),
            returning.handle(ANN, Message("late", Body.Play("p1", CollectPayday))),
        )
        assertNull(store("ann").load())
        // The new host never gives way to the old one.
        assertNull(second.apply { nearby = listOf(newAddress) }.findNewerHost())
        second.stop()
    }

    @Test
    fun oneOfTwoPhonesThatTakeOverTogetherGivesWay() {
        val tags = listOf(GameTag("g", 2, "a"), GameTag("g", 2, "b"))
        assertTrue(tags[1].replaces(tags[0]))
        assertFalse(tags[0].replaces(tags[1]))
        assertTrue(GameTag("g", 3, "a").replaces(tags[1]))
        assertFalse(GameTag("other", 9, "z").replaces(tags[0]))
        assertFalse(GameTag("", 9, "").replaces(GameTag("", 1, "")))
    }

    private companion object {
        const val ANN = "ann-phone-secret-1"
        const val BEN = "ben-phone-secret-2"
        const val CAT = "cat-phone-secret-3"
    }
}
