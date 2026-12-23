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
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Serves the web client and the live connection. [readFile] returns a file from the web client,
 * or null when there is none, so this class works the same on a phone and on a computer.
 */
class GameHost(
    private val trial: Trial = Trial(),
    private val heartbeat: Duration = 4.seconds,
    private val readFile: (String) -> ByteArray?,
) {
    private var stopServer: (() -> Unit)? = null

    /** Starts the host and returns the port in use. Port 0 picks a free one. */
    suspend fun start(port: Int = PORT): Int {
        check(stopServer == null) { "The host is already running." }
        val server = embeddedServer(CIO, port = port, host = "0.0.0.0") { routes() }
        server.startSuspend(wait = false)
        stopServer = { server.stop(gracePeriodMillis = 100, timeoutMillis = 1000) }
        return server.engine.resolvedConnectors().first().port
    }

    fun stop() {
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
                trial.joined()
                try {
                    launch {
                        trial.state.collectLatest { snapshot ->
                            val text = Json.encodeToString(snapshot)
                            // Repeating the state lets a phone notice a dead connection.
                            while (true) {
                                send(Frame.Text(text))
                                delay(heartbeat)
                            }
                        }
                    }
                    for (frame in incoming) {
                        if (frame !is Frame.Text) continue
                        val command = try {
                            Json.decodeFromString<Command>(frame.readText())
                        } catch (_: SerializationException) {
                            continue
                        }
                        trial.apply(command)
                    }
                } finally {
                    trial.left()
                }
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

    companion object {
        const val PORT = 8080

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
