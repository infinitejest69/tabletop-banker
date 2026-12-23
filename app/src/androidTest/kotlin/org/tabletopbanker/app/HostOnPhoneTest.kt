package org.tabletopbanker.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.view.View
import android.webkit.WebView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.tabletopbanker.server.Snapshot
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Proves the host, the service and the web client work together on real Android. */
@RunWith(AndroidJUnit4::class)
class HostOnPhoneTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @After
    fun stop() = HostService.stop(context)

    @Test
    fun aGuestAndTheHostScreenShareOneCounter() = runBlocking {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = instrumentation.startActivitySync(intent)
        instrumentation.runOnMainSync { activity.findViewById<View>(R.id.host).performClick() }

        withTimeout(60.seconds) {
            val port = (HostService.state.first { it is HostService.State.Running } as HostService.State.Running).port
            HttpClient(CIO) { install(WebSockets) }.use { client ->
                client.webSocket("ws://127.0.0.1:$port/live") {
                    // Two phones means the host's own screen has connected too.
                    while (true) {
                        val text = (incoming.receive() as? Frame.Text)?.readText() ?: continue
                        if (Json.decodeFromString<Snapshot>(text).phones == 2) break
                    }
                    send(Frame.Text("""{"id":"guest","add":1}"""))
                    while (shownCount(activity.findViewById(R.id.game)) != "\"1\"") delay(200.milliseconds)
                }
            }
        }
    }

    private suspend fun shownCount(page: WebView): String {
        val answer = CompletableDeferred<String>()
        instrumentation.runOnMainSync {
            page.evaluateJavascript("(document.querySelector('.count') || {}).textContent") { answer.complete(it) }
        }
        return answer.await()
    }
}
