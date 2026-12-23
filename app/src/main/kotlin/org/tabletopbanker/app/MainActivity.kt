package org.tabletopbanker.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.tabletopbanker.server.LocalAddress

/** Hosts a game, or joins one on the same wifi. The game itself is the web client in a WebView. */
class MainActivity : Activity() {
    private sealed interface Guest {
        data object Out : Guest
        data class Searching(val games: List<NearbyGame> = emptyList(), val problem: Int? = null) : Guest
        data class Joined(val url: String) : Guest
    }

    private var scope: CoroutineScope? = null
    private var search: Job? = null
    private val guest = MutableStateFlow<Guest>(Guest.Out)
    private var shownPage: String? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<View>(R.id.share).setOnClickListener { showInstallCode() }
        findViewById<View>(R.id.host).setOnClickListener {
            when (HostService.state.value) {
                is HostService.State.Running -> stopHosting()
                HostService.State.Starting -> Unit
                else -> offerSavedGame()
            }
        }
        findViewById<View>(R.id.join).setOnClickListener {
            if (guest.value == Guest.Out) searchForGames() else leave()
        }
        findViewById<WebView>(R.id.game).apply {
            settings.javaScriptEnabled = true
            // Where the page keeps the secret that gets a player their seat back.
            settings.domStorageEnabled = true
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
        scope = MainScope().apply {
            launch { combine(HostService.state, guest, ::Pair).collect { (host, guest) -> show(host, guest) } }
        }
        (guest.value as? Guest.Searching)?.let { searchForGames(it.problem) }
    }

    override fun onStop() {
        scope?.cancel()
        scope = null
        super.onStop()
    }

    private fun offerSavedGame() {
        scope?.launch {
            val saved = withContext(Dispatchers.IO) { HostService.savedGame(this@MainActivity).load() }
            if (saved == null) return@launch host(carryOn = false)
            AlertDialog.Builder(this@MainActivity)
                .setTitle(R.string.saved_title)
                .setMessage(getString(R.string.saved_help, saved.seats.joinToString(", ") { it.name }))
                .setPositiveButton(R.string.carry_on) { _, _ -> host(carryOn = true) }
                .setNegativeButton(R.string.new_game) { _, _ -> host(carryOn = false) }
                .show()
        }
    }

    private fun host(carryOn: Boolean) {
        leave()
        // Hosting works without it. Android just hides the notification.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
        HostService.start(this, carryOn)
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

    private fun stopHosting() {
        if (!HostService.playing()) return HostService.stop(this)
        AlertDialog.Builder(this)
            .setTitle(R.string.stop_title)
            .setMessage(R.string.stop_help)
            .setNegativeButton(R.string.keep_playing, null)
            .setPositiveButton(R.string.stop) { _, _ -> HostService.stop(this) }
            .show()
    }

    private fun show(host: HostService.State, guest: Guest) {
        val hosted = (host as? HostService.State.Running)?.page
        val busy = hosted != null || host == HostService.State.Starting
        val page = hosted ?: (guest as? Guest.Joined)?.url

        // The game needs the room, so only the button to leave it stays.
        findViewById<View>(R.id.title).visibility = visibleIf(page == null)
        findViewById<TextView>(R.id.message).apply {
            visibility = visibleIf(page == null)
            if (page == null) setText(message(host, guest))
        }
        showGames(guest)

        findViewById<Button>(R.id.host).apply {
            setText(if (hosted == null) R.string.host else R.string.stop)
            visibility = visibleIf(guest == Guest.Out)
            standOut(page == null)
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
            standOut(page == null)
        }
        findViewById<View>(R.id.share).visibility = visibleIf(page == null && guest == Guest.Out)

        val game = findViewById<WebView>(R.id.game)
        game.visibility = visibleIf(page != null)
        if (page != shownPage) game.loadUrl(page ?: "about:blank")
        shownPage = page
    }

    /** During a game, the button that ends it is small and plain, so nobody taps it by accident. */
    private fun Button.standOut(yes: Boolean) {
        backgroundTintList = ColorStateList.valueOf(getColor(if (yes) R.color.blue else android.R.color.white))
        setTextColor(getColor(if (yes) android.R.color.white else R.color.ink))
        val width = if (yes) 0 else ViewGroup.LayoutParams.WRAP_CONTENT
        layoutParams = LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT, if (yes) 1f else 0f)
    }

    private fun message(host: HostService.State, guest: Guest): Int = when (guest) {
        is Guest.Searching -> when {
            guest.problem != null -> guest.problem
            guest.games.isEmpty() -> R.string.searching
            else -> R.string.pick
        }
        else -> when (host) {
            HostService.State.Starting -> R.string.starting
            HostService.State.Failed -> R.string.failed
            else -> R.string.intro
        }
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
