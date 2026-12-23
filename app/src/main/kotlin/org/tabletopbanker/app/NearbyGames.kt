package org.tabletopbanker.app

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.tabletopbanker.server.LocalAddress
import java.net.Inet4Address
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.seconds

data class NearbyGame(val name: String, val url: String)

/** Lets phones on the same wifi find a hosted game without scanning a code. */
class NearbyGames(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)

    /** Shows this game to other phones until the result is closed. */
    fun announce(port: Int): AutoCloseable {
        val lock = hearOthers()
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) {
                // Players can still scan the code.
                Log.w(TAG, "The game could not be announced: $error")
            }
        }
        val game = NsdServiceInfo().apply {
            // The model, not the name its owner gave it, which often includes their own name.
            serviceName = Build.MODEL
            serviceType = TYPE
            setPort(port)
        }
        nsd.registerService(game, NsdManager.PROTOCOL_DNS_SD, listener)
        return AutoCloseable {
            ignoringAlreadyStopped { nsd.unregisterService(listener) }
            lock.release()
        }
    }

    /** The games on this wifi. Searching stops when nobody is collecting. */
    fun search(): Flow<List<NearbyGame>> = callbackFlow {
        val lock = hearOthers()
        val games = sortedMapOf<String, NearbyGame>()
        val found = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        launch {
            // Older versions of Android can only look up one address at a time.
            for (info in found) {
                val url = withTimeoutOrNull(5.seconds) { address(info) } ?: continue
                games[info.serviceName] = NearbyGame(info.serviceName, url)
                send(games.values.toList())
            }
        }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                found.trySend(info)
            }

            override fun onServiceLost(info: NsdServiceInfo) {
                launch {
                    games.remove(info.serviceName)
                    send(games.values.toList())
                }
            }

            override fun onStartDiscoveryFailed(type: String, error: Int) {
                Log.w(TAG, "The search could not start: $error")
            }

            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
        }
        send(emptyList())
        nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        awaitClose {
            ignoringAlreadyStopped { nsd.stopServiceDiscovery(listener) }
            lock.release()
        }
    }

    @Suppress("DEPRECATION") // The replacement needs Android 14.
    private suspend fun address(info: NsdServiceInfo): String? = suspendCancellableCoroutine { waiting ->
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            override fun onServiceResolved(resolved: NsdServiceInfo) {
                val addresses =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) resolved.hostAddresses
                    else listOfNotNull(resolved.host)
                val address = addresses.filterIsInstance<Inet4Address>().firstOrNull()?.hostAddress
                if (waiting.isActive) waiting.resume(address?.let { LocalAddress.gameUrl("$it:${resolved.port}") })
            }

            override fun onResolveFailed(info: NsdServiceInfo, error: Int) {
                if (waiting.isActive) waiting.resume(null)
            }
        })
    }

    /** Without this, some phones ignore the messages used to find each other. */
    private fun hearOthers(): WifiManager.MulticastLock =
        wifi.createMulticastLock(TAG).apply { acquire() }

    private fun ignoringAlreadyStopped(stop: () -> Unit) = try {
        stop()
    } catch (_: IllegalArgumentException) {
        // Android throws this when starting failed, so there is nothing to stop.
    }

    private companion object {
        const val TAG = "NearbyGames"
        const val TYPE = "_tabletopbanker._tcp"
    }
}
