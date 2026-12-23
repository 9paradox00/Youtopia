package io.github.youtopia.playback

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner

/**
 * Stops playback once the app is left, once the screen goes off, or both, as one wants it.
 *
 * @param app the lifecycle of the whole app. A small window keeps it started: what plays in it isn't left
 */
class PauseUnseen(private val context: Context, private val app: Lifecycle, private val pause: () -> Unit) {
    var onLeave = false
    var onScreenOff = false

    /** What's started again on the lock screen is meant to go on as the screen goes off once more. */
    private var isUnlocked = true

    private val leaving = object : LifecycleEventObserver {
        override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
            if (event == Lifecycle.Event.ON_START) isUnlocked = true
            // The screen going off takes the app out of sight as well, but nobody has left it.
            if (event == Lifecycle.Event.ON_STOP && onLeave && !context.isScreenOffOrLocked()) pause()
        }
    }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_USER_PRESENT -> isUnlocked = true
                Intent.ACTION_SCREEN_OFF -> {
                    if (onScreenOff && isUnlocked) pause()
                    isUnlocked = false
                }
            }
        }
    }

    fun start() {
        app.addObserver(leaving)
        val actions = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_USER_PRESENT) }
        ContextCompat.registerReceiver(context, screen, actions, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun stop() {
        app.removeObserver(leaving)
        context.unregisterReceiver(screen)
    }
}

fun Context.isScreenOffOrLocked(): Boolean =
    !getSystemService(PowerManager::class.java).isInteractive || getSystemService(KeyguardManager::class.java).isKeyguardLocked
