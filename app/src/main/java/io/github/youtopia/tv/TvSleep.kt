package io.github.youtopia.tv

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import io.github.youtopia.appContainer
import io.github.youtopia.data.safeDescription
import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Turns a TV off after a while, even if the app is closed by then. The phone has to be at home. */
class TvSleep(private val context: Context) {
    /** @property atMs by the clock that also goes on in sleep, see [SystemClock.elapsedRealtime] */
    data class Set(val tvId: String, val minutes: Int, val atMs: Long)

    private val kept = context.getSharedPreferences("tv_sleep", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())

    /** Null unless a TV is to be turned off. */
    val state: StateFlow<Set?> = _state.asStateFlow()

    /** The phone's restart takes the alarm along, and that clock begins anew. */
    private fun read(): Set? {
        val id = kept.getString("tv", null) ?: return null
        val set = Set(id, kept.getInt("minutes", 0), kept.getLong("at", 0))
        return set.takeIf { it.atMs - SystemClock.elapsedRealtime() in -LATE_MS..it.minutes.minutes.inWholeMilliseconds }
    }

    /** @param minutes null not to turn it off */
    fun set(tv: KnownTv, minutes: Int?) {
        val set = minutes?.let { Set(tv.id, it, SystemClock.elapsedRealtime() + it.minutes.inWholeMilliseconds) }
        _state.value = set
        val alarms = context.getSystemService(AlarmManager::class.java)
        if (set == null) {
            kept.edit { clear() }
            return alarms.cancel(alarm())
        }
        kept.edit { putString("tv", set.tvId).putInt("minutes", set.minutes).putLong("at", set.atMs) }
        // Any other one may come an hour late.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, set.atMs, alarm())
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, set.atMs, alarm())
        }
    }

    private fun alarm() = PendingIntent.getBroadcast(context, 0, Intent(context, TvSleepReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)

    internal suspend fun turnOff(tvs: TvRepository) {
        val set = _state.value ?: return
        _state.value = null
        kept.edit { clear() }
        // Wi-Fi may need a moment to wake up as well.
        repeat(TRIES) {
            try {
                return tvs.turnOff(set.tvId)
            } catch (e: IOException) {
                Log.w("Tv", "Not turned off: ${e.safeDescription}")
                delay(AGAIN_MS.milliseconds)
            }
        }
    }

    private companion object {
        const val TRIES = 4
        const val AGAIN_MS = 500L
        const val LATE_MS = 60_000L
    }
}

class TvSleepReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.appContainer
        val result = goAsync()
        CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                withTimeoutOrNull(LONGEST_MS.milliseconds) { app.tvSleep.turnOff(app.tvs) }
            } finally {
                result.finish()
            }
        }
    }

    private companion object {
        /** A receiver isn't given more than ten seconds. */
        const val LONGEST_MS = 9_000L
    }
}
