package io.github.youtopia.updates

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import io.github.youtopia.R
import io.github.youtopia.appContainer
import io.github.youtopia.openAppIntent
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

/**
 * Keeps an update going while the app is out of sight, where Android would otherwise soon freeze it, and shows how far
 * it's got. The update itself is [UpdateRepository]'s.
 */
class UpdateService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var showing: Job? = null

    /** The service alone doesn't keep the processor awake with the screen off. */
    private val wakeLock by lazy {
        checkNotNull(getSystemService<PowerManager>()).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Youtopia:update")
            .apply { setReferenceCounted(false) }
    }

    override fun onBind(intent: Intent): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val states = appContainer.updates.state
        // Android wants to see it even if there's nothing to do already.
        ServiceCompat.startForeground(this, ID, notification(states.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        wakeLock.acquire(LONGEST.inWholeMilliseconds)
        showing?.cancel()
        showing = scope.launch {
            states.takeWhile { it is UpdateState.Downloading || it is UpdateState.Installing }.conflate().collect {
                ServiceCompat.startForeground(
                    this@UpdateService, ID, notification(it), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
                delay(SHOWN_EVERY)
            }
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /** After six hours in a day. The update may go on, but only while the app is open. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        scope.cancel()
        wakeLock.release()
    }

    private fun notification(state: UpdateState): Notification {
        // The same as the downloads of videos have, silent.
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(getString(R.string.downloads))
                .build(),
        )
        val progress = (state as? UpdateState.Downloading)?.progress
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(getString(R.string.updating_to, state.update?.versionName.orEmpty()))
            .setProgress(PARTS, ((progress ?: 0f) * PARTS).toInt(), progress == null)
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        private const val TAG = "UpdateService"
        private const val ID = 3002
        private const val CHANNEL = "downloads"
        private const val PARTS = 100
        private val SHOWN_EVERY = 500.milliseconds

        /** The whole APK over a poor connection. */
        private val LONGEST = 2.hours

        /** To be called while the app is in front, when an update has just begun. */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, UpdateService::class.java))
            } catch (e: ForegroundServiceStartNotAllowedException) {
                // Then it goes on for as long as Android lets it.
                Log.w(TAG, "Not allowed: ${e.message}")
            }
        }
    }
}
