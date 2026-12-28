package io.github.youtopia.ui.shorts

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.min
import androidx.compose.ui.util.lerp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.rememberPresentationState
import androidx.media3.ui.compose.state.rememberProgressStateWithTickInterval
import coil3.compose.AsyncImage
import io.github.youtopia.R
import io.github.youtopia.data.AppError
import io.github.youtopia.data.Mark
import io.github.youtopia.data.QrCode
import io.github.youtopia.data.SkipSegment
import io.github.youtopia.data.Video
import io.github.youtopia.data.VideoDetails
import io.github.youtopia.downloads.VideoDownload
import io.github.youtopia.ui.glass.glassContent
import io.github.youtopia.ui.touch.felt
import io.github.youtopia.ui.video.LocalTextLinks
import io.github.youtopia.ui.video.OverPicture
import io.github.youtopia.ui.video.PictureSurface
import io.github.youtopia.ui.video.PlayerError
import io.github.youtopia.ui.video.PlayerUiState
import io.github.youtopia.ui.video.QrButton
import io.github.youtopia.ui.video.SeekBar
import io.github.youtopia.ui.video.Seeking
import io.github.youtopia.ui.video.StillPicture
import io.github.youtopia.ui.video.TextLinks
import io.github.youtopia.ui.video.formatTime
import io.github.youtopia.ui.video.linkedText
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.delay

/**
 * How a Short is shown.
 *
 * @property isAlone nothing is over the picture, as in a small window
 * @property isClear nor is there now, since the user wants to see only the picture. The seek bar stays.
 * @property isDrawn see [PictureSurface]
 * @property commentsShare how much of the window the comments take, as they come and go: the picture makes room for them
 */
class ShortLook(val isAlone: Boolean, val isClear: Boolean, val isDrawn: Boolean, val commentsShare: Float)

/**
 * One Short with all that belongs to it, which comes and goes along with its picture.
 *
 * @param isOpen whether it's the player's
 * @param isLoaded whether the player shows this one by now
 * @param details null until loaded
 * @param still where to take the frame of the open one from
 * @param codes in the frame it stands at
 * @param onAttached see [PictureSurface]
 */
@OptIn(UnstableApi::class)
@Composable
fun ShortPage(
    short: Video,
    isOpen: Boolean,
    isLoaded: Boolean,
    player: Player?,
    state: PlayerUiState?,
    error: AppError?,
    report: String?,
    segments: List<SkipSegment>,
    details: VideoDetails?,
    marks: Map<Mark, Boolean>,
    download: VideoDownload?,
    look: ShortLook,
    actions: ShortActions,
    links: TextLinks,
    still: StillPicture,
    codes: List<QrCode>,
    onCodes: () -> Unit,
    onShowAll: () -> Unit,
    onSeeking: (Boolean) -> Unit,
    onRetry: () -> Unit,
    onSignIn: (() -> Unit)?,
    onAttached: () -> Unit,
    onBounds: (Rect) -> Unit,
) {
    val touch = remember { ShortTouch() }
    val pull = remember { ChannelPull() }
    /** Where the finger is on the seek bar, null when it isn't. */
    var seekingTo by remember { mutableStateOf<Long?>(null) }
    val isSeeking = seekingTo != null
    var isExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(isOpen) { if (!isOpen) isExpanded = false }
    val isLiked = marks[Mark.VideoLike(short.id)] ?: (details?.isLiked == true)
    val isPlaying = isOpen && state?.isPlaying == true
    val navigation = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    BoxWithConstraints(
        Modifier.fillMaxSize()
            .pullChannel(pull, isEnabled = isOpen && !look.isAlone && details?.channel != null, actions.openChannel)
            .then(
                if (player == null || !isOpen) Modifier else Modifier.playByTouch(
                    player, isPlaying, touch,
                    // Until it's known whether it's liked there's nothing to change. A second time it stays liked.
                    onLike = { if (details != null && !isLiked) actions.like(true) },
                    onMenu = actions.openMenu,
                ),
            ),
    ) {
        // The seek bar lies on the picture's lower edge, half over it.
        val whole = if (look.isAlone) maxHeight else maxHeight - navigation - SeekHeight / 2
        val top = status * min(1f, look.commentsShare * 2)
        val height = lerp(whole, (maxHeight * 0.3f - status).coerceAtLeast(1.dp), look.commentsShare)
        // In a wide window it's as high as the window.
        val width = min(maxWidth, whole * 9 / 16)
        val area = Modifier.align(Alignment.TopCenter).offset(y = top).height(height)

        Picture(
            short, isOpen, isLoaded, player, look, still,
            Size(width.value, height.value),
            onAttached,
            area.fillMaxWidth().onGloballyPositioned { if (isOpen) onBounds(it.boundsInWindow()) },
        )
        Box(area.width(width), Alignment.Center) {
            if (isOpen && error != null) PlayerError(error, report, onRetry, onSignIn)
            else Paused(isShown = isOpen && isLoaded && state != null && !state.isPlaying && !state.isBuffering && !isSeeking)
        }
        if (look.isAlone) return@BoxWithConstraints

        Hearts(touch, isShown = isLiked)
        PulledChannel(pull, details?.channel?.avatarUrl)

        AnimatedVisibility(
            visible = !look.isClear && !isSeeking && !touch.isFast && look.commentsShare < 0.1f,
            modifier = Modifier.align(Alignment.TopCenter).height(whole).fillMaxWidth(),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val beside = (maxWidth - width) / 2
                val areButtonsBeside = beside >= ShortButtonsWidth + 16.dp
                Box(Modifier.align(Alignment.BottomCenter).width(width).height(maxHeight * 0.45f).background(Shade))
                if (isExpanded) Box(Modifier.align(Alignment.Center).width(width).height(maxHeight).background(Color.Black.copy(alpha = 0.45f)))
                Box(Modifier.align(Alignment.TopCenter).width(width).height(status + 32.dp).background(TopShade))
                CompositionLocalProvider(LocalTextLinks provides links) {
                    About(
                        short, details, isExpanded,
                        onExpand = { isExpanded = it },
                        onChannel = actions.openChannel,
                        maxTextHeight = maxHeight * 0.5f,
                        Modifier.align(Alignment.BottomStart)
                            .padding(start = beside + 12.dp, end = beside + if (areButtonsBeside) 12.dp else ShortButtonsWidth + 16.dp, bottom = 20.dp),
                    )
                }
                ShortButtons(
                    details, marks, isLiked, download.takeIf { isOpen }, actions,
                    room = maxHeight - status - 72.dp,
                    Modifier.align(Alignment.BottomEnd)
                        .padding(end = if (areButtonsBeside) beside - ShortButtonsWidth - 8.dp else 4.dp, bottom = 20.dp),
                )
            }
        }

        // Between the button that leads back and the edge.
        if (isOpen && codes.isNotEmpty() && !isSeeking && look.commentsShare == 0f) {
            QrButton(codes, onCodes, Modifier.align(Alignment.TopCenter).padding(top = status + 16.dp).widthIn(max = maxWidth - 128.dp))
        }

        AnimatedVisibility(touch.isFast, Modifier.align(Alignment.TopCenter).padding(top = status + 16.dp), fadeIn(), exit = fadeOut()) {
            Text(
                stringResource(R.string.double_speed),
                Modifier.background(Color.Black.copy(alpha = 0.5f), CircleShape).padding(horizontal = 14.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
            )
        }
        if (look.isClear) Box(
            Modifier.align(Alignment.TopCenter).offset(y = whole - 64.dp).width(width).height(48.dp).padding(end = 8.dp),
            Alignment.CenterEnd,
        ) {
            val description = stringResource(R.string.show_all)
            RoundButton(description, onShowAll) { ShadedIcon(ImageVector.vectorResource(R.drawable.ic_visibility), size = 26.dp) }
        }

        if (look.commentsShare < 0.1f) Box(Modifier.align(Alignment.TopCenter).offset(y = whole - SeekHeight / 2).width(width).height(SeekHeight)) {
            when {
                !isOpen || player == null || error != null -> {}
                isLoaded && state?.isBuffering == false -> Progress(player, segments, isPlaying) {
                    seekingTo = it
                    onSeeking(it != null)
                }
                else -> LoadingLine()
            }
        }
        seekingTo?.let { SeekTime(it, player?.duration ?: 0, Modifier.align(Alignment.TopCenter).offset(y = whole - 96.dp)) }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun Picture(
    short: Video,
    isOpen: Boolean,
    isLoaded: Boolean,
    player: Player?,
    look: ShortLook,
    still: StillPicture,
    /** What the picture is to fill, in dp. */
    room: Size,
    onAttached: () -> Unit,
    modifier: Modifier,
) {
    val scale = remember(look.isAlone, look.commentsShare) { FillingScale(if (look.isAlone) 0f else MAX_CUT * (1 - look.commentsShare)) }
    // Of this Short, rather than of the one before or after it.
    var size by remember { mutableStateOf<Size?>(null) }
    var hasFrame by remember { mutableStateOf(false) }
    Box(modifier, Alignment.Center) {
        // The next one gets its place ready as it comes into sight, and the one before keeps its last frame till it's gone.
        if (player != null && (isOpen || look.isDrawn)) {
            val presentation = rememberPresentationState(player)
            val isThere = isOpen && isLoaded && !presentation.coverSurface
            val playing = presentation.videoSizeDp
            LaunchedEffect(isOpen, isThere, playing) {
                if (isThere) size = playing ?: size
                if (isOpen) hasFrame = isThere
            }
            val shown = (if (isThere) playing else size)?.takeIf { it.width > 0 && it.height > 0 }
            val factor = shown?.let { scale.computeScaleFactor(it, room) }
            PictureSurface(
                player, look.isDrawn,
                if (shown != null && factor != null) Modifier.requiredSize((shown.width * factor.scaleX).dp, (shown.height * factor.scaleY).dp)
                else Modifier.fillMaxSize(),
                isActive = isOpen,
                still = still,
                onAttached = onAttached,
            )
        } else {
            LaunchedEffect(Unit) { hasFrame = false }
        }
        if (!hasFrame) AsyncImage(
            model = short.thumbnailUrl,
            contentDescription = null,
            modifier = Modifier.width(room.width.dp).height(room.height.dp).glassContent().background(Color.Black),
            contentScale = scale,
        )
    }
}

/**
 * Fills the room as far as it hides no more than [maxCut] of the picture: phones are a little taller than Shorts. One of
 * quite another shape is shown whole.
 */
internal class FillingScale(private val maxCut: Float) : ContentScale {
    override fun computeScaleFactor(srcSize: Size, dstSize: Size): ScaleFactor {
        val byWidth = dstSize.width / srcSize.width
        val byHeight = dstSize.height / srcSize.height
        val whole = min(byWidth, byHeight)
        val full = max(byWidth, byHeight)
        val scale = if (full > whole * OTHER_SHAPE) whole else min(full, whole / (1 - maxCut))
        return ScaleFactor(scale, scale)
    }

    private companion object {
        const val OTHER_SHAPE = 1.4f
    }
}

@Composable
private fun Paused(isShown: Boolean) = AnimatedVisibility(isShown, enter = fadeIn() + scaleIn(initialScale = 1.6f), exit = fadeOut() + scaleOut(targetScale = 1.6f)) {
    // The whole picture is the button.
    ShadedIcon(Icons.Default.PlayArrow, tint = Color.White.copy(alpha = 0.75f), size = 88.dp)
}

/** Whose it is and what it's called. A tap shows all that's written about it. */
@Composable
private fun About(
    short: Video,
    details: VideoDetails?,
    isExpanded: Boolean,
    onExpand: (Boolean) -> Unit,
    onChannel: () -> Unit,
    maxTextHeight: Dp,
    modifier: Modifier,
) = Column(modifier, Arrangement.spacedBy(4.dp)) {
    val author = details?.channel?.name ?: short.author
    if (author != null) Text(
        author,
        Modifier.clip(CircleShape)
            .clickable(enabled = details?.channel != null, onClickLabel = stringResource(R.string.open_channel), role = Role.Button, onClick = onChannel.felt())
            .padding(vertical = 6.dp),
        style = MaterialTheme.typography.titleMedium.merge(OverPicture).copy(fontWeight = FontWeight.Bold),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    var isCut by remember(short.title) { mutableStateOf(false) }
    val hasMore = isCut || details?.description != null || details?.video?.subtitle != null
    val expand = { onExpand(!isExpanded) }
    Column(
        Modifier
            .clickable(
                interactionSource = null, indication = null, enabled = hasMore || isExpanded,
                onClickLabel = stringResource(if (isExpanded) R.string.less_text else R.string.more_text), onClick = expand.felt(),
            )
            .then(if (isExpanded) Modifier.heightIn(max = maxTextHeight).verticalScroll(rememberScrollState()) else Modifier),
        Arrangement.spacedBy(4.dp),
    ) {
        val body = MaterialTheme.typography.bodyLarge.merge(OverPicture).copy(textAlign = TextAlign.Start)
        Text(
            linkedText(short.title),
            style = body,
            maxLines = if (isExpanded) Int.MAX_VALUE else 2,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!isExpanded) isCut = it.hasVisualOverflow },
        )
        if (isExpanded) {
            // The author is above it.
            details?.video?.subtitle?.let { Text(it.removePrefix("$author • "), style = body, color = Color.White.copy(alpha = 0.75f)) }
            details?.description?.takeIf { it.trim() != short.title.trim() }?.let { Text(linkedText(it), style = body) }
        }
        if (hasMore || isExpanded) Text(
            stringResource(if (isExpanded) R.string.less_text else R.string.more_text),
            Modifier.padding(bottom = 2.dp),
            style = MaterialTheme.typography.labelLarge.merge(OverPicture).copy(fontWeight = FontWeight.Bold),
        )
    }
}

/** A thin line that grows under the finger. */
@OptIn(UnstableApi::class)
@Composable
private fun Progress(player: Player, segments: List<SkipSegment>, isPlaying: Boolean, onSeeking: (Long?) -> Unit) {
    val progress = rememberProgressStateWithTickInterval(player, tickIntervalMs = 250)
    val seeking = remember(player) { Seeking(player) }
    val growth by animateFloatAsState(if (seeking.isActive) 1f else if (isPlaying) 0f else 0.4f)
    SeekBar(
        positionMs = if (seeking.isActive) seeking.positionMs else progress.currentPositionMs,
        bufferedMs = 0,
        durationMs = progress.durationMs.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0,
        isPlaying = isPlaying,
        segments = segments,
        chapters = emptyList(),
        frameRowMsPerPx = null,
        onSeeking = { to, isPrecise ->
            seeking.onBar(to, isPrecise, hasFrames = false)
            onSeeking(to)
        },
        onSeek = {
            seeking.onBarEnd()
            onSeeking(null)
        },
        modifier = Modifier.fillMaxSize(),
        thickness = lerp(2.dp, 8.dp, growth),
        knob = lerp(0.dp, 8.dp, growth),
        color = Color.White.copy(alpha = lerp(0.75f, 1f, growth)),
    )
}

/** Large, since the finger covers the bar. */
@Composable
private fun SeekTime(positionMs: Long, durationMs: Long, modifier: Modifier) = Text(
    "${formatTime(positionMs)}  /  ${formatTime(durationMs.coerceAtLeast(0))}",
    modifier,
    style = MaterialTheme.typography.headlineMedium.merge(OverPicture).copy(fontWeight = FontWeight.Bold, textDirection = TextDirection.Ltr),
)

/** Runs from the middle to the edges. Not at once: most Shorts begin before one would see it. */
@Composable
private fun LoadingLine() {
    var isShown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(LOADING_AFTER_MS)
        isShown = true
    }
    if (!isShown) return
    val progress by rememberInfiniteTransition().animateFloat(0.05f, 1f, infiniteRepeatable(tween(700), RepeatMode.Restart))
    Canvas(Modifier.fillMaxSize()) {
        val length = size.width * progress
        val thick = 2.dp.toPx()
        drawRoundRect(
            Color.White.copy(alpha = 1 - progress * 0.8f),
            Offset((size.width - length) / 2, center.y - thick / 2), Size(length, thick), CornerRadius(thick / 2),
        )
    }
}

/** Keeps the texts readable where they are over the picture. */
private val Shade = Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f))
private val TopShade = Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.4f), 1f to Color.Transparent)

/** To the touch: the line itself is thin. */
private val SeekHeight = 28.dp
private const val LOADING_AFTER_MS = 400L

/** How much of a Short's width a taller screen may hide. */
private const val MAX_CUT = 0.15f
