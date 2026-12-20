package io.github.smarttubemobile.ui.video

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class FullscreenState(val isFullscreen: Boolean, val set: (Boolean) -> Unit)

/**
 * Full screen is either asked for, which turns the phone to fit the video, or comes with turning the phone.
 *
 * @param isPortraitVideo such a video takes the whole screen without turning
 */
@Composable
fun rememberFullscreen(isPortraitVideo: Boolean): FullscreenState {
    val activity = LocalActivity.current
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var isRequested by rememberSaveable { mutableStateOf(false) }
    var orientation by rememberSaveable { mutableIntStateOf(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) }
    val isFullscreen = isRequested || isLandscape

    DisposableEffect(activity, orientation) {
        activity?.requestedOrientation = orientation
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }

    val bars = remember(activity) {
        activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView) }
    }
    LaunchedEffect(bars, isFullscreen) {
        if (isFullscreen) {
            bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            bars?.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(bars) { onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) } }

    return FullscreenState(isFullscreen) { fullscreen ->
        isRequested = fullscreen
        orientation = when {
            // The phone may still be held sideways, so it has to be told.
            !fullscreen && isLandscape -> ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            !fullscreen || isPortraitVideo -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }
}
