package org.tabletopbanker.server

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.header
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Serves the web client and the live connection. [readFile] returns a file from the web client,
 * or null when there is none, so this class works the same on a phone and on a computer.
 */
class GameHost(
    private val table: Table,
    private val heartbeat: Duration = 4.seconds,
    private val findAddress: () -> String? = LocalAddress::find,
    private val readFile: (String) -> ByteArray?,
) {
    private var stopServer: (() -> Unit)? = null
    private val clockwork = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var port = 0

    /** Starts the host and returns the port in use. Port 0 picks a free one. */
    suspend fun start(port: Int = PORT): Int {
        check(stopServer == null) { "The host is already running." }
        val server = embeddedServer(CIO, port = port, host = "0.0.0.0") { routes() }
        server.startSuspend(wait = false)
        clockwork.launch {
            while (true) {
                table.tick()
                delay(TICK)
            }
        }
        stopServer = { server.stop(gracePeriodMillis = 100, timeoutMillis = 1000) }
        return server.engine.resolvedConnectors().first().port.also { this.port = it }
    }

    fun stop() {
        clockwork.cancel()
        stopServer?.invoke()
        stopServer = null
    }

    private fun Application.routes() {
        install(WebSockets) {
            pingPeriod = 10.seconds
            timeout = 10.seconds
            maxFrameSize = 4096
        }
        routing {
            webSocket("/live") {
                // Stops a web page from another site using a player's phone to reach the game.
                val origin = call.request.header(HttpHeaders.Origin)
                if (origin != null && origin != "http://" + call.request.header(HttpHeaders.Host)) {
                    close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Wrong origin"))
                    return@webSocket
                }
                val phone = withTimeoutOrNull(HELLO_WAIT) { read<Hello>()?.phone }
                if (phone == null || phone.length !in PHONE_SECRET) {
                    close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "No hello"))
                    return@webSocket
                }
                table.connected(phone)
                try {
                    tell(Update.ForBoard(table.board))
                    launch { table.changes.collect { tell(table.view(phone)) } }
                    launch {
                        while (true) {
                            tell(Update.Beat(joinAddress()))
                            delay(heartbeat)
                        }
                    }
                    while (true) {
                        val message = read<Message>() ?: break
                        tell(Update.Reply(message.id, table.handle(phone, message)))
                    }
                } finally {
                    table.disconnected(phone)
                }
            }
            get("/join.svg") {
                val address = joinAddress()
                call.response.header(HttpHeaders.CacheControl, "no-store")
                if (address == null) call.respond(HttpStatusCode.NotFound)
                else call.respondText(joinCode("http://$address"), ContentType.Image.SVG)
            }
            get("/{path...}") {
                val path = call.request.path().trimStart('/').ifEmpty { "index.html" }
                val bytes = if (".." in path || '%' in path) null else readFile(path)
                if (bytes == null) {
                    call.respond(HttpStatusCode.NotFound)
                } else {
                    // The page must match the host's version, so phones always ask again.
                    call.response.header(HttpHeaders.CacheControl, "no-cache")
                    call.respondBytes(bytes, contentType(path))
                }
            }
        }
    }

    private suspend fun WebSocketSession.tell(update: Update) = send(Frame.Text(protocol.encodeToString(update)))

    /** The next message that makes sense, or null once the phone has gone. */
    private suspend inline fun <reified T> WebSocketSession.read(): T? {
        for (frame in incoming) {
            if (frame !is Frame.Text) continue
            try {
                return protocol.decodeFromString<T>(frame.readText())
            } catch (_: SerializationException) {
                continue
            }
        }
        return null
    }

    /** Where other phones can join, without the http part. */
    private suspend fun joinAddress(): String? = withContext(Dispatchers.IO) { findAddress() }?.let { "$it:$port" }

    companion object {
        const val PORT = 8080
        private val TICK = 200.milliseconds
        private val HELLO_WAIT = 10.seconds
        private val PHONE_SECRET = 16..64

        private fun contentType(path: String) = when (path.substringAfterLast('.')) {
            "html" -> ContentType.Text.Html
            "js" -> ContentType.Text.JavaScript
            "css" -> ContentType.Text.CSS
            "svg" -> ContentType.Image.SVG
            "png" -> ContentType.Image.PNG
            "json" -> ContentType.Application.Json
            else -> ContentType.Application.OctetStream
        }
    }
}
