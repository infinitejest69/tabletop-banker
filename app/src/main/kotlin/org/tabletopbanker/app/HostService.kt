package org.tabletopbanker.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.tabletopbanker.engine.Board
import org.tabletopbanker.server.BoardShelf
import org.tabletopbanker.server.GameHost
import org.tabletopbanker.server.GameStore
import org.tabletopbanker.server.Table
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds

/** Keeps the game running while the host's screen is off. */
class HostService : Service() {
    sealed interface State {
        data object Off : State
        data object Starting : State
        /** [page] is the host's own screen. It carries the secret that marks this phone as the host. */
        data class Running(val page: String) : State
        data object Failed : State
        /** Another phone took this game over. This one can join it at [address] as [phone], to get its players back. */
        data class Moved(val address: String, val phone: String) : State
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var host: GameHost? = null
    private var starting = false
    private var announcement: AutoCloseable? = null
    private var awake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        showNotification()
        if (!starting) {
            starting = true
            // Without an intent, Android stopped the app for memory and is bringing the game back.
            startHost(carryOn = intent?.getBooleanExtra(CARRY_ON, false) ?: true)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        playing = { false }
        awake?.release()
        announcement?.close()
        val stopping = host
        // Stopping waits for connections to close, which must not block the screen.
        Thread { stopping?.stop() }.start()
        // A failure stays on screen until the next try.
        if (current.value != State.Failed && current.value !is State.Moved) current.value = State.Off
        super.onDestroy()
    }

    private fun startHost(carryOn: Boolean) {
        awake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tabletopbanker:host")
            .apply { acquire(TimeUnit.HOURS.toMillis(LONGEST_GAME_HOURS)) }
        current.value = State.Starting
        scope.launch {
            current.value = try {
                val saved = savedGame(this@HostService)
                val secret = saved.takeIf { carryOn }?.read()?.hostPhone ?: UUID.randomUUID().toString()
                val table = Table(Board.bundled(), secret, saved, carryOn, BoardShelf(File(filesDir, "boards")))
                val host = GameHost(table, readFile = ::readWebClient).also { host = it }
                host.findNewerHost()?.let {
                    stopSelf()
                    return@launch run { current.value = State.Moved(it, secret) }
                }
                val port = startOnFreePort(host)
                withContext(Dispatchers.Main) { announcement = NearbyGames(this@HostService).announce(port) }
                playing = { table.playing }
                scope.launch(Dispatchers.Main) {
                    NearbyGames(this@HostService).search().collect { games ->
                        host.nearby = games.map { it.url.removePrefix("http://").trimEnd('/') }
                    }
                }
                scope.launch {
                    table.changes.first { table.movedTo != null }
                    // Time for the other phones to hear where the game went.
                    delay(3.seconds)
                    current.value = State.Moved(checkNotNull(table.movedTo), secret)
                    stopSelf()
                }
                State.Running("http://127.0.0.1:$port/#host=$secret")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (problem: Exception) {
                Log.e("HostService", "The host did not start", problem)
                stopSelf()
                State.Failed
            }
        }
    }

    /** The usual port keeps the address easy to type. Another app may already have it. */
    private suspend fun startOnFreePort(host: GameHost): Int = try {
        host.start()
    } catch (taken: IOException) {
        Log.w("HostService", "The usual port is taken", taken)
        host.start(port = 0)
    }

    private fun readWebClient(path: String): ByteArray? = try {
        assets.open("web/$path").use { it.readBytes() }
    } catch (_: IOException) {
        null
    }

    private fun showNotification() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel), NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_bank)
            .setContentTitle(getString(R.string.hosting))
            .setContentText(getString(R.string.hosting_detail))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(NOTIFICATION, notification)
        }
    }

    companion object {
        private const val CHANNEL = "host"
        private const val NOTIFICATION = 1
        private const val CARRY_ON = "carry-on"
        private const val LONGEST_GAME_HOURS = 8L

        private val current = MutableStateFlow<State>(State.Off)
        val state: StateFlow<State> = current.asStateFlow()

        /** Whether stopping now would interrupt a game. */
        @Volatile
        var playing: () -> Boolean = { false }
            private set

        /** Only the phone test changes this, so it never touches a real game. */
        @Volatile
        var saveName = "game"

        fun savedGame(context: Context) = GameStore(File(context.filesDir, saveName))

        /** Begins with the saved game if [carryOn] is set, and otherwise in the lobby. */
        fun start(context: Context, carryOn: Boolean) {
            context.startForegroundService(Intent(context, HostService::class.java).putExtra(CARRY_ON, carryOn))
        }

        /** The screen has joined the game that moved. */
        fun followed() {
            if (current.value is State.Moved) current.value = State.Off
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, HostService::class.java))
        }
    }
}
