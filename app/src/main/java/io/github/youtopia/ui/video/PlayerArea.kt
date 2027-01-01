package io.github.youtopia.ui.video

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toRect
import androidx.compose.ui.unit.toSize
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.modifiers.resizeWithContentScale
import androidx.media3.ui.compose.state.rememberPresentationState
import coil3.compose.AsyncImage
import io.github.youtopia.R
import io.github.youtopia.data.AppError
import io.github.youtopia.data.Chapter
import io.github.youtopia.data.QrCode
import io.github.youtopia.data.SkipSegment
import io.github.youtopia.data.Storyboard
import io.github.youtopia.data.Video
import io.github.youtopia.ui.glass.GlassButtonSurface
import io.github.youtopia.ui.glass.GlassCover
import io.github.youtopia.ui.glass.GlassIconButton
import io.github.youtopia.ui.glass.GlassStyles
import io.github.youtopia.ui.glass.LocalGlassCover
import io.github.youtopia.ui.glass.glassContent
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.play
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** What the player shows over the picture for a moment after a gesture. */
@Stable
class PlayerHints {
    class Seek(val forward: Boolean, val seconds: Int)

    var seek by mutableStateOf<Seek?>(null)

    /** A short note at the top, null for none. */
    var note by mutableStateOf<String?>(null)
        private set
    private var isLasting by mutableStateOf(false)
    private var count by mutableIntStateOf(0)

    /** @param seconds how far this one goes, the ones before it are added */
    fun seek(forward: Boolean, seconds: Int) {
        val before = seek?.takeIf { it.forward == forward }?.seconds ?: 0
        seek = Seek(forward, before + seconds)
    }

    /** @param isLasting shown until the next one or [clearNote] */
    fun note(text: String, isLasting: Boolean = false) {
        note = text
        this.isLasting = isLasting
        count++
    }

    fun clearNote() {
        note = null
    }

    @Composable
    fun ClearInTime() {
        LaunchedEffect(seek) {
            if (seek != null) {
                delay(700)
                seek = null
            }
        }
        LaunchedEffect(count) {
            if (note != null && !isLasting) {
                delay(1_200)
                clearNote()
            }
        }
    }
}

/**
 * Only the picture: it goes to the small window and back.
 *
 * @param isMoving whether it's on its way to another place, along with what the app draws around it
 * @param still where to take the frame from
 * @param instead the address of what to show while only the sound is played, null to show the video
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerPicture(
    player: Player?,
    videoRatio: Float,
    zoom: PictureZoom,
    isMoving: Boolean,
    still: StillPicture,
    modifier: Modifier = Modifier,
    instead: String? = null,
) {
    val cover = LocalGlassCover.current
    Box(
        modifier
            .background(Color.Black)
            .onSizeChanged { zoom.fit(it.toSize(), videoRatio) }
            .then(if (cover == null) Modifier else Modifier.onLayoutRectChanged(0, 0) { cover.placePicture(it.boundsInWindow.toRect()) }),
        contentAlignment = Alignment.Center,
    ) {
        if (instead != null) {
            Box(Modifier.fillMaxSize().glassContent(), Alignment.Center) {
                // Some of them have black bars of their own.
                AsyncImage(instead, contentDescription = null, Modifier.aspectRatio(16f / 9), contentScale = ContentScale.Crop)
            }
        } else if (player != null) {
            val presentation = rememberPresentationState(player)
            // The glass sees the picture only if it's drawn, and only then it gets the zoom.
            val isDrawn = isMoving || zoom.isZoomed || cover == null || cover.isCovered || cover.isTouched
            PictureSurface(
                player,
                isDrawn,
                Modifier
                    .graphicsLayer {
                        scaleX = zoom.scale
                        scaleY = zoom.scale
                        translationX = zoom.offset.x
                        translationY = zoom.offset.y
                    }
                    .resizeWithContentScale(ContentScale.Fit, presentation.videoSizeDp),
                still = still,
            )
            if (presentation.coverSurface) Box(Modifier.matchParentSize().background(Color.Black))
        }
    }
}

/** Tells the [cover] while a finger is on the picture, so that the picture is ready for the glass a touch brings. */
fun Modifier.tellTouches(cover: GlassCover?): Modifier = if (cover == null) this else pointerInput(cover) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        cover.isTouched = true
        try {
            while (awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }) continue
        } finally {
            cover.isTouched = false
        }
    }
}

/**
 * Everything over the picture on the video's own screen: the gestures, the controls that come and go, the messages.
 *
 * @param next what to offer at the end, null if there's nothing
 * @param nextAtMs when it begins by itself, null unless it's about to
 * @param onStay not to go on by itself
 * @param onLike null if there's nothing to like yet, or if there's a button for it elsewhere on the screen
 * @param onChat shows the chat beside the picture or hides it, null if there's none
 * @param onTv sends the video to a TV, null away from home
 * @param isHeardAlong whether the sound is on while the same plays on a TV, null if it doesn't
 * @param codes in the frame the video stands at
 * @param onPicture brings the picture back, null unless only the sound is played
 * @param skipped what has just been, null if nothing
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerOverlay(
    player: Player?,
    state: PlayerUiState?,
    error: AppError?,
    report: String?,
    segments: List<SkipSegment>,
    chapters: List<Chapter>,
    storyboard: Storyboard?,
    place: VideoPlace,
    zoom: PictureZoom,
    isFullscreen: Boolean,
    areControlsVisible: Boolean,
    canHideControls: Boolean,
    heading: Video?,
    isLiked: Boolean,
    next: Video?,
    nextAtMs: Long?,
    onControlsVisible: (Boolean) -> Unit,
    onLike: ((Boolean) -> Unit)?,
    onStay: () -> Unit,
    onSubtitles: (show: Boolean) -> Unit,
    onChat: (() -> Unit)?,
    onTv: (() -> Unit)?,
    isHeardAlong: Boolean?,
    onHearAlong: (Boolean) -> Unit,
    onSettings: () -> Unit,
    onFullscreen: (Boolean) -> Unit,
    onMinimize: () -> Unit,
    onRelated: () -> Unit,
    onRetry: () -> Unit,
    onSignIn: (() -> Unit)?,
    onPicture: (() -> Unit)?,
    codes: List<QrCode>,
    onCodes: () -> Unit,
    skipped: SkipSegment?,
    onUndoSkip: (SkipSegment) -> Unit,
) {
    val hints = remember { PlayerHints() }
    hints.ClearInTime()
    var isSeeking by remember { mutableStateOf(false) }
    // Which ones they are turns out once the player has chosen.
    var isToldAboutSubtitles by remember { mutableStateOf(false) }
    val subtitlesOff = stringResource(R.string.subtitles_are_off)
    val shownSubtitles = state?.shownSubtitles
    LaunchedEffect(shownSubtitles) {
        if (isToldAboutSubtitles) hints.note(shownSubtitles?.name ?: subtitlesOff)
        isToldAboutSubtitles = false
    }
    // The next video is offered among them.
    LaunchedEffect(state?.isEnded) {
        if (state?.isEnded == true) {
            // A playlist goes on at once.
            delay(END_SETTLES_MS)
            onControlsVisible(true)
        }
    }
    // Some need longer to find the right one, which there's a setting for in the system.
    val timeoutMs = LocalAccessibilityManager.current
        ?.calculateRecommendedTimeoutMillis(CONTROLS_TIMEOUT_MS, containsIcons = true, containsText = true, containsControls = true)
        ?: CONTROLS_TIMEOUT_MS
    LaunchedEffect(areControlsVisible, state?.isPlaying, isSeeking, canHideControls, timeoutMs) {
        if (areControlsVisible && state?.isPlaying == true && !isSeeking && canHideControls) {
            delay(timeoutMs)
            onControlsVisible(false)
        }
    }

    val gestures = rememberGestures(
        player, chapters, place, zoom, hints, isFullscreen,
        // The first tap beside the offer refuses it, the next one leaves only the picture.
        onTap = { if (nextAtMs != null) onStay() else onControlsVisible(!areControlsVisible) },
        onControlsHidden = { onControlsVisible(false) },
        onFullscreen = onFullscreen,
        onMinimize = onMinimize,
        onRelated = onRelated,
    )
    val edge = with(LocalDensity.current) { if (isFullscreen) 30.dp.toPx() else 0f }
    val cover = LocalGlassCover.current
    BoxWithConstraints(Modifier.fillMaxSize().tellTouches(cover).playerGestures(gestures, edge, isEnabled = !isSeeking)) {
        val sizes = remember(maxHeight) { ControlSizes(maxHeight) }
        // In full screen the picture goes under the camera cutout and the corners of the screen, the buttons don't.
        val insets = if (isFullscreen) {
            WindowInsets.displayCutout.union(screenCornerInsets(sizes.corner, ControlsPadding))
        } else {
            WindowInsets(0)
        }
        if (player == null || state == null) {
            if (error == null) PlayerSpinner(Modifier.align(Alignment.Center), width = sizes.play)
        } else {
            // Above the bar with the time, whether that's shown or not: this way it doesn't jump.
            val skipNoteBottom = sizes.bar + ControlsPadding * 2 + if (onLike != null) (sizes.like - SkipNoteHeight) / 2 else 0.dp
            val bottomInset = insets.asPaddingValues().calculateBottomPadding()
            if (!isSeeking) SubtitlesOverPicture(
                player,
                Modifier.matchParentSize(),
                bottom = when {
                    skipped != null -> skipNoteBottom + SkipNoteHeight + ControlsPadding + bottomInset
                    areControlsVisible -> sizes.bar + ControlsPadding * 2 + bottomInset
                    else -> ControlsPadding
                },
            )
            AnimatedVisibility(areControlsVisible, Modifier.matchParentSize(), enter = fadeIn(), exit = fadeOut()) {
                PlayerControls(
                    player = player,
                    state = state,
                    segments = segments,
                    chapters = chapters,
                    storyboard = storyboard,
                    sizes = sizes,
                    isFullscreen = isFullscreen,
                    heading = heading,
                    isLiked = isLiked,
                    next = next,
                    nextAtMs = nextAtMs,
                    onStay = onStay,
                    onLike = onLike,
                    onSeeking = {
                        isSeeking = it
                        // The finger may have caught the seek bar as it was fading out.
                        if (it) onControlsVisible(true)
                    },
                    onSubtitles = {
                        isToldAboutSubtitles = true
                        onSubtitles(state.shownSubtitles == null)
                    },
                    onChat = onChat,
                    onTv = onTv,
                    isHeardAlong = isHeardAlong,
                    onHearAlong = onHearAlong,
                    onSettings = onSettings,
                    onFullscreen = { onFullscreen(!isFullscreen) },
                    insets = insets,
                )
            }
            if (state.isBuffering && !areControlsVisible) PlayerSpinner(Modifier.align(Alignment.Center), width = sizes.play)
            SkipNote(
                skipped.takeIf { !isSeeking && error == null },
                onUndoSkip,
                Modifier.align(Alignment.BottomStart).windowInsetsPadding(insets).padding(
                    // Beside the like, which comes with the other controls.
                    start = ControlsPadding + if (onLike != null) sizes.like + ControlsPadding else 0.dp,
                    end = ControlsPadding,
                    bottom = skipNoteBottom,
                ),
            )
        }
        if (areControlsVisible && !isSeeking && state?.isEnded != true && hints.note == null) {
            // Without the picture there are no codes in it.
            val isForCodes = codes.isNotEmpty()
            if (isFullscreen || labelHeight() <= sizes.roomBelowCorners) {
                // At the top in full screen there's the title. Otherwise the buttons in the corners leave too little room between them.
                val place = if (isFullscreen) {
                    Modifier.align(Alignment.BottomCenter).windowInsetsPadding(insets).padding(bottom = sizes.bar + ControlsPadding * 3)
                } else {
                    Modifier.align(Alignment.TopCenter).padding(top = sizes.belowCorners)
                }
                if (isForCodes) QrButton(codes, onCodes, place.widthIn(max = maxWidth * 0.7f))
                else if (onPicture != null) PictureButton(onPicture, place)
            } else {
                // Over a low picture, or with large text, it'd cover the button in the middle.
                val place = Modifier.align(Alignment.TopEnd).padding(top = sizes.belowCorners, end = ControlsPadding)
                if (isForCodes) QrIconButton(onCodes, sizes.corner, place)
                else if (onPicture != null) GlassIconButton(
                    ImageVector.vectorResource(R.drawable.ic_visibility), stringResource(R.string.show_picture), onPicture, place,
                    size = sizes.corner, iconSize = sizes.corner * 0.54f, style = GlassStyles.Clear, tint = Color.White,
                )
            }
        }
        error?.let { PlayerError(it, report, onRetry, onSignIn) }
        Hints(hints)
        AnimatedVisibility(
            // With nothing playing it's the only way back.
            visible = (areControlsVisible && !isSeeking) || player == null || error != null,
            modifier = Modifier.align(Alignment.TopStart),
            // Together with the other controls.
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            GlassIconButton(
                icon = Icons.Default.KeyboardArrowDown,
                contentDescription = stringResource(if (isFullscreen) R.string.exit_fullscreen else R.string.minimize),
                onClick = { if (isFullscreen) onFullscreen(false) else onMinimize() },
                modifier = Modifier.windowInsetsPadding(insets).padding(ControlsPadding),
                size = sizes.corner,
                iconSize = sizes.corner * 0.54f,
                style = GlassStyles.Clear,
                tint = Color.White,
            )
        }
    }
}

/** Only the sound is played until then. */
@Composable
private fun PictureButton(onClick: () -> Unit, modifier: Modifier) = GlassButtonSurface(onClick, modifier, style = GlassStyles.Clear) {
    Text(
        stringResource(R.string.show_picture),
        // Clear glass alone wouldn't keep it readable over a bright picture.
        Modifier.background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 16.dp, vertical = LabelPadding),
        color = Color.White,
        style = MaterialTheme.typography.labelLarge,
    )
}

@Composable
private fun rememberGestures(
    player: Player?,
    chapters: List<Chapter>,
    place: VideoPlace,
    zoom: PictureZoom,
    hints: PlayerHints,
    isFullscreen: Boolean,
    onTap: () -> Unit,
    onControlsHidden: () -> Unit,
    onFullscreen: (Boolean) -> Unit,
    onMinimize: () -> Unit,
    onRelated: () -> Unit,
): PlayerGestures {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val doubleSpeed = stringResource(R.string.double_speed)
    val filled = stringResource(R.string.zoom_filled)
    /** What the speed was before it was doubled, and the video it was for. */
    val held = remember { mutableStateOf<Pair<String?, Float>?>(null) }
    val currentChapters by rememberUpdatedState(chapters)
    /** Whether something would happen if the finger let go of the video now. */
    val isFarEnough = remember { mutableStateOf(false) }

    return object : PlayerGestures {
        override val isZoomable get() = isFullscreen && player != null
        override val isZoomed get() = isFullscreen && zoom.isZoomed

        override fun onTap() = onTap()

        override fun onSeek(forward: Boolean) {
            if (player == null) return
            if (forward) player.seekForward() else player.seekBack()
            haptic.play(Touch.Press)
            hints.seek(forward, ((if (forward) player.seekForwardIncrement else player.seekBackIncrement) / 1_000).toInt())
        }

        override fun onChapter(forward: Boolean) {
            val chapter = currentChapters.from(player?.currentPosition ?: return, forward) ?: return
            player.seekTo(chapter.startMs)
            haptic.play(Touch.Choice)
            hints.note(chapter.title)
        }

        override fun onHold(): Boolean {
            if (player == null || !player.isPlaying || player.isCurrentMediaItemLive) return false
            held.value = player.currentMediaItem?.mediaId to player.playbackParameters.speed
            player.setPlaybackSpeed(2f)
            haptic.play(Touch.Hold)
            hints.note(doubleSpeed, isLasting = true)
            onControlsHidden()
            return true
        }

        override fun onHoldEnd() {
            val (videoId, speed) = held.value ?: return
            held.value = null
            // Another video has begun at its usual speed.
            if (player?.currentMediaItem?.mediaId == videoId) player?.setPlaybackSpeed(speed)
            hints.clearNote()
        }

        override fun onDrag(by: Float) {
            if (isFullscreen || place.pull < 0 || place.minimized == 0f && by < 0) {
                place.pullBy(by)
                // Further than up from the video's screen there's only the way to the small window.
                if (!isFullscreen && place.pull > 0) place.endPull()
            } else {
                place.minimizeBy(by, wholeWay = maxOf(place.mini.rect.top - place.full.top, place.full.height * 1.5f))
            }
            val isFar = abs(place.pull) > with(density) { FarPull.toPx() } || place.minimized > FAR_MINIMIZED
            if (isFar && !isFarEnough.value) haptic.play(Touch.Threshold)
            isFarEnough.value = isFar
        }

        /** Thrown, the video gets there without the finger. */
        private fun feelThrow() {
            if (!isFarEnough.value) haptic.play(Touch.Threshold)
        }

        override fun onDragEnd(velocity: Float) = with(density) {
            val far = FarPull.toPx()
            val fast = 875.dp.toPx()
            val pull = place.pull
            when {
                isFullscreen -> {
                    if (pull > far || pull > 0 && velocity > fast) {
                        feelThrow()
                        place.endPull()
                        onFullscreen(false)
                    } else {
                        if (pull < -far || pull < 0 && velocity < -fast) {
                            feelThrow()
                            onRelated()
                        }
                        place.settle(isMinimized = false)
                    }
                }
                pull < -far || pull < 0 && velocity < -fast -> {
                    feelThrow()
                    place.endPull()
                    onFullscreen(true)
                }
                place.minimized > FAR_MINIMIZED && velocity > -fast || place.minimized > 0 && velocity > fast -> {
                    feelThrow()
                    onMinimize()
                }
                else -> place.settle(isMinimized = false)
            }
            isFarEnough.value = false
        }

        override fun onZoom(center: Offset, pan: Offset, by: Float) {
            zoom.change(center, pan, by)
            if (by != 1f) hints.note(zoomText(), isLasting = true)
        }

        override fun onZoomEnd() {
            val before = zoom.scale
            zoom.settle()
            // It has snapped to the edges of the screen.
            if (zoom.scale != before && (zoom.isFilling || !zoom.isZoomed)) haptic.play(Touch.Choice)
            if (hints.note != null || zoom.scale != before) hints.note(zoomText())
        }

        private fun zoomText() = if (zoom.isFilling) filled else "${(zoom.scale * 10).roundToInt() / 10f}×"
    }
}

@Composable
private fun BoxScope.Hints(hints: PlayerHints) {
    SeekHint(hints.seek?.takeIf { !it.forward }, isForward = false, Modifier.align(Alignment.CenterStart))
    SeekHint(hints.seek?.takeIf { it.forward }, isForward = true, Modifier.align(Alignment.CenterEnd))
    hints.note?.let {
        Text(
            it,
            Modifier.align(Alignment.TopCenter).padding(top = 14.dp, start = 60.dp, end = 60.dp)
                .background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(horizontal = 14.dp, vertical = 6.dp),
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun shade(alpha: Float) = Color.Black.copy(alpha = alpha)

/** How far it has gone: arrows light up one after another over a soft shade at the side, the number rolls on. */
@Composable
private fun SeekHint(seek: PlayerHints.Seek?, isForward: Boolean, modifier: Modifier) =
    AnimatedVisibility(seek != null, modifier, enter = fadeIn(tween(120)), exit = fadeOut(tween(260))) {
        // It's still there while it fades out.
        val shown = remember { arrayOf(seek) }
        if (seek != null) shown[0] = seek
        val lit = remember { Animatable(0f) }
        LaunchedEffect(seek) {
            if (seek == null) return@LaunchedEffect
            lit.snapTo(0f)
            lit.animateTo(1f, tween(450, easing = LinearEasing))
        }
        Column(
            Modifier.fillMaxHeight().fillMaxWidth(0.4f).drawBehind {
                val side = Offset(if (isForward) size.width else 0f, center.y)
                // Dark enough behind the text for it to be read on snow, and without an edge.
                drawRect(Brush.radialGradient(0f to shade(0.6f), 0.55f to shade(0.45f), 0.8f to shade(0.14f), 1f to shade(0f), center = side, radius = size.width))
            }.padding(start = if (isForward) 24.dp else 0.dp, end = if (isForward) 0.dp else 24.dp),
            Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            Alignment.CenterHorizontally,
        ) {
            Canvas(Modifier.size(38.dp, 14.dp)) {
                val arrow = Size(6.dp.toPx(), size.height - 3.dp.toPx())
                val step = (size.width - arrow.width - 3.dp.toPx()) / 2
                repeat(3) { i ->
                    val alpha = 0.3f + 0.7f * (lit.value * 3 - i).coerceIn(0f, 1f)
                    val back = 1.5.dp.toPx() + i * step
                    fun x(along: Float) = if (isForward) along else size.width - along
                    val path = Path().apply {
                        moveTo(x(back), center.y - arrow.height / 2)
                        lineTo(x(back + arrow.width), center.y)
                        lineTo(x(back), center.y + arrow.height / 2)
                    }
                    drawPath(path, Color.White.copy(alpha = alpha), style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            AnimatedContent(
                shown[0]?.seconds ?: 0,
                transitionSpec = {
                    (slideInVertically(tween(180)) { it / 2 } + fadeIn(tween(180)))
                        .togetherWith(slideOutVertically(tween(180)) { -it / 2 } + fadeOut(tween(120)))
                        .using(SizeTransform(clip = false))
                },
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.seconds, it), style = MaterialTheme.typography.labelLarge.merge(OverPicture), maxLines = 1)
            }
        }
    }

/** How far the video is to be pulled for something to happen. */
private val FarPull = 70.dp
private const val FAR_MINIMIZED = 0.25f
private const val CONTROLS_TIMEOUT_MS = 3_000L
private const val END_SETTLES_MS = 300L
