package io.github.youtopia.ui.video

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Log
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.media3.common.Player
import androidx.media3.session.R as Media3R
import io.github.youtopia.R
import kotlin.math.roundToInt

/** Whether Android has small windows for video. */
@get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.O)
val canHavePictureInPicture: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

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
 * Has the app turn into a small window with the video when the user leaves it, while [isEnabled].
 *
 * @param bounds of the player in the window, null while it's moving
 */
@Composable
fun AutoPictureInPicture(
    player: Player,
    isEnabled: Boolean,
    isPlaying: Boolean,
    videoWidth: Int,
    videoHeight: Int,
    bounds: () -> Rect?,
) {
    val activity = LocalActivity.current ?: return
    val isSupported = remember(activity) {
        activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }
    if (!isSupported || !canHavePictureInPicture) return

    PlaybackActionReceiver(player)
    val currentBounds by rememberUpdatedState(bounds)
    val lastParams = remember { mutableStateOf<PictureInPictureParams?>(null) }
    LaunchedEffect(activity, isEnabled, isPlaying, videoWidth, videoHeight) {
        snapshotFlow { currentBounds() }.collect { bounds ->
            val params = PictureInPictureParams.Builder()
                .enterAutomatically(isEnabled)
                .setActions(listOf(playbackAction(activity, isPlaying)))
            if (videoWidth > 0 && videoHeight > 0) {
                params.setAspectRatio(aspectRatio(videoWidth, videoHeight))
                if (isEnabled) bounds?.let { params.setSourceRectHint(pictureIn(it, videoWidth, videoHeight)) }
            }
            lastParams.value = params.build().also(activity::setPictureInPictureParams)
        }
    }
    if (isEnabled && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) OnLeaving {
        try {
            lastParams.value?.let(activity::enterPictureInPictureMode)
        } catch (e: IllegalStateException) {
            // Without the window the sound still goes on.
            Log.w("PictureInPicture", "No window: ${e.message}")
        }
    }
    // Other screens have no video to show.
    DisposableEffect(activity) {
        onDispose { activity.setPictureInPictureParams(PictureInPictureParams.Builder().enterAutomatically(false).build()) }
    }
}

/** From Android 12 on the system does it by itself, before that the app has to ask for it as it's being left. */
@RequiresApi(Build.VERSION_CODES.O)
private fun PictureInPictureParams.Builder.enterAutomatically(isEnabled: Boolean) = apply {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAutoEnterEnabled(isEnabled)
}

/** Tells that the user is leaving the app for the home screen or another one. */
@Composable
private fun OnLeaving(onLeaving: () -> Unit) {
    val activity = LocalActivity.current as? ComponentActivity ?: return
    val currentOnLeaving by rememberUpdatedState(onLeaving)
    DisposableEffect(activity) {
        val listener = Runnable { currentOnLeaving() }
        activity.addOnUserLeaveHintListener(listener)
        onDispose { activity.removeOnUserLeaveHintListener(listener) }
    }
}

/**
 * The only button in the small window, which has no room for more. It's sent back to the app as a broadcast.
 */
@RequiresApi(Build.VERSION_CODES.O)
private fun playbackAction(context: Context, isPlaying: Boolean): RemoteAction {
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
    return if (isPlaying) {
        action(CONTROL_PAUSE, Media3R.drawable.media3_icon_pause, R.string.pause)
    } else {
        action(CONTROL_PLAY, Media3R.drawable.media3_icon_play, R.string.play)
    }
}

@Composable
private fun PlaybackActionReceiver(player: Player) {
    val context = LocalContext.current
    DisposableEffect(context, player) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.getIntExtra(EXTRA_CONTROL, 0)) {
                    CONTROL_PLAY -> player.play()
                    CONTROL_PAUSE -> player.pause()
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

private const val ACTION_CONTROL = "io.github.youtopia.PICTURE_IN_PICTURE_CONTROL"
private const val EXTRA_CONTROL = "control"
private const val CONTROL_PLAY = 1
private const val CONTROL_PAUSE = 2
