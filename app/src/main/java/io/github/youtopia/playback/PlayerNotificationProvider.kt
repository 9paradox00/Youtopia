package io.github.youtopia.playback

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import io.github.youtopia.R

/**
 * The player's notification, with play and pause always in the middle.
 *
 * Android itself builds its player from the session and doesn't look at these buttons. Some phones, vivo's among them,
 * show them as the notification has them: in five places from the left, so that two buttons would crowd at one side.
 * All five are taken here: the first is blank, as is the last without a like, and a video that isn't there leaves its
 * button faded.
 */
@OptIn(UnstableApi::class)
class PlayerNotificationProvider(private val context: Context, channel: String, channelName: Int) :
    DefaultMediaNotificationProvider(context, { DEFAULT_NOTIFICATION_ID }, channel, channelName) {

    override fun addNotificationActions(
        mediaSession: MediaSession,
        mediaButtons: ImmutableList<CommandButton>,
        builder: NotificationCompat.Builder,
        actionFactory: MediaNotification.ActionFactory,
    ): IntArray {
        // Without an intent it can't be pressed.
        fun addIdle(@DrawableRes icon: Int) =
            builder.addAction(NotificationCompat.Action(IconCompat.createWithResource(context, icon), null, null))

        fun add(command: Int, @DrawableRes otherwise: Int) {
            val button = mediaButtons.find { it.playerCommand == command }
            if (button == null) {
                addIdle(otherwise)
                return
            }
            val icon = IconCompat.createWithResource(context, button.iconResId)
            builder.addAction(actionFactory.createMediaAction(mediaSession, icon, button.displayName, command))
        }

        addIdle(R.drawable.ic_notification_blank)
        add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, otherwise = R.drawable.ic_notification_previous_off)
        add(Player.COMMAND_PLAY_PAUSE, otherwise = R.drawable.ic_notification_blank)
        add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, otherwise = R.drawable.ic_notification_next_off)
        val like = mediaButtons.find { it.sessionCommand == PlaybackCommands.LIKE }
        if (like == null) addIdle(R.drawable.ic_notification_blank)
        else builder.addAction(actionFactory.createCustomActionFromCustomCommandButton(mediaSession, like))
        // The collapsed notification has three places.
        return intArrayOf(1, 2, 3)
    }
}
