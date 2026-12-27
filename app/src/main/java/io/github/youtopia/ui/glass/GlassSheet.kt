package io.github.youtopia.ui.glass

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import io.github.youtopia.R
import kotlinx.coroutines.flow.collectLatest

/**
 * A sheet of glass that floats up from the bottom, over a dimmed screen. It's drawn in the screen's own window, so it
 * refracts what's under it. Back, a tap beside it or a swipe down closes it.
 *
 * @param isWide whether it's as wide as the window, rather than no wider than is good for reading. What's in it has to
 * keep out of a camera's cutout at the sides by itself.
 */
@Composable
fun BoxScope.GlassSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isWide: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(enabled = visible, onBack = onDismiss)

    val close = stringResource(R.string.close)
    AnimatedVisibility(visible, Modifier.matchParentSize(), enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
                .semantics { contentDescription = close },
        )
    }

    val drag = rememberSheetDrag(onDismiss)
    LaunchedEffect(visible) { if (visible) drag.offset = 0f }

    AnimatedVisibility(
        visible = visible,
        modifier = modifier.align(Alignment.BottomCenter).takesBottom(visible),
        // It rises by itself below, the way the finger moves it.
        enter = EnterTransition.None,
        exit = slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { it },
    ) {
        val below = rememberRise()
        GlassSurface(
            modifier = Modifier
                .statusBarsPadding()
                .navigationBarsPadding()
                .windowInsetsPadding(if (isWide) WindowInsets.displayCutout.only(WindowInsetsSides.Vertical) else WindowInsets.displayCutout)
                .padding(8.dp)
                .widthIn(max = if (isWide) Dp.Unspecified else 640.dp)
                .fillMaxWidth()
                .dragDown(drag, below),
            shape = panelShape(36.dp),
            style = sheetGlass(),
        ) {
            Column {
                SheetHandle(Modifier.align(Alignment.CenterHorizontally))
                content()
            }
        }
    }
}

@Composable
fun SheetHandle(modifier: Modifier = Modifier) = Box(
    modifier
        .padding(top = 10.dp, bottom = 6.dp)
        .size(width = 36.dp, height = 5.dp)
        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), CircleShape),
)

/** Glass in a sheet's rows: a little lighter, so that groups stand out from the sheet. On a white one they're coloured. */
@Composable
fun GlassGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .onSheet(panelShape(24.dp), dark = MaterialTheme.colorScheme.surfaceBright.copy(alpha = 0.35f)),
        content = content,
    )
}

/** What's set apart on a sheet: by an even colour, or as coloured glass in the light theme. */
@Composable
fun Modifier.onSheet(shape: Shape, dark: Color): Modifier =
    if (isDark) background(dark, shape) else stained(shape, LocalStain.current, isKey = false)

/**
 * Follows the finger down, also once the sheet's content has scrolled to its top, and closes the sheet if it went far
 * enough or fast enough.
 */
@Stable
class SheetDrag(
    private val closeDistance: Float,
    private val onDismiss: State<() -> Unit>,
) : NestedScrollConnection {
    var offset by mutableFloatStateOf(0f)

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (available.y >= 0 || offset <= 0) return Offset.Zero
        val used = maxOf(available.y, -offset)
        offset += used
        return Offset(0f, used)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (available.y <= 0 || source != NestedScrollSource.UserInput) return Offset.Zero
        offset += available.y
        return Offset(0f, available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (offset <= 0) return Velocity.Zero
        settle(available.y)
        return available
    }

    suspend fun settle(velocity: Float) {
        if (offset > closeDistance || velocity > CLOSE_VELOCITY) {
            onDismiss.value()
        } else {
            animate(offset, 0f) { value, _ -> offset = value }
        }
    }

    private companion object {
        const val CLOSE_VELOCITY = 2_000f
    }
}

/**
 * For a sheet that [AnimatedVisibility] shows with no enter transition: how far below its place it still is, in pixels,
 * as it rises from under the window. Its layer moves rather than its placement, as under the finger: Haze misses some
 * placements of a sliding sheet and would leave part of the glass unblurred until it's moved again.
 */
@Composable
fun rememberRise(): () -> Float {
    val rise = remember { Animatable(1f) }
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(Unit) { rise.animateTo(0f, spec) }
    val windowHeight = LocalWindowInfo.current.containerSize.height
    return { rise.value * windowHeight }
}

/**
 * Lets [drag] move the sheet, from its content as well.
 *
 * @param below how far below its place the sheet is besides, in pixels
 */
@Composable
fun Modifier.dragDown(drag: SheetDrag, below: () -> Float = { 0f }): Modifier {
    val currentBelow by rememberUpdatedState(below)
    // What a move uncovers only gets its glass with the next one. If the last of them was a leap, as on a busy phone,
    // all that it uncovered would stay without glass, so there's always one more, too small to be seen.
    var last by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(drag) {
        snapshotFlow { drag.offset + currentBelow() }.collectLatest {
            last = LAST_MOVE
            repeat(2) { withFrameNanos {} }
            last = 0f
        }
    }
    return graphicsLayer { translationY = drag.offset + currentBelow() + last }
        .nestedScroll(drag)
        .draggable(
            state = rememberDraggableState { drag.offset = (drag.offset + it).coerceAtLeast(0f) },
            orientation = Orientation.Vertical,
            onDragStopped = { drag.settle(it) },
        )
}

/** In pixels. */
private const val LAST_MOVE = 0.01f

@Composable
fun rememberSheetDrag(onDismiss: () -> Unit): SheetDrag {
    val dismiss = rememberUpdatedState(onDismiss)
    val closeDistance = with(LocalDensity.current) { 120.dp.toPx() }
    return remember(closeDistance) { SheetDrag(closeDistance, dismiss) }
}
