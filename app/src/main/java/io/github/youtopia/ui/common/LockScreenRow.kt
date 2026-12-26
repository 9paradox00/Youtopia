package io.github.youtopia.ui.common

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.youtopia.R
import io.github.youtopia.playback.PlaybackService
import io.github.youtopia.ui.glass.smoothShape
import io.github.youtopia.ui.touch.felt

/** What Android tells about the player on the lock screen. Some phones, such as vivo, hide it in a way they don't tell. */
enum class LockScreenPlayer {
    /** The app may not show notifications, and some phones then hide the player everywhere. */
    NotificationsOff,

    /** Its notifications are hidden on the lock screen. */
    Hidden,

    /** Nothing seen against it. */
    Allowed,
}

fun lockScreenPlayer(context: Context): LockScreenPlayer {
    val notifications = context.getSystemService(NotificationManager::class.java)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
        return if (notifications.areNotificationsEnabled()) LockScreenPlayer.Allowed else LockScreenPlayer.NotificationsOff
    }
    // Made the first time something plays.
    val channel = notifications.getNotificationChannel(PlaybackService.CHANNEL)
    return when {
        !notifications.areNotificationsEnabled() || channel?.importance == NotificationManager.IMPORTANCE_NONE ->
            LockScreenPlayer.NotificationsOff
        channel?.lockscreenVisibility == Notification.VISIBILITY_SECRET -> LockScreenPlayer.Hidden
        else -> LockScreenPlayer.Allowed
    }
}

/** Tells whether the player shows on the lock screen and opens the app's notification settings, where it's turned on. */
@Composable
fun LockScreenRow() {
    val context = LocalContext.current
    var state by remember { mutableStateOf(lockScreenPlayer(context)) }
    // The settings are changed outside the app.
    LifecycleResumeEffect(Unit) {
        state = lockScreenPlayer(context)
        onPauseOrDispose {}
    }
    val open = {
        context.startActivity(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            },
        )
    }
    Row(
        Modifier.fillMaxWidth().clip(smoothShape(24.dp)).clickable(role = Role.Button, onClick = open.felt()).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.lock_screen_player), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(
                    when (state) {
                        LockScreenPlayer.NotificationsOff -> R.string.lock_screen_player_notifications_off
                        LockScreenPlayer.Hidden -> R.string.lock_screen_player_hidden
                        LockScreenPlayer.Allowed -> R.string.lock_screen_player_hint
                    },
                ),
                color = if (state == LockScreenPlayer.Allowed) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
    }
}
