package io.github.youtopia.playback

import android.app.Application
import android.app.KeyguardManager
import android.content.Intent
import android.os.Looper
import android.os.PowerManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PauseUnseenTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val app = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this)
    }
    private var pauses = 0
    private val pauseUnseen = PauseUnseen(context, app.lifecycle) { pauses++ }

    private fun open(onLeave: Boolean = false, onScreenOff: Boolean = false) {
        pauseUnseen.onLeave = onLeave
        pauseUnseen.onScreenOff = onScreenOff
        app.lifecycle.currentState = Lifecycle.State.RESUMED
        pauseUnseen.start()
    }

    private fun leave() {
        app.lifecycle.currentState = Lifecycle.State.CREATED
    }

    private fun screen(isOn: Boolean) {
        shadowOf(context.getSystemService(PowerManager::class.java)).turnScreenOn(isOn)
        if (!isOn) shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        tell(if (isOn) Intent.ACTION_SCREEN_ON else Intent.ACTION_SCREEN_OFF)
    }

    private fun unlock() {
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(false)
        tell(Intent.ACTION_USER_PRESENT)
    }

    private fun tell(action: String) {
        context.sendBroadcast(Intent(action))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `on leaving only`() {
        open(onLeave = true)
        screen(isOn = false)
        // The app gets to know of it a little later.
        leave()
        assertEquals("the screen went off", 0, pauses)
        screen(isOn = true)
        unlock()
        app.lifecycle.currentState = Lifecycle.State.RESUMED
        leave()
        assertEquals("left", 1, pauses)
    }

    @Test
    fun `turned on again before the app gets to know`() {
        open(onLeave = true)
        screen(isOn = false)
        screen(isOn = true)
        leave()
        assertEquals(0, pauses)
    }

    @Test
    fun `with the screen off only`() {
        open(onScreenOff = true)
        leave()
        assertEquals("left", 0, pauses)
        screen(isOn = false)
        assertEquals("the screen went off after that", 1, pauses)
    }

    @Test
    fun `what's started on the lock screen goes on`() {
        open(onScreenOff = true)
        screen(isOn = false)
        leave()
        assertEquals(1, pauses)
        screen(isOn = true)
        screen(isOn = false)
        assertEquals("still locked", 1, pauses)
        screen(isOn = true)
        unlock()
        screen(isOn = false)
        assertEquals("used again", 2, pauses)
    }

    @Test
    fun `nothing once stopped`() {
        open(onLeave = true, onScreenOff = true)
        pauseUnseen.stop()
        leave()
        screen(isOn = false)
        assertEquals(0, pauses)
    }
}
