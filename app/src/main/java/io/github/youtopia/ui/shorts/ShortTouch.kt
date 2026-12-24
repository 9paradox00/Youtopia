package io.github.youtopia.ui.shorts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.media3.common.Player
import io.github.youtopia.R
import io.github.youtopia.playback.PlaybackCommands
import io.github.youtopia.ui.common.Avatar
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.play
import kotlin.math.abs
import kotlin.random.Random

/** What's going on under the fingers. */
@Stable
class ShortTouch {
    /** The finger is held at a side, which makes it twice as fast. */
    var isFast by mutableStateOf(false)

    /** That was the left side, and it goes back. */
    var isBack by mutableStateOf(false)

    /** Hearts on their way, each where it was tapped. */
    internal val hearts = mutableStateListOf<Heart>()
    internal var lastHeartAt = 0L
}

/** Not a value: each is another one, even at the same place. */
internal class Heart(val at: Offset, val tilt: Float = Random.nextFloat() * 40 - 20)

/**
 * A tap pauses and plays. Two like it, and so does each one right after them. A long press opens the menu, or at the
 * sides makes it go twice as fast until the finger is lifted, on the left side back.
 */
@Composable
fun Modifier.playByTouch(player: Player, isPlaying: Boolean, touch: ShortTouch, onLike: () -> Unit, onMenu: () -> Unit): Modifier {
    val description = stringResource(if (isPlaying) R.string.pause else R.string.play)
    val menu = stringResource(R.string.more_actions)
    val haptic by rememberUpdatedState(LocalHapticFeedback.current)
    val currentOnLike by rememberUpdatedState(onLike)
    val currentOnMenu by rememberUpdatedState(onMenu)
    fun toggle() = when {
        player.playbackState == Player.STATE_ENDED -> player.run {
            seekTo(0)
            play()
        }
        player.playWhenReady -> player.pause()
        else -> player.play()
    }
    fun like(at: Offset, atMs: Long) {
        touch.lastHeartAt = atMs
        touch.hearts += Heart(at)
        haptic.play(Touch.Done)
        currentOnLike()
    }
    return semantics {
        // Without a name a screen reader passes it by.
        contentDescription = description
        role = Role.Button
        onClick {
            toggle()
            true
        }
        onLongClick(menu) {
            currentOnMenu()
            true
        }
    }.pointerInput(player) {
        var speed: Float? = null
        detectTapGestures(
            onPress = {
                try {
                    tryAwaitRelease()
                } finally {
                    if (touch.isFast && touch.isBack) PlaybackCommands.rewind(player, false)
                    speed?.let(player::setPlaybackSpeed)
                    speed = null
                    touch.isFast = false
                }
            },
            onLongPress = {
                if (it.x < size.width * SIDE || it.x > size.width * (1 - SIDE)) {
                    if (player.isPlaying) {
                        touch.isBack = it.x < size.width * SIDE
                        touch.isFast = true
                        if (touch.isBack) PlaybackCommands.rewind(player, true) else {
                            speed = player.playbackParameters.speed
                            player.setPlaybackSpeed(2f)
                        }
                        haptic.play(Touch.Hold)
                    }
                } else {
                    haptic.play(Touch.Hold)
                    currentOnMenu()
                }
            },
            onDoubleTap = { like(it, System.currentTimeMillis()) },
            onTap = {
                val now = System.currentTimeMillis()
                // The third tap in a row isn't there to pause it.
                if (now - touch.lastHeartAt < ONE_MORE_HEART_MS) like(it, now) else {
                    haptic.play(Touch.Key)
                    toggle()
                }
            },
        )
    }
}

/** @param isShown whether it's liked: without an account it can't be */
@Composable
fun BoxScope.Hearts(touch: ShortTouch, isShown: Boolean) = touch.hearts.forEach { heart ->
    key(heart) { FlyingHeart(heart, isShown) { touch.hearts -= heart } }
}

/** Pops up under the finger, then flies up and goes. */
@Composable
private fun BoxScope.FlyingHeart(heart: Heart, isShown: Boolean, onGone: () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(HEART_MS, easing = LinearEasing))
        onGone()
    }
    if (isShown) Box(
        Modifier
            .align(Alignment.TopStart)
            .offset { (heart.at - Offset(HeartSize.toPx() / 2, HeartSize.toPx())).round() }
            .size(HeartSize)
            .graphicsLayer {
                val pop = (progress.value / 0.25f).coerceAtMost(1f)
                val leave = ((progress.value - 0.6f) / 0.4f).coerceAtLeast(0f)
                val size = 0.4f + 0.6f * EaseOutBack.transform(pop) + 0.5f * leave
                scaleX = size
                scaleY = size
                translationY = -leave * HeartSize.toPx()
                rotationZ = heart.tilt
                alpha = 1 - leave
            },
        Alignment.Center,
    ) {
        // A dark edge, for bright pictures. The button tells what has happened.
        Icon(Icons.Default.Favorite, contentDescription = null, Modifier.fillMaxSize(), tint = Color.Black.copy(alpha = 0.25f))
        Icon(Icons.Default.Favorite, contentDescription = null, Modifier.fillMaxSize(0.94f), tint = LikedColor)
    }
}

/** How far the author has been pulled in from the right. */
@Stable
class ChannelPull {
    var offset by mutableFloatStateOf(0f)
}

/** A swipe to the left leads to the author. */
@Composable
fun Modifier.pullChannel(pull: ChannelPull, isEnabled: Boolean, onOpen: () -> Unit): Modifier {
    val haptic by rememberUpdatedState(LocalHapticFeedback.current)
    val enough = with(LocalDensity.current) { PULL_ENOUGH.toPx() }
    val fast = with(LocalDensity.current) { 800.dp.toPx() }
    return draggable(
        rememberDraggableState { by ->
            val before = pull.offset
            pull.offset = (before - by).coerceIn(0f, enough * 1.5f)
            if (before < enough && pull.offset >= enough) haptic.play(Touch.Threshold)
        },
        Orientation.Horizontal,
        enabled = isEnabled,
        onDragStopped = { velocity ->
            val isOpened = pull.offset >= enough || pull.offset > 0 && velocity < -fast
            if (isOpened) onOpen()
            Animatable(pull.offset).animateTo(0f) { pull.offset = value }
        },
    )
}

/** The author's picture, on its way from the right edge as it's pulled. */
@Composable
fun BoxScope.PulledChannel(pull: ChannelPull, photoUrl: String?) {
    if (pull.offset <= 0) return
    Box(
        Modifier.align(Alignment.CenterEnd)
            .offset { Offset(PulledSize.toPx() - pull.offset * PULLED_SHARE, 0f).round() }
            .graphicsLayer {
                val isEnough = pull.offset >= PULL_ENOUGH.toPx()
                scaleX = if (isEnough) 1.15f else 0.95f
                scaleY = scaleX
                alpha = (abs(pull.offset) / PULL_ENOUGH.toPx()).coerceAtMost(1f)
            },
    ) { Avatar(photoUrl, contentDescription = null, size = PulledSize) }
}

/** Of the width, at either side. */
private const val SIDE = 0.2f
private const val ONE_MORE_HEART_MS = 700L
private const val HEART_MS = 900
private val HeartSize = 104.dp
private val PULL_ENOUGH = 96.dp
private val PulledSize = 64.dp
private const val PULLED_SHARE = 0.85f
internal val LikedColor = Color(0xFFFF2D55)
