package io.github.youtopia.ui.tv

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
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
import io.github.youtopia.ui.common.RetryButton
import io.github.youtopia.ui.common.LeftToRight
import io.github.youtopia.ui.common.SmallCassette
import io.github.youtopia.ui.common.windowRoom
import io.github.youtopia.ui.glass.GlassBar
import io.github.youtopia.ui.glass.GlassBarHeight
import io.github.youtopia.ui.glass.GlassButtonSurface
import io.github.youtopia.ui.glass.GlassIconButton
import io.github.youtopia.ui.glass.GlassPill
import io.github.youtopia.ui.glass.GlassSurface
import io.github.youtopia.ui.glass.PillLook
import io.github.youtopia.ui.glass.panelShape
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.video.formatTime
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

/** What the remote control may open over itself. */
enum class RemoteSheet { Tvs, Full, Keyboard, Voice, Apps, Sleep, Subtitles }

/**
 * The remote control of a TV: connected while it's in sight, and only then.
 *
 * @param isInFront whether nothing is over it
 * @param onTakeBack goes on with the video on the phone
 */
@Composable
fun RemoteScreen(isInFront: Boolean, contentPadding: PaddingValues, onSheet: (RemoteSheet) -> Unit, onTakeBack: (Video, positionMs: Long) -> Unit) {
    val app = LocalContext.current.appContainer
    val control by app.tvs.control.collectAsStateWithLifecycle()
    val tvs by app.tvs.state.collectAsStateWithLifecycle()
    // The app may have been opened right here, before any TV has been found.
    val hasTv = control != null || tvs.inReach.isNotEmpty()
    LifecycleStartEffect(isInFront, hasTv) {
        if (isInFront) (app.tvs.control.value?.tv ?: app.tvs.state.value.inReach.firstOrNull())?.let(app.tvs::open)
        onStopOrDispose { if (isInFront) app.tvs.close() }
    }
    val current = control ?: return Box(Modifier.fillMaxSize().padding(contentPadding), Alignment.Center) {
        if (tvs.isLooking || hasTv) Cassette()
        else CenteredMessage(stringResource(R.string.tv_none_hint), title = stringResource(R.string.tv_none)) { RetryButton { app.tvs.look() } }
    }
    val state by current.state.collectAsStateWithLifecycle()
    LaunchedEffect(current) { current.problems.collect { app.notices.tell(R.string.tv_not_sent) } }

    val takeBack: () -> Unit = { current.takeBack()?.let { (video, positionMs) -> onTakeBack(video, positionMs) } }
    Box(Modifier.fillMaxSize().padding(contentPadding).padding(horizontal = 16.dp, vertical = 4.dp), Alignment.TopCenter) {
        val room = windowRoom()
        if (room.width > room.height && room.isWide) Row(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp)) {
            // All of it fits into a phone turned sideways like this.
            Column(Modifier.weight(1f).fillMaxHeight(), Arrangement.spacedBy(12.dp)) {
                Pad(state, current, onSheet, Modifier.weight(1f).fillMaxWidth())
                Volume(state, current)
            }
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
                NowOnTv(state, current, takeBack, onSheet)
                Buttons(state, current, onSheet)
            }
        } else Column(Modifier.widthIn(max = 560.dp).fillMaxSize(), Arrangement.spacedBy(12.dp)) {
            NowOnTv(state, current, takeBack, onSheet)
            Pad(state, current, onSheet, Modifier.weight(1f).fillMaxWidth())
            Buttons(state, current, onSheet)
            Volume(state, current)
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
        Box(Modifier.weight(1f)) {
            GlassButtonSurface({ onSheet(RemoteSheet.Tvs) }, Modifier.height(GlassBarHeight)) {
                Row(Modifier.padding(horizontal = 18.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Icon(ImageVector.vectorResource(R.drawable.ic_tv), contentDescription = null, Modifier.size(22.dp))
                    Column {
                        Text(state?.tv?.name ?: stringResource(R.string.remote), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        if (state != null) Text(
                            state.tv.appName, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    if (state?.connection == TvControl.Connection.Coming) SmallCassette()
                }
            }
        }
        if (state != null) {
            GlassIconButton(ImageVector.vectorResource(R.drawable.ic_apps), stringResource(R.string.tv_apps), { onSheet(state.orFull(RemoteSheet.Apps)) })
            GlassIconButton(ImageVector.vectorResource(R.drawable.ic_moon), stringResource(R.string.tv_sleep), { onSheet(state.orFull(RemoteSheet.Sleep)) })
            GlassIconButton(
                ImageVector.vectorResource(R.drawable.ic_power), stringResource(R.string.tv_power),
                { if (state.full != null) control?.press(TvKey.Power) else onSheet(RemoteSheet.Full) },
                tint = PowerRed, touch = Touch.Key,
            )
        }
    }
}

val KnownTv.appName: String get() = if (isSmartTube) SMART_TUBE else "YouTube"

/** Without the full remote what it takes to have it comes first. */
private fun TvControl.State.orFull(sheet: RemoteSheet) = if (full != null) sheet else RemoteSheet.Full

@Composable
private fun NowOnTv(state: TvControl.State, control: TvControl, onTakeBack: () -> Unit, onSheet: (RemoteSheet) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val playing = state.playing?.takeIf { state.isOn }
    GlassSurface(Modifier.fillMaxWidth(), shape = panelShape(28.dp)) {
        Column(Modifier.padding(12.dp), Arrangement.spacedBy(10.dp)) {
            Row(Modifier.heightIn(min = if (playing != null) 72.dp else 60.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                if (playing != null) AsyncImage(
                    playing.video.thumbnailUrl ?: "https://i.ytimg.com/vi/${playing.video.id}/mqdefault.jpg", contentDescription = null,
                    Modifier.width(106.dp).aspectRatio(16f / 9).clip(panelShape(14.dp)), contentScale = ContentScale.Crop,
                )
                Column(Modifier.weight(1f).padding(start = if (playing == null) 8.dp else 0.dp)) {
                    Text(
                        when {
                            state.isSending -> stringResource(R.string.tv_sending)
                            !state.isOn -> stringResource(R.string.tv_off)
                            playing != null -> playing.video.title
                            state.connection == TvControl.Connection.Coming -> stringResource(R.string.tv_connecting)
                            state.connection == TvControl.Connection.Absent -> stringResource(R.string.tv_app_closed, state.tv.appName)
                            else -> stringResource(R.string.tv_nothing_on)
                        },
                        maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
                    )
                    val note = if (state.isAdOn) stringResource(R.string.tv_ad) else playing?.video?.let { it.channelName ?: it.author }
                    if (note != null) Text(note, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                }
                if (state.isSending) SmallCassette(Modifier.padding(end = 8.dp))
                else if (state.connection == TvControl.Connection.Absent && state.isOn) GlassPill(control::openApp) { Text(stringResource(R.string.tv_open_app)) }
            }
            if (playing != null) {
                TvTime(playing, control)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallAction(R.drawable.ic_phone, R.string.tv_take_back, onTakeBack)
                    SmallAction(R.drawable.ic_subtitles, R.string.subtitles) { onSheet(RemoteSheet.Subtitles) }
                }
            }
        }
    }
}

@Composable
private fun SmallAction(icon: Int, text: Int, onClick: () -> Unit) = GlassPill(onClick, sidePadding = 14.dp) {
    Icon(ImageVector.vectorResource(icon), contentDescription = null, Modifier.size(18.dp))
    Text(stringResource(text), maxLines = 1, style = MaterialTheme.typography.labelLarge)
}

/** Goes on by itself: the TV only tells of changes. */
@Composable
private fun TvTime(playing: TvControl.Playing, control: TvControl) {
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
    // It comes in a moment, and nothing should move then.
    if (durationMs <= 0) return Spacer(Modifier.height(LineHeight))
    val shownMs = soughtMs ?: positionMs
    LeftToRight {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(formatTime(shownMs), style = MaterialTheme.typography.labelMedium)
            Line(
                shownMs.toFloat() / durationMs, stringResource(R.string.playback_position), formatTime(shownMs), Modifier.weight(1f),
                color = MaterialTheme.colorScheme.primary,
                onChange = { soughtMs = (it * durationMs).toLong() },
                onDone = {
                    soughtMs?.let {
                        control.seekTo(it)
                        positionMs = it
                    }
                    soughtMs = null
                },
            )
            Text(formatTime(durationMs), style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** A line to set something from 0 to 1 by. */
@Composable
private fun Line(
    value: Float, description: String, told: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface,
    thickness: Dp = 5.dp, onDone: () -> Unit = {}, onChange: (Float) -> Unit,
) {
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    Canvas(
        modifier.height(LineHeight)
            .semantics {
                contentDescription = description
                stateDescription = told
                progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(0f, 1f), 0f..1f)
                setProgress { change(it.coerceIn(0f, 1f)); done(); true }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var last = down
                    do {
                        last.consume()
                        change((last.position.x / size.width).coerceIn(0f, 1f))
                        last = awaitPointerEvent().changes.find { it.id == down.id }?.takeIf { it.pressed } ?: break
                    } while (true)
                    done()
                }
            },
    ) {
        val thick = thickness.toPx()
        val round = CornerRadius(thick / 2)
        val top = Offset(0f, center.y - thick / 2)
        val at = size.width * value.coerceIn(0f, 1f)
        drawRoundRect(track, top, Size(size.width, thick), round)
        drawRoundRect(color, top, Size(at, thick), round)
        drawCircle(color, thick * 1.5f, Offset(at.coerceIn(thick * 1.5f, size.width - thick * 1.5f), center.y))
    }
}

@Composable
private fun Pad(state: TvControl.State, control: TvControl, onSheet: (RemoteSheet) -> Unit, modifier: Modifier) {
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
        onTap = { if (moves) control.press(TvKey.Select) else control.playPause() },
        modifier.heightIn(min = 120.dp),
    ) {
        Text(
            stringResource(if (moves) R.string.tv_pad_hint else R.string.tv_pad_player_hint), color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
        )
        // Not under the finger.
        if (!moves && state.canLinkFull) GlassPill({ onSheet(RemoteSheet.Full) }, Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp)) {
            Text(stringResource(R.string.tv_full))
        }
    }
}

@Composable
private fun ColumnScope.Buttons(state: TvControl.State, control: TvControl, onSheet: (RemoteSheet) -> Unit) {
    val isFull = state.full != null
    val isThere = state.connection == TvControl.Connection.There
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
        Key(Icons.AutoMirrored.Filled.ArrowBack, R.string.back, isEnabled = state.takesArrows || !isFull) {
            if (state.takesArrows) control.press(TvKey.Back) else onSheet(RemoteSheet.Full)
        }
        Key(Icons.Default.Home, R.string.tv_home) { if (isFull) control.press(TvKey.Home) else onSheet(RemoteSheet.Full) }
        Key(ImageVector.vectorResource(R.drawable.ic_keyboard), R.string.tv_keyboard) { onSheet(state.orFull(RemoteSheet.Keyboard)) }
        // Not every TV has someone to listen.
        if (state.full?.takesVoice != false) Key(ImageVector.vectorResource(R.drawable.ic_mic), R.string.tv_voice) { onSheet(state.orFull(RemoteSheet.Voice)) }
    }
    // Which way time goes doesn't depend on the language.
    LeftToRight {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
            Key(ImageVector.vectorResource(Media3R.drawable.media3_icon_previous), R.string.previous_video, isEnabled = isThere && state.hasPrevious, onClick = control::previous)
            Key(ImageVector.vectorResource(Media3R.drawable.media3_icon_skip_back_10), R.string.tv_back_10, isEnabled = state.playing != null) { control.seekBy(-SEEK_MS) }
            val isPlaying = state.playing?.progress?.state.let { it == TvProgress.State.Playing || it == TvProgress.State.Loading }
            GlassButtonSurface(control::playPause, Modifier.size(72.dp), enabled = state.playing != null || isFull, touch = Touch.Key) {
                AnimatedContent(isPlaying, label = "play") {
                    Icon(
                        ImageVector.vectorResource(if (it) Media3R.drawable.media3_icon_pause else Media3R.drawable.media3_icon_play),
                        stringResource(if (it) R.string.pause else R.string.play), Modifier.size(38.dp),
                    )
                }
            }
            Key(ImageVector.vectorResource(Media3R.drawable.media3_icon_skip_forward_10), R.string.tv_forward_10, isEnabled = state.playing != null) { control.seekBy(SEEK_MS) }
            Key(ImageVector.vectorResource(Media3R.drawable.media3_icon_next), R.string.next_video, isEnabled = isThere && state.hasNext, onClick = control::next)
        }
    }
}

@Composable
private fun Volume(state: TvControl.State, control: TvControl) = GlassSurface(Modifier.fillMaxWidth(), shape = CircleShape) {
    LeftToRight {
        Row(Modifier.padding(start = 4.dp, end = 20.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            val isSilent = state.isMuted || state.volume == 0f
            GlassPill(control::toggleMute, look = PillLook.Flat, color = Color.Transparent, sidePadding = 12.dp, touch = Touch.Key) {
                Icon(
                    ImageVector.vectorResource(if (isSilent) Media3R.drawable.media3_icon_volume_off else Media3R.drawable.media3_icon_volume_up),
                    stringResource(if (isSilent) R.string.tv_unmute else R.string.tv_mute), Modifier.size(24.dp),
                )
            }
            var chosen by remember { mutableStateOf<Float?>(null) }
            val volume = chosen ?: state.volume
            val percent = volume?.let { (it * 100).roundToInt().toString() }
            // The TV may not have told it yet.
            Line(volume ?: 0f, stringResource(R.string.tv_volume), percent?.let { "$it%" }.orEmpty(), Modifier.weight(1f), onDone = {
                chosen?.let(control::setVolume)
                chosen = null
            }) { chosen = it }
            Text(percent.orEmpty(), Modifier.width(32.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun Key(icon: ImageVector, text: Int, isEnabled: Boolean = true, onClick: () -> Unit) =
    GlassIconButton(icon, stringResource(text), onClick, size = 54.dp, iconSize = 26.dp, enabled = isEnabled, touch = Touch.Key)

private val LineHeight = 36.dp
private const val SEEK_MS = 10_000L
private val PowerRed = Color(0xFFFF453A)
