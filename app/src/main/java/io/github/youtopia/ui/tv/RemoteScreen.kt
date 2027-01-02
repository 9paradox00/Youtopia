package io.github.youtopia.ui.tv

import android.os.SystemClock
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.session.R as Media3R
import coil3.compose.AsyncImage
import io.github.youtopia.R
import io.github.youtopia.appContainer
import io.github.youtopia.data.Video
import io.github.youtopia.tv.KnownTv
import io.github.youtopia.tv.TvControl
import io.github.youtopia.tv.TvKey
import io.github.youtopia.tv.TvProgress
import io.github.youtopia.ui.common.Cassette
import io.github.youtopia.ui.common.CenteredMessage
import io.github.youtopia.ui.common.LeftToRight
import io.github.youtopia.ui.common.RetryButton
import io.github.youtopia.ui.common.SmallCassette
import io.github.youtopia.ui.common.windowRoom
import io.github.youtopia.ui.glass.GlassBar
import io.github.youtopia.ui.glass.GlassBarHeight
import io.github.youtopia.ui.glass.GlassIconButton
import io.github.youtopia.ui.glass.GlassPill
import io.github.youtopia.ui.glass.GlassSurface
import io.github.youtopia.ui.glass.chosenColor
import io.github.youtopia.ui.glass.isDark
import io.github.youtopia.ui.glass.keyGlass
import io.github.youtopia.ui.glass.outlinedGlass
import io.github.youtopia.ui.glass.panelShape
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt
import io.github.youtopia.ui.video.formatTime
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the remote control may open over itself. */
enum class RemoteSheet { Tvs, Full, Keyboard, Voice, Apps, Sleep, Subtitles }

/**
 * The remote control of a TV: connected while it's in sight, and only then.
 *
 * @param isInFront whether nothing is over it
 * @param onTakeBack goes on with the video on the phone
 * @param onAlong shows it on the phone as well, while it goes on on the TV
 */
@Composable
fun RemoteScreen(isInFront: Boolean, contentPadding: PaddingValues, onSheet: (RemoteSheet) -> Unit, onTakeBack: (Video, positionMs: Long) -> Unit, onAlong: (TvControl) -> Unit) {
    val app = LocalContext.current.appContainer
    val control by app.tvs.control.collectAsStateWithLifecycle()
    val tvs by app.tvs.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LifecycleStartEffect(isInFront) {
        val opening = if (isInFront) scope.launch { app.tvs.openSaved() } else null
        onStopOrDispose {
            opening?.cancel()
            if (isInFront) app.tvs.close()
        }
    }
    // It's only about to be looked for.
    var isNew by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(100.milliseconds)
        isNew = false
    }
    val current = control ?: return Box(Modifier.fillMaxSize().padding(contentPadding), Alignment.Center) {
        if (tvs.isLooking || isNew || tvs.saved.isNotEmpty()) Cassette()
        else CenteredMessage(stringResource(R.string.tv_none_hint), title = stringResource(R.string.tv_none)) { RetryButton { app.tvs.look(isEverywhere = true) } }
    }
    val state by current.state.collectAsStateWithLifecycle()
    val notSent = stringResource(R.string.tv_not_sent)
    val closed by rememberUpdatedState(stringResource(R.string.tv_unavailable, state.tv.appName))
    LaunchedEffect(current) {
        current.problems.collect {
            app.notices.tell(
                when (it) {
                    TvControl.Problem.NotSent -> notSent
                    TvControl.Problem.Closed -> closed
                },
            )
        }
    }

    val takeBack: () -> Unit = { current.takeBack()?.let { (video, positionMs) -> onTakeBack(video, positionMs) } }
    if (isRemoteSideways()) return SidewaysRemote(state, current, contentPadding, takeBack, { onAlong(current) }, onSheet)
    Box(Modifier.fillMaxSize().padding(contentPadding).padding(horizontal = 16.dp, vertical = 4.dp), Alignment.TopCenter) {
        val isLow = windowRoom().height < LowHeight
        val strip = if (isLow) 48.dp else 56.dp
        Column(Modifier.widthIn(max = 560.dp).fillMaxSize(), Arrangement.spacedBy(if (isLow) 10.dp else 14.dp)) {
            NowOnTv(state, current) { onAlong(current) }
            ExtraStrip(state, strip, takeBack, onSheet)
            Row(Modifier.weight(1f).fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                UprightVolume(state, current, Modifier.width(44.dp).fillMaxHeight())
                Pad(state, current, onSheet, Modifier.weight(1f).fillMaxHeight())
            }
            KeyStrip(tvKeys(state, current, onSheet), strip)
            PlayerStrip(state, current, strip)
        }
    }
}

/** Which TV it is, and what turns it on and off. */
@Composable
fun RemoteBar(onSheet: (RemoteSheet) -> Unit, modifier: Modifier = Modifier) {
    val tvs = LocalContext.current.appContainer.tvs
    val control by tvs.control.collectAsStateWithLifecycle()
    val state = control?.state?.collectAsStateWithLifecycle()?.value
    GlassBar(modifier) {
        TvName(state, onSheet, Modifier.weight(1f))
        if (state != null) PowerKey(state, { control?.press(TvKey.Power) }, onSheet, Modifier.padding(end = 4.dp))
    }
}

@Composable
internal fun TvName(state: TvControl.State?, onSheet: (RemoteSheet) -> Unit, modifier: Modifier, sidePadding: Dp = 8.dp) = Column(
    modifier.clip(panelShape(16.dp))
        .clickable(role = Role.Button, onClick = { onSheet(RemoteSheet.Tvs) }.felt(Touch.Press))
        .heightIn(min = GlassBarHeight).padding(horizontal = sidePadding),
    Arrangement.Center,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            state?.tv?.title ?: stringResource(R.string.remote), Modifier.weight(1f, fill = false),
            maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge,
        )
        Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (state?.connection == TvControl.Connection.Coming) SmallCassette(Modifier.padding(start = 8.dp))
    }
    if (state != null) Text(state.tv.appName, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun PowerKey(state: TvControl.State, onPower: () -> Unit, onSheet: (RemoteSheet) -> Unit, modifier: Modifier = Modifier) = GlassIconButton(
    ImageVector.vectorResource(R.drawable.ic_power), stringResource(R.string.tv_power),
    { if (state.full != null) onPower() else onSheet(RemoteSheet.Full) },
    modifier, style = keyGlass(), tint = if (isDark) PowerOnDark else PowerOnLight, touch = Touch.Key,
)

val KnownTv.appName: String get() = if (isSmartTube) SMART_TUBE else "YouTube"

/** Without the full remote what it takes to have it comes first. */
private fun TvControl.State.orFull(sheet: RemoteSheet) = if (full != null) sheet else RemoteSheet.Full

@Composable
internal fun NowOnTv(state: TvControl.State, control: TvControl, onAlong: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val playing = state.playing?.takeIf { state.isOn }
    val isAway = state.isOn && !state.isAppSeen && state.connection != TvControl.Connection.Coming
    Row(
        Modifier.fillMaxWidth().clip(panelShape(14.dp))
            .clickable(playing != null, stringResource(R.string.tv_watch_along), Role.Button, onClick = onAlong.felt(Touch.Press)).padding(horizontal = 4.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        // With large text there's no room for it beside what's said of the TV.
        if (playing != null || LocalDensity.current.fontScale < LARGE_TEXT) Box(
            Modifier.width(118.dp).aspectRatio(16f / 9).clip(panelShape(14.dp)).background(colors.onSurface.copy(alpha = 0.08f)),
            Alignment.Center,
        ) {
            if (playing == null) Icon(ImageVector.vectorResource(R.drawable.ic_tv), contentDescription = null, Modifier.size(28.dp), tint = colors.onSurfaceVariant)
            else AsyncImage(
                playing.video.thumbnailUrl ?: "https://i.ytimg.com/vi/${playing.video.id}/mqdefault.jpg", contentDescription = null,
                Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                when {
                    state.isSending -> stringResource(R.string.tv_sending)
                    !state.isOn -> stringResource(R.string.tv_off)
                    playing != null -> playing.video.title
                    state.connection == TvControl.Connection.Coming -> stringResource(R.string.tv_connecting)
                    isAway -> stringResource(if (state.isUnknown) R.string.tv_not_connected else R.string.tv_app_closed, state.tv.appName)
                    else -> stringResource(R.string.tv_nothing_on)
                },
                maxLines = if (playing != null) 2 else 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
            )
            if (playing != null) TvTime(playing, control, state.isAppSeen, note = when {
                state.isAdOn -> stringResource(R.string.tv_ad)
                // It may not be so there any more.
                state.isUnknown -> stringResource(R.string.tv_not_connected, state.tv.appName)
                state.isWaiting -> stringResource(R.string.tv_app_closed, state.tv.appName)
                else -> playing.video.channelName ?: playing.video.author
            })
        }
        if (state.isSending) SmallCassette()
        else if (isAway) GlassPill(control::openApp) { Text(stringResource(R.string.tv_open_app)) }
    }
}

/** @param label a short [text], for under the icon */
internal class RemoteKey(val icon: Int, val text: Int, val label: Int = text, val isEnabled: Boolean = true, val onClick: () -> Unit)

/** What an ordinary remote control doesn't have. */
internal fun extraKeys(state: TvControl.State, onSheet: (RemoteSheet) -> Unit) = listOf(
    RemoteKey(R.drawable.ic_subtitles, R.string.subtitles, isEnabled = state.playing != null && state.isAppSeen) { onSheet(RemoteSheet.Subtitles) },
    RemoteKey(R.drawable.ic_apps, R.string.tv_apps, R.string.tv_label_apps) { onSheet(state.orFull(RemoteSheet.Apps)) },
    RemoteKey(R.drawable.ic_moon, R.string.tv_sleep, R.string.tv_label_sleep) { onSheet(state.orFull(RemoteSheet.Sleep)) },
)

internal fun tvKeys(state: TvControl.State, control: TvControl, onSheet: (RemoteSheet) -> Unit) = buildList {
    val isFull = state.full != null
    add(RemoteKey(R.drawable.ic_undo, R.string.back, isEnabled = state.takesArrows || !isFull) {
        if (state.takesArrows) control.press(TvKey.Back) else onSheet(RemoteSheet.Full)
    })
    add(RemoteKey(R.drawable.ic_home_outline, R.string.tv_home, R.string.tv_label_home) { if (isFull) control.press(TvKey.Home) else onSheet(RemoteSheet.Full) })
    add(RemoteKey(R.drawable.ic_keyboard, R.string.tv_keyboard, R.string.tv_label_keyboard) { onSheet(state.orFull(RemoteSheet.Keyboard)) })
    // Not every TV has someone to listen.
    if (state.full?.takesVoice != false) add(RemoteKey(R.drawable.ic_mic, R.string.tv_voice, R.string.tv_label_voice) { onSheet(state.orFull(RemoteSheet.Voice)) })
}

/** On both sides of the one that plays and pauses. */
internal fun playerKeys(state: TvControl.State, control: TvControl): Pair<List<RemoteKey>, List<RemoteKey>> {
    val isThere = state.isAppSeen
    val isPlaying = isThere && state.playing != null
    return listOf(
        RemoteKey(Media3R.drawable.media3_icon_previous, R.string.previous_video, isEnabled = isThere && state.hasPrevious, onClick = control::previous),
        RemoteKey(Media3R.drawable.media3_icon_skip_back_10, R.string.tv_back_10, isEnabled = isPlaying) { control.seekBy(-SEEK_MS) },
    ) to listOf(
        RemoteKey(Media3R.drawable.media3_icon_skip_forward_10, R.string.tv_forward_10, isEnabled = isPlaying) { control.seekBy(SEEK_MS) },
        RemoteKey(Media3R.drawable.media3_icon_next, R.string.next_video, isEnabled = isThere && state.hasNext, onClick = control::next),
    )
}

internal val TvControl.State.showsPause get() = playing?.progress?.state.let { it == TvProgress.State.Playing || it == TvProgress.State.Loading }
internal val TvControl.State.canPlay get() = !isAsking && (playing != null && isAppSeen || full != null || isWaiting || isNothingOpen && connection == TvControl.Connection.There)

/** Goes on by itself: the TV only tells of changes. */
@Composable
private fun TvTime(playing: TvControl.Playing, control: TvControl, isSeekable: Boolean, note: String?) {
    var positionMs by remember { mutableLongStateOf(playing.positionMs(SystemClock.elapsedRealtime())) }
    var soughtMs by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(playing) {
        while (true) {
            positionMs = playing.positionMs(SystemClock.elapsedRealtime())
            if (playing.progress.state != TvProgress.State.Playing) break
            delay(500.milliseconds)
        }
    }
    val durationMs = playing.progress.durationMs
    val shownMs = soughtMs ?: positionMs
    LeftToRight {
        // It comes in a moment, and nothing should move then.
        if (durationMs <= 0) Spacer(Modifier.height(TimeHeight))
        else Line(
            shownMs.toFloat() / durationMs, stringResource(R.string.playback_position), formatTime(shownMs), Modifier.fillMaxWidth().height(TimeHeight),
            onChange = { soughtMs = (it * durationMs).toLong() },
            onDone = {
                // Nothing there would be sought, and it'd only seem to.
                if (isSeekable) soughtMs?.let {
                    control.seekTo(it)
                    positionMs = it
                }
                soughtMs = null
            },
        )
        val time = if (durationMs <= 0) null else "${formatTime(shownMs)} / ${formatTime(durationMs)}"
        Text(
            listOfNotNull(time, note).joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Where it can be set from 0 to 1 by a finger, from left to right or up. */
@Composable
private fun Modifier.setting(value: Float, description: String, told: String, isUpright: Boolean = false, onDone: () -> Unit, onChange: (Float) -> Unit): Modifier {
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    return semantics {
        contentDescription = description
        stateDescription = told
        progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(0f, 1f), 0f..1f)
        setProgress { change(it.coerceIn(0f, 1f)); done(); true }
    }.pointerInput(isUpright) {
        awaitEachGesture {
            val down = awaitFirstDown()
            var last = down
            do {
                last.consume()
                change((if (isUpright) 1f - last.position.y / size.height else last.position.x / size.width).coerceIn(0f, 1f))
                last = awaitPointerEvent().changes.find { it.id == down.id }?.takeIf { it.pressed } ?: break
            } while (true)
            done()
        }
    }
}

/** A thin line, thicker while it's under the finger. */
@Composable
private fun Line(value: Float, description: String, told: String, modifier: Modifier, onDone: () -> Unit, onChange: (Float) -> Unit) {
    var isHeld by remember { mutableStateOf(false) }
    val thickness by animateDpAsState(if (isHeld) 10.dp else 5.dp, label = "line")
    val color = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    Canvas(
        modifier.setting(value, description, told, onDone = { isHeld = false; onDone() }) {
            isHeld = true
            onChange(it)
        },
    ) {
        val thick = thickness.toPx()
        val round = CornerRadius(thick / 2)
        val top = Offset(0f, center.y - thick / 2)
        drawRoundRect(track, top, Size(size.width, thick), round)
        drawRoundRect(color, top, Size(size.width * value.coerceIn(0f, 1f), thick), round)
    }
}

@Composable
internal fun Pad(state: TvControl.State, control: TvControl, onSheet: (RemoteSheet) -> Unit, modifier: Modifier) {
    val moves = state.takesArrows
    val names = if (moves) listOf(R.string.tv_up, R.string.tv_down, R.string.tv_left, R.string.tv_right)
    else listOf(R.string.tv_louder, R.string.tv_quieter, R.string.tv_back_10, R.string.tv_forward_10)
    TouchPad(
        description = stringResource(if (moves) R.string.tv_pad else R.string.tv_pad_player),
        ways = Way.entries.zip(names.map { stringResource(it) }).toMap(),
        onWay = {
            if (moves) control.press(
                when (it) { Way.Up -> TvKey.Up; Way.Down -> TvKey.Down; Way.Left -> TvKey.Left; Way.Right -> TvKey.Right },
            ) else when (it) {
                Way.Up -> control.stepVolume(isUp = true)
                Way.Down -> control.stepVolume(isUp = false)
                Way.Left -> control.seekBy(-SEEK_MS)
                Way.Right -> control.seekBy(SEEK_MS)
            }
        },
        // To ask may bring SmartTube to the front, and here it's easily touched by chance.
        onTap = { if (moves) control.press(TvKey.Select) else if (!state.isUnknown) control.playPause() },
        modifier.heightIn(min = 120.dp),
    ) {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(ImageVector.vectorResource(R.drawable.ic_touch), contentDescription = null, Modifier.size(32.dp), tint = color)
            Text(
                stringResource(if (moves) R.string.tv_pad_hint else R.string.tv_pad_player_hint), Modifier.padding(horizontal = 16.dp), color = color,
                textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium.run { copy(lineHeight = fontSize * 1.7f) },
            )
        }
        // Not under the finger.
        if (!moves && state.canLinkFull) GlassPill({ onSheet(RemoteSheet.Full) }, Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp)) {
            Text(stringResource(R.string.tv_full))
        }
    }
}

@Composable
internal fun UprightVolume(state: TvControl.State, control: TvControl, modifier: Modifier) =
    Column(modifier, Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        LouderIcon(control)
        VolumeSlider(state, control, Modifier.weight(1f).width(40.dp))
        MuteIcon(state, control)
    }

private val TvControl.State.isSilent get() = isMuted || volume == 0f

@Composable
private fun VolumeSlider(state: TvControl.State, control: TvControl, modifier: Modifier) {
    var chosen by remember { mutableStateOf<Float?>(null) }
    // The TV may not have told it yet.
    val volume = chosen ?: state.volume ?: 0f
    val told = (chosen ?: state.volume)?.let { "${(it * 100).roundToInt()}%" }.orEmpty()
    GlassSurface(
        modifier.setting(volume, stringResource(R.string.tv_volume), told, isUpright = true, onDone = {
            chosen?.let(control::setVolume)
            chosen = null
        }) { chosen = it },
        shape = CircleShape,
        style = outlinedGlass(),
        contentAlignment = Alignment.BottomStart,
    ) {
        val shown = (if (chosen == null) animateFloatAsState(volume, label = "volume").value else volume).coerceIn(0f, 1f)
        Box(
            Modifier.fillMaxWidth().fillMaxHeight(shown)
                .background(chosenColor.copy(alpha = if (state.isSilent && chosen == null) 0.12f else 0.38f)),
        )
    }
}

@Composable
private fun MuteIcon(state: TvControl.State, control: TvControl) = MaterialTheme.colorScheme.run {
    VolumeIcon(Media3R.drawable.media3_icon_volume_off, if (state.isSilent) R.string.tv_unmute else R.string.tv_mute, if (state.isSilent) primary else onSurface, control::toggleMute)
}

@Composable
private fun LouderIcon(control: TvControl) =
    VolumeIcon(Media3R.drawable.media3_icon_volume_up, R.string.tv_louder, MaterialTheme.colorScheme.onSurface) { control.stepVolume(isUp = true) }

@Composable
private fun VolumeIcon(icon: Int, text: Int, tint: Color, onClick: () -> Unit) = Box(
    Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick.felt(Touch.Key)), Alignment.Center,
) { Icon(ImageVector.vectorResource(icon), stringResource(text), Modifier.size(24.dp), tint = tint) }

internal val LowHeight = 700.dp
private val TimeHeight = 22.dp
internal const val DISABLED = 0.35f
private const val LARGE_TEXT = 1.3f
private const val SEEK_MS = 10_000L
private val PowerOnDark = Color(0xFFFFB4AB)
private val PowerOnLight = Color(0xFFBA1A1A)
