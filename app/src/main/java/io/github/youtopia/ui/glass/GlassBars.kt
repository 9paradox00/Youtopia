package io.github.youtopia.ui.glass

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
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt

/** Height of a bar's glass, without the system bars. */
val GlassBarHeight = 48.dp
private val BarPadding = 8.dp
private val ItemPadding = 6.dp
private val BottomItemSize = DpSize(92.dp, 52.dp)
private val SideItemSize = DpSize(76.dp, 60.dp)

/** Where the floating navigation is. */
enum class NavigationPlace { None, Bottom, Side }

/** The system bars and the camera cutout at the sides, when the phone is held sideways. */
val sideInsets: WindowInsets
    @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal)

/** Room the content leaves around for the floating bars, so nothing ends up under them for good. */
@Composable
fun glassBarsPadding(navigation: NavigationPlace = NavigationPlace.None): PaddingValues {
    val direction = LocalLayoutDirection.current
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val sides = sideInsets.asPaddingValues()
    return PaddingValues(
        start = sides.calculateStartPadding(direction) +
            if (navigation == NavigationPlace.Side) SideItemSize.width + ItemPadding * 2 + BarPadding else 0.dp,
        top = top + GlassBarHeight + BarPadding * 2,
        end = sides.calculateEndPadding(direction),
        bottom = bottom + if (navigation == NavigationPlace.Bottom) {
            BottomItemSize.height + ItemPadding * 2 + BarPadding * 3
        } else {
            BarPadding
        },
    )
}

/** A bar that slides away while the content goes down and comes back as soon as it goes up. */
@Stable
class HidingBarState {
    internal var height by mutableFloatStateOf(0f)

    /** From 0, shown, down to minus the height, hidden. */
    var offset by mutableFloatStateOf(0f)
        private set

    internal val isHidden by derivedStateOf { height > 0 && offset <= -height }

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
            // The glass would go on following the content even where it can't be seen.
            .drawWithContent { if (state?.isHidden != true) drawContent() }
            .statusBarsPadding()
            .windowInsetsPadding(sideInsets)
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
    val tint = backdropColor.copy(alpha = 0.55f)
    val style = remember(tint) {
        HazeBlurStyle {
            blurRadius(16.dp)
            colorEffects(listOf(HazeColorEffect.tint(tint)))
            progressive(HazeProgressive.verticalGradient(startIntensity = 1f, endIntensity = 0f))
        }
    }
    val plain = Brush.verticalGradient(0.6f to backdropColor, 1f to Color.Transparent)
    Box(
        modifier.fillMaxWidth().height(height).then(
            if (LocalPlainPanels.current) {
                Modifier.background(plain)
            } else {
                Modifier.hazeBlur(HazeInput.Backdrop(LocalHazeState.current), style).coverWith(LocalGlassCover.current)
            },
        ),
    )
}

class GlassNavigationItem(val label: String, val icon: ImageVector, val onClick: () -> Unit)

/**
 * A capsule of glass floating over the bottom of the content, or over its side in a wide window. The selected item sits
 * on a tinted capsule of its own, which slides from one item to another.
 */
@Composable
fun GlassNavigationBar(
    items: List<GlassNavigationItem>,
    selected: Int,
    place: NavigationPlace,
    modifier: Modifier = Modifier,
) {
    val isAtSide = place == NavigationPlace.Side
    val itemSize = if (isAtSide) SideItemSize else {
        // Four of them may not fit into a narrow phone.
        val window = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
        BottomItemSize.copy(width = minOf(BottomItemSize.width, (window - ItemPadding * 2 - BarPadding * 2) / items.size))
    }
    val itemShape = if (isAtSide) panelShape(24.dp) else CircleShape
    val indicator by animateFloatAsState(
        targetValue = selected.toFloat(),
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "indicator",
    )
    val forward = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    GlassSurface(
        modifier = modifier
            .windowInsetsPadding(sideInsets)
            .navigationBarsPadding()
            // Five of them would reach the bar at the top of a phone turned sideways.
            .padding(if (isAtSide) PaddingValues(start = BarPadding, top = if (items.size > 4) GlassBarHeight else 0.dp) else PaddingValues(bottom = BarPadding * 2)),
        shape = if (isAtSide) panelShape(30.dp) else CircleShape,
        style = denseGlass(),
    ) {
        Box(
            Modifier
                .padding(ItemPadding)
                .size(itemSize)
                .graphicsLayer {
                    if (isAtSide) translationY = indicator * size.height else translationX = indicator * size.width * forward
                }
                // On a coloured bar the container's own colour would hardly be seen.
                .background(if (isDark) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f) else chosenColor.copy(alpha = 0.2f), itemShape),
        )
        val content = @Composable {
            items.forEachIndexed { index, item ->
                NavigationItem(item, index == selected, Modifier.size(itemSize).clip(itemShape))
            }
        }
        if (isAtSide) Column(Modifier.padding(ItemPadding)) { content() } else Row(Modifier.padding(ItemPadding)) { content() }
    }
}

@Composable
private fun NavigationItem(item: GlassNavigationItem, isSelected: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val color = if (!isSelected) colors.onSurfaceVariant else if (isDark) colors.onSecondaryContainer else colors.onSurface
    Column(
        modifier = modifier
            .clickable(role = Role.Tab, onClick = item.onClick.felt(Touch.Choice))
            .semantics { selected = isSelected },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(item.icon, contentDescription = null, Modifier.size(24.dp), tint = color)
        val style = MaterialTheme.typography.labelSmall
        Text(
            text = item.label,
            // That's how far the round ends reach in where it stands.
            modifier = Modifier.padding(horizontal = 6.dp),
            color = color,
            // The capsule doesn't grow with the font size.
            autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = style.fontSize),
            maxLines = 1,
            style = style,
        )
    }
}
