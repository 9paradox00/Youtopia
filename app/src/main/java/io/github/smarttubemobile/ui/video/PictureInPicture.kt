package io.github.smarttubemobile.ui.video

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.media3.common.Player
import androidx.media3.session.R as Media3R
import io.github.smarttubemobile.R
import kotlin.math.roundToInt

/** Whether the app is shown in the small window. */
@Composable
fun rememberIsInPictureInPicture(): Boolean {
    val activity = LocalActivity.current as? ComponentActivity ?: return false
    var isInPictureInPicture by remember(activity) { mutableStateOf(activity.isInPictureInPictureMode) }
    DisposableEffect(activity) {
        val listener = Consumer<PictureInPictureModeChangedInfo> { isInPictureInPicture = it.isInPictureInPictureMode }
        activity.addOnPictureInPictureModeChangedListener(listener)
        onDispose { activity.removeOnPictureInPictureModeChangedListener(listener) }
    }
    return isInPictureInPicture
}

/**
 * Lets the system turn the app into a small window with the video when the user leaves it, while [isEnabled].
 *
 * @param bounds of the player in the window
 */
@Composable
fun AutoPictureInPicture(
    player: Player,
    isEnabled: Boolean,
    isPlaying: Boolean,
    videoWidth: Int,
    videoHeight: Int,
    bounds: Rect?,
) {
    val activity = LocalActivity.current ?: return
    val isSupported = remember(activity) {
        activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }
    if (!isSupported) return

    PlaybackActionReceiver(player)
    LaunchedEffect(activity, isEnabled, isPlaying, videoWidth, videoHeight, bounds) {
        val params = PictureInPictureParams.Builder()
            .setAutoEnterEnabled(isEnabled)
            .setActions(playbackActions(activity, isPlaying))
        if (videoWidth > 0 && videoHeight > 0) {
            params.setAspectRatio(aspectRatio(videoWidth, videoHeight))
            if (isEnabled) bounds?.let { params.setSourceRectHint(pictureIn(it, videoWidth, videoHeight)) }
        }
        activity.setPictureInPictureParams(params.build())
    }
    // Other screens have no video to show.
    DisposableEffect(activity) {
        onDispose { activity.setPictureInPictureParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build()) }
    }
}

/**
 * Not every system shows the buttons of the media session in the small window, so it gets its own. They're sent back
 * to the app as broadcasts.
 */
private fun playbackActions(context: Context, isPlaying: Boolean): List<RemoteAction> {
    fun action(control: Int, icon: Int, title: Int) = RemoteAction(
        Icon.createWithResource(context, icon),
        context.getString(title),
        context.getString(title),
        PendingIntent.getBroadcast(
            context,
            control,
            Intent(ACTION_CONTROL).setPackage(context.packageName).putExtra(EXTRA_CONTROL, control),
            PendingIntent.FLAG_IMMUTABLE,
        ),
    )
    return listOf(
        action(CONTROL_BACK, Media3R.drawable.media3_icon_skip_back_10, R.string.seek_back),
        if (isPlaying) {
            action(CONTROL_PAUSE, Media3R.drawable.media3_icon_pause, R.string.pause)
        } else {
            action(CONTROL_PLAY, Media3R.drawable.media3_icon_play, R.string.play)
        },
        action(CONTROL_FORWARD, Media3R.drawable.media3_icon_skip_forward_10, R.string.seek_forward),
    )
}

@Composable
private fun PlaybackActionReceiver(player: Player) {
    val context = LocalContext.current
    DisposableEffect(context, player) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.getIntExtra(EXTRA_CONTROL, 0)) {
                    CONTROL_BACK -> player.seekBack()
                    CONTROL_PLAY -> player.play()
                    CONTROL_PAUSE -> player.pause()
                    CONTROL_FORWARD -> player.seekForward()
                }
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION_CONTROL), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
}

/** The system refuses, with an exception, a window wider or taller than 2.39:1. */
private fun aspectRatio(width: Int, height: Int): Rational {
    val ratio = width.toFloat() / height
    return when {
        ratio > MAX_RATIO -> Rational(239, 100)
        ratio < 1 / MAX_RATIO -> Rational(100, 239)
        else -> Rational(width, height)
    }
}

/** Where the picture is in the player, which may have black bars around it: the window grows out of it. */
private fun pictureIn(bounds: Rect, videoWidth: Int, videoHeight: Int): android.graphics.Rect {
    val scale = minOf(bounds.width / videoWidth, bounds.height / videoHeight)
    val width = videoWidth * scale
    val height = videoHeight * scale
    val left = bounds.left + (bounds.width - width) / 2
    val top = bounds.top + (bounds.height - height) / 2
    return android.graphics.Rect(
        left.roundToInt(),
        top.roundToInt(),
        (left + width).roundToInt(),
        (top + height).roundToInt(),
    )
}

private const val MAX_RATIO = 2.39f

private const val ACTION_CONTROL = "io.github.smarttubemobile.PICTURE_IN_PICTURE_CONTROL"
private const val EXTRA_CONTROL = "control"
private const val CONTROL_BACK = 1
private const val CONTROL_PLAY = 2
private const val CONTROL_PAUSE = 3
private const val CONTROL_FORWARD = 4
