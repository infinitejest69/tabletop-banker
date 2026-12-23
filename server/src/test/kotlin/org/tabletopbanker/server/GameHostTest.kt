package org.tabletopbanker.server

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.tabletopbanker.engine.Account
import org.tabletopbanker.engine.Action
import org.tabletopbanker.engine.Bid
import org.tabletopbanker.engine.Board
import org.tabletopbanker.engine.Pay
import org.tabletopbanker.engine.StartAuction
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class GameHostTest {
    @Volatile
    private var now = 0L

    private fun hosted(test: suspend (HttpClient, Int) -> Unit) = runBlocking {
        val files = mapOf("index.html" to "<h1>Hello</h1>")
        val table = Table(Board.bundled(), HOST) { now }
        val host = GameHost(table, heartbeat = 50.milliseconds, findAddress = { "192.168.0.7" }) { files[it]?.toByteArray() }
        val client = HttpClient(CIO) { install(WebSockets) }
        try {
            val port = host.start(port = 0)
            withTimeout(30.seconds) { test(client, port) }
        } finally {
            client.close()
            host.stop()
        }
    }

    private suspend fun DefaultClientWebSocketSession.next(): Update {
        while (true) {
            val text = (incoming.receive() as? Frame.Text)?.readText() ?: continue
            return protocol.decodeFromString<Update>(text)
        }
    }

    private suspend inline fun <reified T : Update> DefaultClientWebSocketSession.await(wanted: (T) -> Boolean = { true }): T {
        while (true) (next() as? T)?.let { if (wanted(it)) return it }
    }

    private suspend fun DefaultClientWebSocketSession.hello(phone: String) =
        send(Frame.Text(protocol.encodeToString(Hello(phone))))

    private suspend fun DefaultClientWebSocketSession.say(id: String, body: Body) =
        send(Frame.Text(protocol.encodeToString(Message(id, body))))

    private suspend fun DefaultClientWebSocketSession.does(id: String, body: Body) {
        say(id, body)
        assertEquals(Result.Done, await<Update.Reply> { it.id == id }.result)
    }

    private suspend fun HttpClient.phone(port: Int, secret: String, use: suspend DefaultClientWebSocketSession.() -> Unit) =
        webSocket("ws://127.0.0.1:$port/live") {
            hello(secret)
            use()
        }

    @Test
    fun servesTheWebClientAndNothingElse() = hosted { client, port ->
        assertEquals("<h1>Hello</h1>", client.get("http://127.0.0.1:$port/").bodyAsText())
        assertEquals(HttpStatusCode.NotFound, client.get("http://127.0.0.1:$port/missing.js").status)
        assertEquals(HttpStatusCode.NotFound, client.get("http://127.0.0.1:$port/%2e%2e/secret").status)
    }

    @Test
    fun theJoinCodeLeadsToThisHost() = hosted { client, port ->
        assertEquals("http://192.168.0.7:$port", scan(client.get("http://127.0.0.1:$port/join.svg").bodyAsText()))
    }

    @Test
    fun theBoardCodeHoldsTheWholeBoard() = hosted { client, port ->
        val scanned = scan(client.get("http://127.0.0.1:$port/board.svg").bodyAsText())
        assertEquals(Board.bundled().withoutIds(), BoardShelf.read(scanned).withoutIds())
    }

    private fun scan(picture: String): String {
        val size = Regex("""viewBox="0 0 (\d+)""").find(picture)!!.groupValues[1].toInt()
        val scale = 4
        val pixels = IntArray(size * size * scale * scale) { 0xFFFFFF }
        for (square in Regex("""M(\d+) (\d+)h1""").findAll(picture)) {
            val (x, y) = square.destructured.toList().map { it.toInt() }
            for (dy in 0 until scale) for (dx in 0 until scale) pixels[(y * scale + dy) * size * scale + x * scale + dx] = 0
        }
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(size * scale, size * scale, pixels)))
        return QRCodeReader().decode(bitmap).text
    }

    @Test
    fun aPhoneGetsTheBoardAndTheTableAndHearsFromTheHost() = hosted { client, port ->
        client.phone(port, HOST) {
            assertEquals("Saltmarsh Bay", (next() as Update.ForBoard).board.name)
            assertTrue(await<Update.View>().host)
            assertEquals("192.168.0.7:$port", await<Update.Beat>().address)
        }
        client.phone(port, GUEST) { assertTrue(!await<Update.View>().host) }
    }

    @Test
    fun badMessagesAreIgnoredAndTheConnectionStaysOpen() = hosted { client, port ->
        client.phone(port, GUEST) {
            send(Frame.Text("not json"))
            send(Frame.Text("""{"id":"x","body":{"type":"unknown"}}"""))
            does("ok", Body.Join("Ben"))
        }
    }

    @Test
    fun aPageFromAnotherSiteOrWithoutAPhoneSecretCannotConnect() = hosted { client, port ->
        client.webSocket("ws://127.0.0.1:$port/live", { header("Origin", "http://example.com") }) {
            assertTrue(incoming.receiveCatching().isClosed)
        }
        client.phone(port, "short") { assertTrue(incoming.receiveCatching().isClosed) }
    }

    /** The target for milestone 4: bids sent at the same moment, and one winner everyone agrees on. */
    @Test
    fun bidsAtTheSameMomentHaveOneWinner() = hosted { client, port ->
        val phones = listOf(HOST, GUEST, LAST)
        phones.forEachIndexed { index, phone -> client.phone(port, phone) { does("join$index", Body.Join("Player $index")) } }
        client.phone(port, HOST) {
            does("go", Body.Start)
            does("auction", Body.Play("p1", StartAuction("pebble-row")))
        }
        val accepted = java.util.concurrent.ConcurrentLinkedQueue<Long>()
        coroutineScope {
            phones.forEachIndexed { index, phone ->
                launch {
                    client.phone(port, phone) {
                        for (amount in 1L..60L) {
                            say("bid$index-$amount", Body.Play("p${index + 1}", Bid("pebble-row", amount)))
                            if (await<Update.Reply>().result == Result.Done) accepted += amount
                        }
                    }
                }
            }
        }
        // Nobody can raise their own bid, so the last amounts are sometimes refused for everyone.
        val highest = accepted.max()
        assertEquals(accepted.size, accepted.toSet().size, "Two players won the same bid.")
        now += 60_000
        val ends = phones.map { phone ->
            var view: Update.View? = null
            client.phone(port, phone) { view = await<Update.View> { it.lastAuction != null } }
            view!!
        }
        val end = ends.map { it.lastAuction }.toSet().single()!!
        assertEquals(highest, end.amount)
        for (view in ends) {
            assertEquals(end.winner, view.holdings["pebble-row"]?.owner)
            assertEquals(view.seats.map { if (it.id == end.winner) 1600L - highest else 1600L }, view.seats.map { it.cash })
        }
    }

    /** The target for milestone 2: four players on three phones, 50 payments, and connections that drop. */
    @Test
    fun everyBalanceMatchesAfterFiftyPaymentsAndLostConnections() = hosted { client, port ->
        client.phone(port, HOST) { does("ann", Body.Join("Ann")) }
        client.phone(port, GUEST) {
            does("ben", Body.Join("Ben"))
            does("cat", Body.Join("Cat"))
        }
        client.phone(port, LAST) { does("dan", Body.Join("Dan")) }
        client.phone(port, HOST) { does("go", Body.Start) }

        val players = listOf("p1", "p2", "p3", "p4")
        val random = Random(2)
        val expected = players.associateWith { 1600L }.toMutableMap()
        val payments = List(50) { number ->
            val from = players[number % players.size]
            val to = (players - from).random(random)
            val amount = random.nextLong(1, 60)
            expected.merge(from, -amount, Long::plus)
            expected.merge(to, amount, Long::plus)
            Triple(from, "pay-$number", Pay(listOf(Account.Player(to)), amount) as Action)
        }
        val phones = mapOf(HOST to listOf("p1"), GUEST to listOf("p2", "p3"), LAST to listOf("p4"))
        coroutineScope {
            for ((phone, mine) in phones) launch {
                val waiting = payments.filter { it.first in mine }.toMutableList()
                var connection = 0
                while (waiting.isNotEmpty()) {
                    connection++
                    client.phone(port, phone) {
                        // Like the real client: send everything unconfirmed again after every reconnection.
                        for ((seat, id, action) in waiting) say(id, Body.Play(seat, action))
                        // Then lose the connection after a few answers, with the rest still on their way.
                        repeat(minOf(4, waiting.size)) {
                            val reply = await<Update.Reply>()
                            assertEquals(Result.Done, reply.result)
                            waiting.removeAll { it.second == reply.id }
                        }
                    }
                    delay(5.milliseconds)
                }
                assertTrue(connection > 1, "The connection never dropped.")
            }
        }
        for (phone in phones.keys) client.phone(port, phone) {
            assertEquals(expected.toMap(), await<Update.View>().seats.associate { it.id to it.cash!! })
        }
    }

    private companion object {
        const val HOST = "host-phone-secret"
        const val GUEST = "guest-phone-secret"
        const val LAST = "last-phone-secret"
    }
}
