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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.tabletopbanker.server.CopyKeeper
import java.io.File
import java.util.concurrent.TimeUnit

/** Keeps this phone's copy of someone else's game up to date while its screen is off. */
class CopyService : Service() {
    private var awake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.copy_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_bank)
            .setContentTitle(getString(R.string.copying))
            .setContentText(getString(R.string.copying_detail))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(NOTIFICATION, notification)
        }
        if (awake == null) {
            awake = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tabletopbanker:copy")
                .apply { acquire(TimeUnit.HOURS.toMillis(LONGEST_GAME_HOURS)) }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        awake?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "copy"
        private const val NOTIFICATION = 2
        private const val LONGEST_GAME_HOURS = 8L

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private var following: Job? = null
        private val current = MutableStateFlow(CopyKeeper.Status.NONE)
        val status: StateFlow<CopyKeeper.Status> = current.asStateFlow()

        /** Only the phone test changes this, so it never touches a real copy. */
        @Volatile
        var folder = "backup"

        fun keeper(context: Context, phone: String) = CopyKeeper(File(context.filesDir, folder).apply { mkdirs() }, phone)

        /** Asks the host at [address] for a copy of the game, for as long as this phone is in it. */
        fun follow(context: Context, address: String, phone: String) {
            val before = following
            val keeper = keeper(context, phone)
            following = scope.launch {
                // Two of these must never write to the copy together.
                before?.cancelAndJoin()
                launch { keeper.status.collect { current.value = it } }
                keeper.follow(address)
            }
        }

        /** Call this while the app is on screen, because Android does not allow it later. */
        fun stayAwake(context: Context) {
            context.startForegroundService(Intent(context, CopyService::class.java))
        }

        /** Stops following the host. The copy stays, in case the host is lost. */
        fun leave(context: Context): Job {
            context.stopService(Intent(context, CopyService::class.java))
            val before = following
            return scope.launch {
                before?.cancelAndJoin()
                current.value = CopyKeeper.Status.NONE
            }.also { following = it }
        }
    }
}
