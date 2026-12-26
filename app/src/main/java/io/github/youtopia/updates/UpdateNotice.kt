package io.github.youtopia.updates

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.media3.session.R as Media3R
import io.github.youtopia.AppLanguage
import io.github.youtopia.R
import io.github.youtopia.openAppIntent

private const val CHANNEL = "updates"
private const val ID = 3001

/** Asks the user to open the app, if notifications are allowed. */
fun Context.showUpdateNotice(title: String, text: String) {
    val permission = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
    if (permission != PackageManager.PERMISSION_GRANTED) return
    val notifications = NotificationManagerCompat.from(this)
    notifications.createNotificationChannel(
        NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_HIGH)
            .setName(AppLanguage.of(this).getString(R.string.updates))
            .setSound(null, null)
            .build(),
    )
    notifications.notify(
        ID,
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(Media3R.drawable.media3_notification_small_icon)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openAppIntent())
            .setAutoCancel(true)
            .build(),
    )
}

/** For when the app is open again. */
fun Context.dismissUpdateNotice() = NotificationManagerCompat.from(this).cancel(ID)
