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
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.tabletopbanker.server.LocalAddress
import kotlin.time.Duration.Companion.seconds

/** Starts and stops hosting, and shows the code other phones scan to join. */
class MainActivity : Activity() {
    private var scope: CoroutineScope? = null
    private val address = MutableStateFlow<String?>(null)
    private var shownPort: Int? = null
    private var shownUrl: String? = null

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
        findViewById<WebView>(R.id.game).apply {
            settings.javaScriptEnabled = true
            webViewClient = WebViewClient()
        }
    }

    override fun onStart() {
        super.onStart()
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(networkChanges)
        scope = MainScope().apply {
            launch { combine(HostService.state, address, ::Pair).collect { (state, address) -> show(state, address) } }
            launch {
                // Turning on this phone's own hotspot does not trigger a network callback.
                while (true) {
                    findAddress()
                    delay(3.seconds)
                }
            }
        }
    }

    override fun onStop() {
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networkChanges)
        scope?.cancel()
        scope = null
        super.onStop()
    }

    private fun host() {
        // Hosting works without it. Android just hides the notification.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
        HostService.start(this)
    }

    private fun findAddress() {
        scope?.launch { address.value = withContext(Dispatchers.IO) { LocalAddress.find() } }
    }

    private fun show(state: HostService.State, address: String?) {
        val port = (state as? HostService.State.Running)?.port
        val url = if (port != null && address != null) "http://$address:$port" else null
        findViewById<TextView>(R.id.message).setText(
            when (state) {
                HostService.State.Off -> R.string.intro
                HostService.State.Starting -> R.string.starting
                HostService.State.Failed -> R.string.failed
                is HostService.State.Running -> if (url == null) R.string.no_wifi else R.string.join
            },
        )
        findViewById<Button>(R.id.host).setText(if (port == null) R.string.host else R.string.stop)

        val code = findViewById<ImageView>(R.id.code)
        val typed = findViewById<TextView>(R.id.address)
        code.visibility = if (url == null) View.GONE else View.VISIBLE
        typed.visibility = code.visibility
        if (url != null && url != shownUrl) {
            code.setImageBitmap(qrCode(url, code.layoutParams.width))
            typed.text = url.removePrefix("http://")
        }
        shownUrl = url

        val game = findViewById<WebView>(R.id.game)
        game.visibility = if (port == null) View.GONE else View.VISIBLE
        if (port != shownPort) game.loadUrl(if (port == null) "about:blank" else "http://127.0.0.1:$port/")
        shownPort = port
    }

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
}
