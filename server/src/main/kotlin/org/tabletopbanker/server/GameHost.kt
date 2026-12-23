package org.tabletopbanker.server

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.origin
import io.ktor.server.request.header
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.RoutingContext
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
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
    /** Other games on this wifi, which might be a later version of this one. */
    @Volatile
    var nearby: List<String> = emptyList()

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
        clockwork.launch {
            while (table.movedTo == null) {
                delay(LOOK_AROUND)
                findNewerHost()
            }
        }
        stopServer = { server.stop(gracePeriodMillis = 100, timeoutMillis = 1000) }
        return server.engine.resolvedConnectors().first().port.also { this.port = it }
    }

    /**
     * Looks for a phone that took this game over, and stops running it here if there is one.
     * Do this before [start] too, so a host that comes back never runs the game a second time.
     */
    suspend fun findNewerHost(): String? {
        val mine = table.tag() ?: return table.movedTo
        val newer = (table.keepers() + nearby).distinct().find { GameTag.at(it)?.replaces(mine) == true } ?: return null
        table.stepDown(newer)
        return newer
    }

    fun stop() {
        clockwork.cancel()
        stopServer?.invoke()
        stopServer = null
    }

    private suspend fun RoutingContext.picture(svg: String?) {
        call.response.header(HttpHeaders.CacheControl, "no-store")
        if (svg == null) call.respond(HttpStatusCode.NotFound) else call.respondText(svg, ContentType.Image.SVG)
    }

    private fun Application.routes() {
        install(WebSockets) {
            pingPeriod = 10.seconds
            timeout = 10.seconds
            // Room for a whole board.
            maxFrameSize = 65_536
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
                    var board = table.board
                    tell(Update.ForBoard(board))
                    launch {
                        table.changes.collect {
                            if (table.board !== board) {
                                board = table.board
                                tell(Update.ForBoard(board))
                            }
                            tell(table.view(phone))
                        }
                    }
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
                picture(joinAddress()?.let { qrCode("http://$it") })
            }
            get("/board.svg") { picture(qrCode(BoardCode.of(table.board))) }
            // A page that lost its host asks other phones this, and pages may only read it if we say so.
            get("/game") {
                call.response.header(HttpHeaders.AccessControlAllowOrigin, "*")
                call.response.header(HttpHeaders.CacheControl, "no-store")
                val tag = table.tag()
                if (tag == null) call.respond(HttpStatusCode.NotFound)
                else call.respondText(protocol.encodeToString(tag), ContentType.Application.Json)
            }
            // Answers as soon as there is news, so a copy is never more than a moment behind.
            get("/copy") {
                val phone = call.request.header(PHONE_HEADER).orEmpty()
                if (phone.length !in PHONE_SECRET || !table.mayCopy(phone, call.request.origin.remoteAddress)) {
                    call.respond(HttpStatusCode.Forbidden)
                    return@get
                }
                val asked = call.request.queryParameters
                fun number(name: String) = asked[name]?.toLongOrNull() ?: 0
                val news = {
                    table.news(asked["id"].orEmpty(), number("term").toInt(), number("version"), number("from").toInt())
                }
                val found = news() ?: withTimeoutOrNull(COPY_WAIT) { table.changes.mapNotNull { news() }.first() }
                call.response.header(HttpHeaders.CacheControl, "no-store")
                if (found == null) call.respond(HttpStatusCode.NoContent)
                else call.respondText(protocol.encodeToString(found), ContentType.Application.Json)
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
        const val PHONE_HEADER = "X-Phone"
        internal val COPY_WAIT = 3.seconds
        private val LOOK_AROUND = 5.seconds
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
