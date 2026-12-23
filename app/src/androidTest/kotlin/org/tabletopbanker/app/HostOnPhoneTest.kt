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
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.tabletopbanker.engine.Account
import org.tabletopbanker.engine.Pay
import org.tabletopbanker.server.Body
import org.tabletopbanker.server.Hello
import org.tabletopbanker.server.Message
import org.tabletopbanker.server.protocol
import java.io.File
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Proves the host, the service and the web client work together on real Android. */
@RunWith(AndroidJUnit4::class)
class HostOnPhoneTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Before
    fun keepRealGamesSafe() {
        HostService.saveName = "test-game"
        forget()
    }

    @After
    fun stop() {
        HostService.stop(context)
        forget()
        HostService.saveName = "game"
    }

    private fun forget() = File(context.filesDir, "test-game").delete()

    @Test
    fun aGuestPaysTheHostAndTheGameIsThereAfterARestart() = runBlocking {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = instrumentation.startActivitySync(intent)
        instrumentation.runOnMainSync { activity.findViewById<View>(R.id.host).performClick() }

        withTimeout(60.seconds) {
            val page = (HostService.state.first { it is HostService.State.Running } as HostService.State.Running).page
            HttpClient(CIO) { install(WebSockets) }.use { client ->
                client.webSocket(page.replace("http", "ws").replaceAfter("#", "").replace("#", "live")) {
                    say(Hello("the-guest-phones-secret"))
                    say(Message("join", Body.Join("Guest")))
                    // The host's own screen shows the guest, then its player joins and starts the game.
                    val screen = activity.findViewById<WebView>(R.id.game)
                    until(screen, "document.body.textContent.indexOf('Guest') >= 0")
                    val type = "var box = document.getElementById('name'); box.value = 'Host';" +
                        "box.dispatchEvent(new Event('input', {bubbles: true}));"
                    evaluate(screen, type)
                    until(screen, "$PRESS('Join')")
                    until(screen, "$PRESS('Start the game')")
                    until(screen, "$BALANCE != ''")
                    say(Message("pay", Body.Play("p1", Pay(listOf(Account.Player("p2")), 50))))
                    until(screen, "$BALANCE.indexOf('1,650') >= 0")
                }
            }

            HostService.stop(context)
            HostService.state.first { it == HostService.State.Off }
            HostService.start(context, carryOn = true)
            HostService.state.first { it is HostService.State.Running }
            val screen = activity.findViewById<WebView>(R.id.game)
            until(screen, "location.hash.length > 1 && $BALANCE.indexOf('1,650') >= 0")
        }
    }

    private suspend inline fun <reified T> DefaultClientWebSocketSession.say(message: T) =
        send(Frame.Text(protocol.encodeToString(message)))

    private suspend fun until(page: WebView, condition: String) {
        while (evaluate(page, condition) != "true") delay(200.milliseconds)
    }

    private suspend fun evaluate(page: WebView, script: String): String {
        val answer = CompletableDeferred<String>()
        instrumentation.runOnMainSync { page.evaluateJavascript(script) { answer.complete(it) } }
        return answer.await()
    }

    private companion object {
        const val BALANCE = "(document.querySelector('.balance output') || {textContent: ''}).textContent"

        /** Presses the button with this label, and says whether it could. Written for old browsers. */
        const val PRESS = "(function (label) {" +
            "var buttons = document.querySelectorAll('button');" +
            "for (var i = 0; i < buttons.length; i++) {" +
            "if (buttons[i].textContent === label && !buttons[i].disabled) { buttons[i].click(); return true; } }" +
            "return false; })"
    }
}
