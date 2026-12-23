package org.tabletopbanker.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.tabletopbanker.server.LocalAddress
import kotlin.time.Duration.Companion.seconds

/** Hosts a game, or joins one on the same wifi. The game itself is the web client in a WebView. */
class MainActivity : Activity() {
    private sealed interface Guest {
        data object Out : Guest
        data class Searching(val games: List<NearbyGame> = emptyList(), val problem: Int? = null) : Guest
        data class Joined(val url: String) : Guest
    }

    private var scope: CoroutineScope? = null
    private var search: Job? = null
    private val address = MutableStateFlow<String?>(null)
    private val guest = MutableStateFlow<Guest>(Guest.Out)
    private var shownPage: String? = null
    private var shownCode: String? = null

    private val networkChanges = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) = findAddress()
        override fun onLost(network: Network) = findAddress()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<View>(R.id.share).setOnClickListener { showInstallCode() }
        findViewById<View>(R.id.host).setOnClickListener {
            when (HostService.state.value) {
                is HostService.State.Running -> HostService.stop(this)
                HostService.State.Starting -> Unit
                else -> host()
            }
        }
        findViewById<View>(R.id.join).setOnClickListener {
            if (guest.value == Guest.Out) searchForGames() else leave()
        }
        findViewById<WebView>(R.id.game).apply {
            settings.javaScriptEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    // Once the page has loaded, it reconnects by itself.
                    if (request.isForMainFrame && guest.value is Guest.Joined) searchForGames(R.string.unreachable)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(networkChanges)
        scope = MainScope().apply {
            launch { combine(HostService.state, address, guest, ::Triple).collect { (host, address, guest) -> show(host, address, guest) } }
            launch {
                // Turning on this phone's own hotspot does not trigger a network callback.
                while (true) {
                    findAddress()
                    delay(3.seconds)
                }
            }
        }
        (guest.value as? Guest.Searching)?.let { searchForGames(it.problem) }
    }

    override fun onStop() {
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networkChanges)
        scope?.cancel()
        scope = null
        super.onStop()
    }

    private fun host() {
        leave()
        // Hosting works without it. Android just hides the notification.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
        HostService.start(this)
    }

    private fun searchForGames(problem: Int? = null) {
        search?.cancel()
        guest.value = Guest.Searching(problem = problem)
        search = scope?.launch {
            NearbyGames(this@MainActivity).search().collect { guest.value = Guest.Searching(it, problem) }
        }
    }

    private fun join(url: String) {
        search?.cancel()
        guest.value = Guest.Joined(url)
    }

    private fun leave() {
        search?.cancel()
        guest.value = Guest.Out
    }

    private fun findAddress() {
        scope?.launch { address.value = withContext(Dispatchers.IO) { LocalAddress.find() } }
    }

    private fun show(host: HostService.State, address: String?, guest: Guest) {
        val port = (host as? HostService.State.Running)?.port
        val busy = port != null || host == HostService.State.Starting
        val code = if (port != null && address != null) "http://$address:$port" else null
        val page = if (port != null) "http://127.0.0.1:$port/" else (guest as? Guest.Joined)?.url

        findViewById<TextView>(R.id.message).setText(message(host, code, guest))
        showCode(code)
        showGames(guest)

        findViewById<Button>(R.id.host).apply {
            setText(if (port == null) R.string.host else R.string.stop)
            visibility = visibleIf(guest == Guest.Out)
        }
        findViewById<Button>(R.id.join).apply {
            setText(
                when (guest) {
                    Guest.Out -> R.string.join_game
                    is Guest.Searching -> R.string.cancel
                    is Guest.Joined -> R.string.leave
                },
            )
            visibility = visibleIf(!busy)
        }
        findViewById<View>(R.id.share).visibility = visibleIf(guest == Guest.Out)

        val game = findViewById<WebView>(R.id.game)
        game.visibility = visibleIf(page != null)
        if (page != shownPage) game.loadUrl(page ?: "about:blank")
        shownPage = page
    }

    private fun message(host: HostService.State, code: String?, guest: Guest): Int = when (guest) {
        is Guest.Joined -> R.string.joined
        is Guest.Searching -> when {
            guest.problem != null -> guest.problem
            guest.games.isEmpty() -> R.string.searching
            else -> R.string.pick
        }
        Guest.Out -> when (host) {
            HostService.State.Off -> R.string.intro
            HostService.State.Starting -> R.string.starting
            HostService.State.Failed -> R.string.failed
            is HostService.State.Running -> if (code == null) R.string.no_wifi else R.string.join
        }
    }

    private fun showCode(url: String?) {
        val code = findViewById<ImageView>(R.id.code)
        val typed = findViewById<TextView>(R.id.address)
        code.visibility = visibleIf(url != null)
        typed.visibility = code.visibility
        if (url != null && url != shownCode) {
            code.setImageBitmap(qrCode(url, code.layoutParams.width))
            typed.text = url.removePrefix("http://")
        }
        shownCode = url
    }

    private fun showGames(guest: Guest) {
        val list = findViewById<LinearLayout>(R.id.games)
        list.removeAllViews()
        if (guest !is Guest.Searching) return
        for (game in guest.games) list.addView(choice(getString(R.string.game_on, game.name)) { join(game.url) })
        list.addView(choice(getString(R.string.type_address)) { askForAddress() })
    }

    private fun choice(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        textSize = 17f
        isAllCaps = false
        minHeight = (CHOICE_HEIGHT_DP * resources.displayMetrics.density).toInt()
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        setOnClickListener { action() }
    }

    private fun askForAddress() {
        val typed = EditText(this).apply {
            hint = "192.168.1.20:8080"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.type_address)
            .setMessage(R.string.type_address_help)
            .setView(typed)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.join_game) { _, _ ->
                val url = LocalAddress.gameUrl(typed.text.toString())
                if (url == null) searchForGames(R.string.wrong_address) else join(url)
            }
            .show()
    }

    private fun visibleIf(shown: Boolean) = if (shown) View.VISIBLE else View.GONE

    private fun showInstallCode() {
        val content = layoutInflater.inflate(R.layout.dialog_install, null)
        val code = content.findViewById<ImageView>(R.id.install_code)
        code.setImageBitmap(qrCode(getString(R.string.install_url), code.layoutParams.width))
        AlertDialog.Builder(this)
            .setTitle(R.string.install_title)
            .setView(content)
            .setPositiveButton(R.string.done, null)
            .show()
    }

    private companion object {
        const val CHOICE_HEIGHT_DP = 52
    }
}
