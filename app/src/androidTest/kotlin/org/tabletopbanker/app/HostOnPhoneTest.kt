package org.tabletopbanker.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.os.Build
import android.view.View
import android.view.WindowManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.CheckBox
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
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.tabletopbanker.engine.Account
import org.tabletopbanker.engine.Board
import org.tabletopbanker.engine.Pay
import org.tabletopbanker.server.BoardCode
import org.tabletopbanker.server.BoardShelf
import org.tabletopbanker.server.Body
import org.tabletopbanker.server.CopyKeeper
import org.tabletopbanker.server.GameHost
import org.tabletopbanker.server.GameStore
import org.tabletopbanker.server.Hello
import org.tabletopbanker.server.LocalAddress
import org.tabletopbanker.server.Message
import org.tabletopbanker.server.Result
import org.tabletopbanker.server.Table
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
        CopyService.folder = "test-backup"
        forget()
    }

    @After
    fun stop() {
        HostService.stop(context)
        runBlocking { CopyService.leave(context).join() }
        forget()
        HostService.saveName = "game"
        CopyService.folder = "backup"
    }

    private fun forget() = listOf("test-game", "test-game.old", "test-old-host", "test-old-host.old", "test-backup").forEach { File(context.filesDir, it).deleteRecursively() }

    private fun openApp(): MainActivity {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = instrumentation.startActivitySync(intent) as MainActivity
        // A locked screen would stop the next test.
        instrumentation.runOnMainSync { activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        return activity
    }

    /** The target for milestone 5: the host's phone dies, and the game goes on here with nothing lost. */
    @SuppressLint("SetJavaScriptEnabled")
    @Test
    fun thisPhoneTakesOverWhenTheHostIsLost() = runBlocking {
        val activity = openApp()
        val table = Table(Board.bundled(), OLD_HOST, GameStore(File(context.filesDir, "test-old-host")))
        fun does(phone: String, body: Body) = assertEquals(Result.Done, table.handle(phone, Message("${messages++}", body)))
        val page = { path: String -> context.assets.open("web/$path").use { it.readBytes() } }
        val oldHost = GameHost(table) { path -> runCatching { page(path) }.getOrNull() }
        does(OLD_HOST, Body.Join("Ann"))

        withTimeout(100.seconds) {
            val address = "${LocalAddress.find()}:${oldHost.start(port = 0)}"
            instrumentation.runOnMainSync { activity.join("http://$address/", BEN) }
            val screen = activity.findViewById<WebView>(R.id.game)
            joinAs(screen, "Ben")
            // Someone else plays in a browser, which has to find the new host by itself.
            lateinit var browser: WebView
            instrumentation.runOnMainSync {
                browser = WebView(activity).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = WebViewClient()
                    loadUrl("http://$address/#phone=$CAT")
                }
            }
            joinAs(browser, "Cat")

            until("the host sees that Ben has the app") { table.view(OLD_HOST).seats.any { it.name == "Ben" && it.canKeep } }
            val ben = table.view(OLD_HOST).seats.single { it.name == "Ben" }.id
            does(OLD_HOST, Body.KeepCopy(ben, keep = true))
            does(OLD_HOST, Body.Start)
            CopyService.status.first { it == CopyKeeper.Status.KEEPING }
            does(OLD_HOST, Body.Play("p1", Pay(listOf(Account.Player(ben)), 75)))
            until(screen, "$BALANCE.indexOf('1,675') >= 0")
            delay(1.seconds)

            oldHost.stop()
            CopyService.status.first { it == CopyKeeper.Status.HOST_LOST }
            until("the button is there") { activity.findViewById<View>(R.id.take_over).isShown }
            instrumentation.runOnMainSync { activity.takeOver() }
            val running = HostService.state.first { it is HostService.State.Running } as HostService.State.Running
            until(screen, "location.host == '127.0.0.1:${GameHost.PORT}' && $BALANCE.indexOf('1,675') >= 0")
            assertEquals("http://127.0.0.1:${GameHost.PORT}/#host=$BEN", running.page)
            until(browser, "location.port == '${GameHost.PORT}' && $BALANCE.indexOf('1,600') >= 0")

            // The old phone starts again with its own copy, finds the new host and gives way.
            val back = Table(Board.bundled(), OLD_HOST, GameStore(File(context.filesDir, "test-old-host")))
            assertTrue(back.started)
            assertEquals("${LocalAddress.find()}:${GameHost.PORT}", GameHost(back) { null }.findNewerHost())
            instrumentation.runOnMainSync { browser.destroy() }
        }
    }

    private suspend fun joinAs(page: WebView, name: String) {
        until(page, "document.getElementById('name') != null")
        evaluate(page, "var box = document.getElementById('name'); box.value = '$name'; box.dispatchEvent(new Event('input', {bubbles: true}));")
        until(page, "$PRESS('Join')")
        until(page, "document.body.textContent.indexOf('$name (this phone)') >= 0")
    }

    private suspend fun until(what: String, condition: () -> Boolean) {
        if (withTimeoutOrNull(20.seconds) { while (!condition()) delay(100.milliseconds) } == null) error("Waited too long until $what.")
    }

    @Test
    fun aGuestPaysTheHostAndTheGameIsThereAfterARestart() = runBlocking {
        val activity = openApp()
        instrumentation.runOnMainSync { activity.findViewById<View>(R.id.host).performClick() }

        withTimeout(60.seconds) {
            val page = (HostService.state.first { it is HostService.State.Running } as HostService.State.Running).page
            val board = Board.bundled().copy(schema = null, name = "Scanned board")
            val lobby = activity.findViewById<WebView>(R.id.game)
            until(lobby, "document.body.textContent.indexOf('Scan a board') >= 0")
            instrumentation.runOnMainSync { activity.scanned(BoardCode.of(board)) }
            until(lobby, "document.body.textContent.indexOf('Change Scanned board') >= 0")
            BoardShelf(File(context.filesDir, "boards")).delete(board.name)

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

            val game = activity.findViewById<WebView>(R.id.game)
            val keepOn = activity.findViewById<CheckBox>(R.id.keep_on)
            assertTrue(keepOn.isShown)
            // Twice, so the choice of whoever owns this phone stays.
            repeat(2) {
                instrumentation.runOnMainSync { keepOn.performClick() }
                assertEquals(keepOn.isChecked, game.keepScreenOn)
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
        const val OLD_HOST = "the-old-hosts-secret"
        const val BEN = "this-phones-own-secret"
        const val CAT = "the-browsers-own-secret"
        var messages = 0

        const val BALANCE = "(document.querySelector('.balance output') || {textContent: ''}).textContent"

        /** Presses the button with this label, and says whether it could. Written for old browsers. */
        const val PRESS = "(function (label) {" +
            "var buttons = document.querySelectorAll('button');" +
            "for (var i = 0; i < buttons.length; i++) {" +
            "if (buttons[i].textContent === label && !buttons[i].disabled) { buttons[i].click(); return true; } }" +
            "return false; })"
    }
}
