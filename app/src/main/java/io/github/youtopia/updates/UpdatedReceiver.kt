package io.github.youtopia.updates

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.annotation.RequiresPermission
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.media3.session.R as Media3R
import io.github.youtopia.BuildConfig
import io.github.youtopia.R
import io.github.youtopia.openAppIntent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Android closes an app that updates itself, and only opens it again if it was in front: otherwise this offers to. */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        // Otherwise it was put there by hand, or by a computer.
        val source = context.packageManager.getInstallSourceInfo(context.packageName)
        if (source.installingPackageName != context.packageName) return
        val permission = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
        if (permission != PackageManager.PERMISSION_GRANTED) return

        val result = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            delay(OPENING_MS)
            val isOpen = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            if (!isOpen) context.offerToOpen()
            result.finish()
        }
    }

    @RequiresPermission(Manifest.permission.POST_NOTIFICATIONS)
    private fun Context.offerToOpen() {
        val notifications = NotificationManagerCompat.from(this)
        notifications.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(getString(R.string.updates))
                .setSound(null, null)
                .build(),
        )
        notifications.notify(
            ID,
            NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(Media3R.drawable.media3_notification_small_icon)
                .setContentTitle(getString(R.string.updated_to, BuildConfig.VERSION_NAME))
                .setContentText(getString(R.string.tap_to_open))
                .setContentIntent(openAppIntent())
                .setAutoCancel(true)
                .build(),
        )
    }

    companion object {
        private const val CHANNEL = "updates"
        private const val ID = 3001

        /** What Android takes to open the app. */
        private const val OPENING_MS = 4_000L

        /** For when the app is open again. */
        fun dismiss(context: Context) = NotificationManagerCompat.from(context).cancel(ID)
    }
}
