package io.github.youtopia.ui.video

import android.os.Build
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS
import android.view.accessibility.AccessibilityManager.FLAG_CONTENT_ICONS
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberProgressStateWithTickCount
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

/** For the window over other apps, there while its buttons are: how much has been played, and what the cross stands out on. */
@Composable
fun UnderPictureInPictureButtons(player: Player, state: PlayerUiState) {
    val areButtonsShown by rememberArePictureInPictureButtonsShown()
    Box(Modifier.fillMaxSize()) {
        // Loading more of the video isn't a touch of its button.
        val isBackingShown = areButtonsShown && !areButtonsAboutToGo(state.isPlaying || state.isBuffering)
        AnimatedVisibility(
            isBackingShown,
            Modifier.align(Alignment.TopEnd),
            enter = fadeIn(),
            // Without the buttons nothing darkens it, and it would flash.
            exit = if (areButtonsShown) fadeOut(tween(BACKING_FADE_MS)) else ExitTransition.None,
        ) { CloseBacking() }
        AnimatedVisibility(
            areButtonsShown && !state.isLive,
            Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(),
            exit = fadeOut(tween(100)),
        ) {
            // The system rounds the corners of the window.
            PlayedLine(player, Modifier.padding(horizontal = 14.dp, vertical = 8.dp).height(4.dp).clip(CircleShape), UnderButtons)
        }
    }
}

/**
 * The cross is the system's: vivo has it black, others white, and the app has no say in it. Darkened by half along with
 * the window, white becomes a grey that both can be seen on.
 */
@Composable
private fun CloseBacking() {
    // In the system's own dp, which the app's are not.
    val density = LocalResources.current.displayMetrics.density
    val scale = density / LocalDensity.current.density
    Box(Modifier.size(CloseButton * scale), Alignment.Center) { Box(Modifier.size(CloseCircle * scale).background(Color.White, CircleShape)) }
}

/**
 * The app learns that the buttons are gone when it's too late to leave together with them. But they go at a set time,
 * see PipMenuView of Android: so long after they came or after the last touch. To be used while they are shown.
 *
 * @param isOn changes with a touch of the play button, the only one that the app knows about
 */
@Composable
private fun areButtonsAboutToGo(isOn: Boolean): Boolean {
    val accessibility = LocalContext.current.getSystemService(AccessibilityManager::class.java)
    var areAboutToGo by remember { mutableStateOf(false) }
    var wasOn by remember { mutableStateOf(isOn) }
    LaunchedEffect(isOn) {
        areAboutToGo = false
        val stay = if (isOn == wasOn) SHOWN_FOR_MS else SHOWN_AFTER_TOUCH_FOR_MS
        wasOn = isOn
        // The user may have asked for more time in the settings of the phone.
        val allowed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            accessibility.getRecommendedTimeoutMillis(stay, FLAG_CONTENT_ICONS or FLAG_CONTENT_CONTROLS)
        } else {
            stay
        }
        delay((allowed - BACKING_FADE_MS).milliseconds)
        areAboutToGo = true
    }
    return areAboutToGo
}

/** Only changes when there's another pixel to fill: each change has the whole window drawn anew. */
@OptIn(UnstableApi::class)
@Composable
fun PlayedLine(player: Player, modifier: Modifier = Modifier, played: Color = Color.Red) {
    var width by remember { mutableIntStateOf(0) }
    val progress = rememberProgressStateWithTickCount(player, totalTickCount = width)
    val duration = progress.durationMs
    if (duration == C.TIME_UNSET || duration <= 0) return
    Box(modifier.fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.3f)).onSizeChanged { width = it.width }) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.currentPositionProgress).background(played))
    }
}

/** From pip_menu.xml of Android: the button lies right in the corner. */
private val CloseButton = 48.dp
private val CloseCircle = 22.dp

/** From PipMenuView.java of Android. */
private const val SHOWN_FOR_MS = 3500
private const val SHOWN_AFTER_TOUCH_FOR_MS = 2000
private const val BACKING_FADE_MS = 100

/** The system darkens the window by half under its buttons, and pure red would be hard to see. */
private val UnderButtons = Color(0xFFFF4D4D)
