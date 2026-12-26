package io.github.youtopia

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch

/**
 * Keeps long work going while the app is out of sight, where Android would otherwise soon freeze it, and shows how far
 * it's got. The work itself is done elsewhere.
 *
 * @param id of the notification
 */
abstract class LongWorkService<S>(private val id: Int) : Service() {
    /** @property progress from 0 to 1, null if it isn't known */
    class Work(val title: String, val progress: Float?)

    protected abstract val states: StateFlow<S>

    /** Null once it's over. */
    protected abstract fun work(state: S): Work?

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var showing: Job? = null

    /** The service alone doesn't keep the processor awake with the screen off. */
    private val wakeLock by lazy {
        checkNotNull(getSystemService<PowerManager>()).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Youtopia:work")
            .apply { setReferenceCounted(false) }
    }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.of(newBase))

    override fun onBind(intent: Intent): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android wants to see it even if there's nothing to do already.
        show(work(states.value))
        wakeLock.acquire(LONGEST.inWholeMilliseconds)
        showing?.cancel()
        showing = scope.launch {
            states.takeWhile { work(it) != null }.conflate().collect {
                show(work(it))
                delay(SHOWN_EVERY)
            }
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /** After six hours in a day. The work may go on, but only while the app is open. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        scope.cancel()
        wakeLock.release()
    }

    private fun show(work: Work?) =
        ServiceCompat.startForeground(this, id, notification(work), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

    private fun notification(work: Work?): Notification {
        // The same as the downloads of videos have, silent.
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(getString(R.string.downloads))
                .build(),
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(work?.title)
            .setProgress(PARTS, ((work?.progress ?: 0f) * PARTS).toInt(), work?.progress == null)
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private companion object {
        const val CHANNEL = "downloads"
        const val PARTS = 100
        val SHOWN_EVERY = 500.milliseconds

        /** The whole APK over a poor connection. */
        val LONGEST = 2.hours
    }
}

/** To be called while the app is in front, when the work has just begun. */
inline fun <reified T : LongWorkService<*>> Context.keepGoing() = keepGoing(Intent(this, T::class.java))

@PublishedApi
internal fun Context.keepGoing(service: Intent) {
    try {
        ContextCompat.startForegroundService(this, service)
    } catch (e: IllegalStateException) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || e !is ForegroundServiceStartNotAllowedException) throw e
        // Then it goes on for as long as Android lets it.
        Log.w("LongWork", "Not allowed: ${e.message}")
    }
}
