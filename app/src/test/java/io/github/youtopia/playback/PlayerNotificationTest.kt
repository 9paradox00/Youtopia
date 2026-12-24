package io.github.youtopia.playback

import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import com.google.common.collect.ImmutableList
import io.github.youtopia.R
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerNotificationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private class FakePlayer(private val commands: Player.Commands) : SimpleBasePlayer(Looper.getMainLooper()) {
        override fun getState() = State.Builder().setAvailableCommands(commands).build()
    }

    private object Actions : MediaNotification.ActionFactory {
        private fun intent() = PendingIntent.getBroadcast(
            ApplicationProvider.getApplicationContext(), 0, Intent("test"), PendingIntent.FLAG_IMMUTABLE,
        )

        override fun createMediaAction(mediaSession: MediaSession, icon: IconCompat, title: CharSequence, command: Int) =
            NotificationCompat.Action(icon, title, intent())

        override fun createCustomAction(
            mediaSession: MediaSession, icon: IconCompat, title: CharSequence, customAction: String, extras: Bundle,
        ) = error("There are no custom buttons")

        override fun createCustomActionFromCustomCommandButton(mediaSession: MediaSession, customCommandButton: CommandButton) =
            NotificationCompat.Action(IconCompat.createWithResource(ApplicationProvider.getApplicationContext(), customCommandButton.iconResId), customCommandButton.displayName, intent())

        override fun createMediaActionPendingIntent(mediaSession: MediaSession, command: Int) = intent()
    }

    private fun notification(vararg commands: Int, isLiked: Boolean? = null): Notification {
        val session = MediaSession.Builder(context, FakePlayer(Player.Commands.Builder().addAll(*commands).build())).build()
        try {
            return PlayerNotificationProvider(context, PlaybackService.CHANNEL, R.string.playback)
                .createNotification(session, ImmutableList.copyOf(listOfNotNull(isLiked?.let { likeButton(context, it) })), Actions) {}.notification
        } finally {
            session.release()
        }
    }

    private fun Notification.icons() = actions.map { it.getIcon().resId }

    @Test
    fun playIsInTheMiddleWithoutAPreviousVideo() {
        val notification = notification(Player.COMMAND_PLAY_PAUSE, Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        assertEquals(5, notification.actions.size)
        assertEquals(R.drawable.ic_notification_blank, notification.icons().first())
        assertEquals(R.drawable.ic_notification_previous_off, notification.icons()[1])
        assertEquals(R.drawable.ic_notification_blank, notification.icons().last())
        assertNull(notification.actions[1].actionIntent)
        assertNotNull(notification.actions[2].actionIntent)
        assertNotNull(notification.actions[3].actionIntent)
        assertArrayEquals(intArrayOf(1, 2, 3), notification.extras.getIntArray(Notification.EXTRA_COMPACT_ACTIONS))
    }

    @Test
    fun allThreeWorkAmongOtherVideos() {
        val notification = notification(
            Player.COMMAND_PLAY_PAUSE,
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
        )
        assertEquals(listOf(false, true, true, true, false), notification.actions.map { it.actionIntent != null })
    }

    @Test
    fun playIsInTheMiddleAlone() {
        val notification = notification(Player.COMMAND_PLAY_PAUSE)
        assertEquals(listOf(false, false, true, false, false), notification.actions.map { it.actionIntent != null })
        assertEquals(R.drawable.ic_notification_next_off, notification.icons()[3])
    }

    @Test
    fun likeIsTheLastAndMovesNothing() {
        fun shown(isLiked: Boolean) = notification(Player.COMMAND_PLAY_PAUSE, Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, isLiked = isLiked)
        assertEquals(listOf(false, false, true, true, true), shown(false).actions.map { it.actionIntent != null })
        assertEquals(context.getString(R.string.like), shown(false).actions.last().title)
        assertEquals(context.getString(R.string.remove_like), shown(true).actions.last().title)
        assertArrayEquals(intArrayOf(1, 2, 3), shown(true).extras.getIntArray(Notification.EXTRA_COMPACT_ACTIONS))
    }
}
