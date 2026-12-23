package org.tabletopbanker.server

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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class GameHostTest {
    private fun hosted(test: suspend (HttpClient, Int) -> Unit) = runBlocking {
        val files = mapOf("index.html" to "<h1>Hello</h1>")
        val host = GameHost(heartbeat = 50.milliseconds) { files[it]?.toByteArray() }
        val client = HttpClient(CIO) { install(WebSockets) }
        try {
            val port = host.start(port = 0)
            withTimeout(20.seconds) { test(client, port) }
        } finally {
            client.close()
            host.stop()
        }
    }

    private suspend fun DefaultClientWebSocketSession.await(wanted: (Snapshot) -> Boolean): Snapshot {
        while (true) {
            val text = (incoming.receive() as? Frame.Text)?.readText() ?: continue
            Json.decodeFromString<Snapshot>(text).let { if (wanted(it)) return it }
        }
    }

    private suspend fun DefaultClientWebSocketSession.send(id: String, add: Int) =
        send(Frame.Text(Json.encodeToString(Command(id, add))))

    @Test
    fun servesTheWebClientAndNothingElse() = hosted { client, port ->
        assertEquals("<h1>Hello</h1>", client.get("http://127.0.0.1:$port/").bodyAsText())
        assertEquals(HttpStatusCode.NotFound, client.get("http://127.0.0.1:$port/missing.js").status)
        assertEquals(HttpStatusCode.NotFound, client.get("http://127.0.0.1:$port/%2e%2e/secret").status)
    }

    @Test
    fun threePhonesSeeTheSameCount() = hosted { client, port ->
        client.webSocket("ws://127.0.0.1:$port/live") {
            val first = this
            client.webSocket("ws://127.0.0.1:$port/live") {
                val second = this
                client.webSocket("ws://127.0.0.1:$port/live") {
                    first.await { it.phones == 3 }
                    first.send("a", 1)
                    second.send("b", 1)
                    listOf(first, second, this).forEach { phone -> phone.await { it.count == 2 } }
                }
            }
        }
    }

    @Test
    fun aCommandSentAgainAfterReconnectingCountsOnce() = hosted { client, port ->
        client.webSocket("ws://127.0.0.1:$port/live") {
            send("same", 1)
            await { it.count == 1 }
        }
        client.webSocket("ws://127.0.0.1:$port/live") {
            send("same", 1)
            send("new", 1)
            assertEquals(2, await { "new" in it.applied }.count)
        }
    }

    @Test
    fun badMessagesAreIgnoredAndTheConnectionStaysOpen() = hosted { client, port ->
        client.webSocket("ws://127.0.0.1:$port/live") {
            send(Frame.Text("not json"))
            send("too-much", 1000)
            send("ok", 1)
            assertEquals(1, await { "ok" in it.applied }.count)
        }
    }

    @Test
    fun aPageFromAnotherSiteCannotConnect() = hosted { client, port ->
        client.webSocket("ws://127.0.0.1:$port/live", { header("Origin", "http://example.com") }) {
            assertTrue(incoming.receiveCatching().isClosed)
        }
    }

    @Test
    fun wifiIsPreferredAndMobileDataAndVpnAreNeverUsed() {
        val vpn = LocalAddress.Candidate("tun0", "10.8.0.2")
        val mobile = LocalAddress.Candidate("rmnet_data0", "10.20.30.40")
        val usb = LocalAddress.Candidate("usb0", "10.0.1.9")
        val wifi = LocalAddress.Candidate("wlan0", "10.0.0.5")
        assertNull(LocalAddress.best(listOf(vpn, mobile)))
        assertEquals("10.0.0.5", LocalAddress.best(listOf(vpn, mobile, usb, wifi)))
    }

    @Test
    fun aTypedAddressMustBeOnAHomeNetwork() {
        assertEquals("http://192.168.0.7:8080/", LocalAddress.gameUrl(" 192.168.0.7 "))
        assertEquals("http://10.0.0.7:41000/", LocalAddress.gameUrl("http://10.0.0.7:41000/"))
        for (wrong in listOf("", "example.com", "8.8.8.8", "172.32.0.1", "10.0.0.999", "10.0.0.7:99999", "10.0.0.7@example.com")) {
            assertNull(LocalAddress.gameUrl(wrong), wrong)
        }
    }
}
