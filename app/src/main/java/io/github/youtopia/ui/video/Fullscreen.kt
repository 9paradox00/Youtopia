package io.github.youtopia.ui.video

import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Surface
import android.view.OrientationEventListener
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.youtopia.ui.common.windowRoom
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull

class FullscreenState(val isFullscreen: Boolean, val set: (Boolean) -> Unit)

/**
 * Full screen is either asked for, which turns a phone to fit the video, or comes with a window that only has room for
 * the video, as that of a phone held sideways. Large screens don't let apps turn them, and neither does split screen, so
 * leaving full screen can't rely on turning.
 *
 * Whether the screen turns along with the phone is up to the user's setting in the system: unless full screen is asked
 * for, nothing is requested, and with auto-rotation off the system offers to turn with a button of its own. Only a video
 * that's sideways already is never left upside down: it goes from one side to the other whatever the setting is.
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

    // Since full screen was asked for: only then turning it upright is meant to leave it.
    var wasSideways by rememberSaveable { mutableStateOf(false) }
    val system = rememberSystemRotation()
    val isAsked = orientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    // The sensor is only on when there's something to do about the phone being turned, and never against the user's lock.
    if (isPhone && !isMinimized && isAsked && system.isAutomatic) {
        OnPhoneTurned { hold ->
            if (activity?.isInMultiWindowMode == true) return@OnPhoneTurned
            when {
                hold != PhoneHold.Upright -> wasSideways = true
                // It was only held upright for the phone to be turned back.
                orientation == ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT -> orientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                wasSideways -> {
                    choice = null
                    orientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    wasSideways = false
                }
            }
        }
    }
    // Turned sideways by the system's own offer rather than by the app, and locked so.
    val lockedSideways = system.rotation.takeIf { !system.isAutomatic && it in listOf(Surface.ROTATION_90, Surface.ROTATION_270) }
    var isUpsideDown by remember { mutableStateOf(false) }
    val mayTurnOver = isPhone && isFullscreen && isForVideoAlone && !isAsked && lockedSideways != null
    if (mayTurnOver) {
        OnPhoneTurned { hold ->
            // Held upright it's left to the system again: it only offers to turn if nothing is asked for.
            isUpsideDown = hold != PhoneHold.Upright && hold.rotation != lockedSideways
        }
    }
    val asked = if (mayTurnOver && isUpsideDown && activity?.isInMultiWindowMode != true) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else orientation
    DisposableEffect(activity, asked) {
        activity?.requestedOrientation = asked
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    // Locked sideways, as after the system's own offer to turn, it would turn back at once. Being turned upright the
    // system moves the lock along.
    if (orientation == ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT && !system.isAutomatic && system.isLockedUpright) {
        SideEffect { orientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }

    return FullscreenState(isFullscreen) { fullscreen ->
        val canTurn = isPhone && activity?.isInMultiWindowMode != true
        wasSideways = fullscreen && isForVideoAlone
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
            // To the side the phone is held on, with auto-rotation off as well.
            else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }
}

/**
 * Keeps a phone's screen upright as long as it's there, however the phone is held and whatever the system's setting is:
 * it's for what is tall itself. Larger screens and split ones don't let apps turn them.
 */
@SuppressLint("SourceLockedOrientationActivity") // Only on phones.
@Composable
fun KeepUpright() {
    val activity = LocalActivity.current
    val isPhone = LocalConfiguration.current.smallestScreenWidthDp < LARGE_SCREEN_DP
    DisposableEffect(activity, isPhone) {
        if (isPhone) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose { if (isPhone) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
}

/** How a phone is held. @property rotation what the screen has to be turned by for it, one of [Surface]'s */
internal enum class PhoneHold(val rotation: Int) {
    Upright(Surface.ROTATION_0),

    /** Turned to the left, that is, counterclockwise. */
    Left(Surface.ROTATION_90),
    Right(Surface.ROTATION_270),
}

/** Null if it's in between, so as not to change back and forth. @param angle clockwise from upright, in degrees */
internal fun phoneHold(angle: Int): PhoneHold? = when (angle) {
    in 0..30, in 330..359 -> PhoneHold.Upright
    in 60..120 -> PhoneHold.Right
    in 240..300 -> PhoneHold.Left
    // Lying flat it has none, and upside down is no way to hold it.
    else -> null
}

/** Tells how the phone is held once it has been for a moment, and each time that changes. */
@Composable
private fun OnPhoneTurned(onTurned: (PhoneHold) -> Unit) {
    val context = LocalContext.current
    val currentOnTurned by rememberUpdatedState(onTurned)
    val hold = remember { MutableStateFlow<PhoneHold?>(null) }
    LifecycleResumeEffect(context) {
        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(angle: Int) {
                phoneHold(angle)?.let { hold.value = it }
            }
        }
        listener.enable()
        onPauseOrDispose { listener.disable() }
    }
    LaunchedEffect(hold) {
        hold.filterNotNull().collectLatest {
            delay(HELD_FOR_MS)
            currentOnTurned(it)
        }
    }
}

/**
 * What the user has the system do about the phone being turned.
 *
 * @property isAutomatic whether the screen turns along. Otherwise the system offers it with a button of its own.
 * @property rotation how the screen stays while it isn't, one of [Surface]'s
 */
private data class SystemRotation(val isAutomatic: Boolean, val rotation: Int) {
    val isLockedUpright: Boolean get() = rotation == Surface.ROTATION_0
}

@Composable
private fun rememberSystemRotation(): SystemRotation {
    val resolver = LocalContext.current.contentResolver
    fun read() = SystemRotation(
        isAutomatic = Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 1) != 0,
        rotation = Settings.System.getInt(resolver, Settings.System.USER_ROTATION, Surface.ROTATION_0),
    )
    var rotation by remember { mutableStateOf(read()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                rotation = read()
            }
        }
        for (name in listOf(Settings.System.ACCELEROMETER_ROTATION, Settings.System.USER_ROTATION)) {
            resolver.registerContentObserver(Settings.System.getUriFor(name), false, observer)
        }
        rotation = read()
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return rotation
}

private const val HELD_FOR_MS = 350L

/** From this smallest width on Android ignores the orientation that apps ask for. */
private const val LARGE_SCREEN_DP = 600
