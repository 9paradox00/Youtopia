package io.github.youtopia.downloads

import android.app.Notification
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler
import io.github.youtopia.AppLanguage
import io.github.youtopia.R
import io.github.youtopia.appContainer
import io.github.youtopia.openAppIntent

/** Keeps the downloads going while the app is out of sight, and shows how far they've got. */
@OptIn(UnstableApi::class)
class VideoDownloadService : DownloadService(
    NOTIFICATION_ID, DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL, CHANNEL, R.string.downloads, 0,
) {
    private val notifications by lazy { DownloadNotificationHelper(this, CHANNEL) }

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.of(newBase))

    override fun getDownloadManager(): DownloadManager = appContainer.downloads.manager

    /** Android 12 and newer don't let it start the service again anyway, see the overridden method. */
    override fun getScheduler(): Scheduler? = null

    override fun getForegroundNotification(downloads: List<Download>, notMetRequirements: Int): Notification {
        val titles = downloads.filter { it.state != Download.STATE_REMOVING }
            .joinToString("\n") { DownloadInfo.from(it.request.data).video.title }
        return notifications.buildProgressNotification(
            this, R.drawable.ic_download, openAppIntent(), titles.ifEmpty { null }, downloads, notMetRequirements,
        )
    }

    private companion object {
        /** Media3 shows the player's with 1001. */
        const val NOTIFICATION_ID = 2001
        const val CHANNEL = "downloads"
    }
}
