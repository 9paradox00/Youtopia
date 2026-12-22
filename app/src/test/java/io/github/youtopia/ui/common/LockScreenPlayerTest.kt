package io.github.youtopia.ui.common

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.youtopia.playback.PlaybackService
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LockScreenPlayerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val notifications = context.getSystemService(NotificationManager::class.java)

    private fun channel(importance: Int, change: NotificationChannel.() -> Unit = {}) =
        notifications.createNotificationChannel(NotificationChannel(PlaybackService.CHANNEL, "Playback", importance).apply(change))

    @Test
    fun nothingIsAgainstItBeforeAnythingPlays() {
        shadowOf(notifications).setNotificationsEnabled(true)
        assertEquals(LockScreenPlayer.Allowed, lockScreenPlayer(context))
    }

    @Test
    fun allowedWithTheChannelAsItIsMade() {
        shadowOf(notifications).setNotificationsEnabled(true)
        channel(NotificationManager.IMPORTANCE_DEFAULT)
        assertEquals(LockScreenPlayer.Allowed, lockScreenPlayer(context))
    }

    @Test
    fun offWithoutNotifications() {
        shadowOf(notifications).setNotificationsEnabled(false)
        assertEquals(LockScreenPlayer.NotificationsOff, lockScreenPlayer(context))
    }

    @Test
    fun offWithTheChannelBlocked() {
        shadowOf(notifications).setNotificationsEnabled(true)
        channel(NotificationManager.IMPORTANCE_NONE)
        assertEquals(LockScreenPlayer.NotificationsOff, lockScreenPlayer(context))
    }

    @Test
    fun hiddenOnTheLockScreen() {
        shadowOf(notifications).setNotificationsEnabled(true)
        channel(NotificationManager.IMPORTANCE_DEFAULT) { lockscreenVisibility = Notification.VISIBILITY_SECRET }
        assertEquals(LockScreenPlayer.Hidden, lockScreenPlayer(context))
    }
}
