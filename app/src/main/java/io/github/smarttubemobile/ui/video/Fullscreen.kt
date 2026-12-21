package io.github.smarttubemobile.ui.video

import android.content.pm.ActivityInfo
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
import io.github.smarttubemobile.ui.common.windowRoom

class FullscreenState(val isFullscreen: Boolean, val set: (Boolean) -> Unit)

/**
 * Full screen is either asked for, which turns a phone to fit the video, or comes with a window that only has room for
 * the video, as that of a phone held sideways. Large screens don't let apps turn them, and neither does split screen, so
 * leaving full screen can't rely on turning.
 *
 * @param isPortraitVideo such a video takes the whole screen without turning
 * @param isMinimized such a video leaves the screen to others, however the window is
 */
@Composable
fun rememberFullscreen(isPortraitVideo: Boolean, isMinimized: Boolean): FullscreenState {
    val activity = LocalActivity.current
    val isForVideoAlone = windowRoom().isForVideoAlone
    val isPhone = LocalConfiguration.current.smallestScreenWidthDp < LARGE_SCREEN_DP
    /** Null to go by the window. */
    var choice by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var orientation by rememberSaveable { mutableIntStateOf(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) }
    val isFullscreen = !isMinimized && (choice ?: isForVideoAlone)

    // Next time such a window comes with full screen again.
    LaunchedEffect(isForVideoAlone) { if (!isForVideoAlone && choice == false) choice = null }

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
        val canTurn = isPhone && activity?.isInMultiWindowMode != true
        choice = when {
            fullscreen -> true
            // Only such a window would otherwise stay in full screen. A phone leaves it by turning.
            isForVideoAlone && !canTurn -> false
            else -> null
        }
        orientation = when {
            !canTurn -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            // The phone may still be held sideways, so it has to be told.
            !fullscreen && isForVideoAlone -> ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            !fullscreen || isPortraitVideo -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }
}

/** From this smallest width on Android ignores the orientation that apps ask for. */
private const val LARGE_SCREEN_DP = 600
