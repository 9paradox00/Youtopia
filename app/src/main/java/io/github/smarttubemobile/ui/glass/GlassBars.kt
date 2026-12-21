package io.github.smarttubemobile.ui.glass

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur

/** Height of a bar's glass, without the system bars. */
val GlassBarHeight = 48.dp
private val BarPadding = 8.dp
private val NavigationBarHeight = 64.dp

/** Room the content leaves at its top and bottom for the floating bars, so nothing ends up under them for good. */
@Composable
fun glassBarsPadding(top: Boolean = true, bottom: Boolean = true): PaddingValues {
    val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navigation = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return PaddingValues(
        top = if (top) status + GlassBarHeight + BarPadding * 2 else status,
        bottom = if (bottom) navigation + NavigationBarHeight + BarPadding * 3 else navigation + BarPadding,
    )
}

/** A bar that slides away while the content goes down and comes back as soon as it goes up. */
@Stable
class HidingBarState {
    internal var height by mutableFloatStateOf(0f)

    /** From 0, shown, down to minus the height, hidden. */
    var offset by mutableFloatStateOf(0f)
        private set

    val nestedScrollConnection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            offset = (offset + available.y).coerceIn(-height, 0f)
            return Offset.Zero
        }

        /** Never stops halfway, over the clock. */
        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            val target = if (offset < -height / 2) -height else 0f
            if (offset != target) animate(offset, target) { value, _ -> offset = value }
            return Velocity.Zero
        }
    }

    fun show() {
        offset = 0f
    }
}

@Composable
fun rememberHidingBarState(): HidingBarState = remember { HidingBarState() }

/** Pieces of glass floating in a row over the top of the content. */
@Composable
fun GlassBar(modifier: Modifier = Modifier, state: HidingBarState? = null, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { state?.height = it.height.toFloat() }
            .graphicsLayer {
                val offset = state?.offset ?: 0f
                translationY = offset
                alpha = if (size.height > 0) 1f + offset / size.height else 1f
            }
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = BarPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** A bar with the [title] in a capsule of its own, and the [actions] to the right. */
@Composable
fun GlassTopBar(
    title: String?,
    modifier: Modifier = Modifier,
    state: HidingBarState? = null,
    navigation: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    GlassBar(modifier, state) {
        navigation?.invoke()
        if (title != null) {
            GlassSurface(Modifier.height(GlassBarHeight), shape = CircleShape, contentAlignment = Alignment.Center) {
                Text(
                    text = title,
                    modifier = Modifier.padding(horizontal = 20.dp),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        actions()
    }
}

/**
 * The status bar's icons stay readable over the content: what scrolls under them is blurred, more so at the top.
 */
@Composable
fun StatusBarBlur(modifier: Modifier = Modifier) {
    val height = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 16.dp
    val tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
    val style = remember(tint) {
        HazeBlurStyle {
            blurRadius(16.dp)
            colorEffects(listOf(HazeColorEffect.tint(tint)))
            progressive(HazeProgressive.verticalGradient(startIntensity = 1f, endIntensity = 0f))
        }
    }
    val plain = Brush.verticalGradient(0.6f to MaterialTheme.colorScheme.surface, 1f to Color.Transparent)
    Box(
        modifier.fillMaxWidth().height(height).then(
            if (LocalPlainPanels.current) {
                Modifier.background(plain)
            } else {
                Modifier.hazeBlur(HazeInput.Backdrop(LocalHazeState.current), style)
            },
        ),
    )
}

class GlassNavigationItem(val label: String, val icon: ImageVector, val onClick: () -> Unit)

/**
 * A capsule of glass floating over the bottom of the content. The selected item sits on a tinted capsule of its
 * own, which slides from one item to another.
 */
@Composable
fun GlassNavigationBar(
    items: List<GlassNavigationItem>,
    selected: Int,
    modifier: Modifier = Modifier,
    itemWidth: Dp = 104.dp,
) {
    val indicator by animateFloatAsState(
        targetValue = selected.toFloat(),
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "indicator",
    )
    GlassSurface(
        modifier = modifier
            .navigationBarsPadding()
            .padding(bottom = BarPadding * 2)
            .height(NavigationBarHeight),
        shape = CircleShape,
        style = denseGlass(),
    ) {
        Box(
            Modifier
                .padding(6.dp)
                .width(itemWidth)
                .height(NavigationBarHeight - 12.dp)
                .graphicsLayer { translationX = indicator * itemWidth.toPx() }
                .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f), CircleShape),
        )
        Row(Modifier.padding(6.dp)) {
            items.forEachIndexed { index, item ->
                val isSelected = index == selected
                val color = if (isSelected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                Box(
                    modifier = Modifier
                        .width(itemWidth)
                        .height(NavigationBarHeight - 12.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Tab, onClick = item.onClick)
                        .semantics { this.selected = isSelected },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(item.icon, contentDescription = null, Modifier.size(24.dp), tint = color)
                        Text(item.label, color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}
