package io.github.youtopia.ui.glass

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.LocalHazePerformanceMode
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.GlassStyleScope
import dev.chrisbanes.haze.glass.hazeGlass
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt


/*
 * Glass floats over the content and refracts it. What's under the glass of a screen is drawn into its sources:
 * the background at the bottom, the scrolling content over it. Glass inside the content only sees the background.
 */

/** The sources of the screen being shown. */
val LocalHazeState = staticCompositionLocalOf<HazeState> { error("No GlassScreen around") }

private const val BACKGROUND_LAYER = 0f
private const val CONTENT_LAYER = 1f

object GlassStyles {
    /** Diffuses what's behind it: for text and controls over anything. */
    val Regular: GlassStyle = GlassStyle.regular.then { noDetail() }

    /** Keeps what's behind it visible, but dark enough for white icons on any picture: for controls over a video. */
    val Clear: GlassStyle = GlassStyle.clear.then {
        tint(Color.Black.copy(alpha = 0.4f))
        noDetail()
    }

    internal val OutlinedOnDark: GlassStyle = Regular.then { edgeOutline(Color.White.copy(alpha = 0.22f), width = 1.dp) }
    internal val KeyOnDark: GlassStyle = OutlinedOnDark.then { tint(Color.White.copy(alpha = 0.14f)) }
    /** Hardly tinted by itself: over it comes a [Stain], which has an edge as well. */
    internal val OnLight: GlassStyle = Regular.then {
        tint(Color.White.copy(alpha = 0.3f))
        // It would be grey over white.
        edgeShadow(Color.Transparent)
        edgeOutline(Color.Transparent, width = 1.dp)
        specularIntensity(0f)
    }
    internal val KeyOnLight: GlassStyle = OnLight.then {}
    /** For what's full of coloured groups: it's plain white itself. */
    internal val SheetOnLight: GlassStyle = OnLight.then {}
}

/**
 * The second, sharper refraction can't be told by eye here, but would be nearly a third of the drawing. With it Haze also blurs
 * all of what's behind and not a smaller copy.
 */
private fun GlassStyleScope.noDetail() = optics { copy(refractionDetailIntensity = 0f) }

/** Diffuses more, tinted with the screen's colour: for small text floating over pictures. */
@Composable
fun denseGlass(): GlassStyle {
    if (!isDark) return GlassStyles.OnLight
    val tint = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
    return remember(tint) { GlassStyles.Regular.then { tint(tint) } }
}

/** For a sheet full of text or of groups. */
@Composable
fun sheetGlass(): GlassStyle = if (isDark) denseGlass() else GlassStyles.SheetOnLight

/** With a fine line around it, which sets it apart from what's beside it. */
@Composable
fun outlinedGlass(): GlassStyle = if (isDark) GlassStyles.OutlinedOnDark else GlassStyles.OnLight

/** Stands out from the panels around: for the keys of a remote control. */
@Composable
fun keyGlass(): GlassStyle = if (isDark) GlassStyles.KeyOnDark else GlassStyles.KeyOnLight

/** Whether the theme of this part of the screen is dark: it may be so in a light system, as over a video. */
val isDark: Boolean @Composable get() = MaterialTheme.colorScheme.surface.luminance() < 0.5f

/** For the chosen one of several pills or parts of a bar. */
val chosenColor: Color @Composable get() = MaterialTheme.colorScheme.run { if (isDark) onSurface else primary }
val onChosenColor: Color @Composable get() = MaterialTheme.colorScheme.run { if (isDark) surface else onPrimary }

/** What's behind everything. The light theme has its colours on the panels instead, see [Stain]. */
val backdropColor: Color
    @Composable get() = if (isDark) MaterialTheme.colorScheme.surface else Color.White

/**
 * The corners of panels, of glass and not. They're plain arcs: Android draws these by itself, while those that ease into the
 * edges, [dev.chrisbanes.haze.glass.ContinuousRoundedCornerShape], it renders on the CPU for every card in every frame. That
 * was over a quarter of the energy of scrolling, and the two can hardly be told apart.
 */
fun panelShape(radius: Dp): Shape = RoundedCornerShape(radius)

/** Whether Android can draw glass. Older versions always have plain panels, see [GlassSettings]. */
val canHaveGlass: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/** Whether glass is replaced with plain panels. */
val LocalPlainPanels = staticCompositionLocalOf { false }

/**
 * Replaces the glass with plain panels for those it disturbs, in power saving, since it costs battery, and on the weakest
 * devices, which would stutter with it. Haze's own setting for it only blurs more.
 */
@Composable
fun GlassSettings(reduceTransparency: Boolean, content: @Composable () -> Unit) {
    val isPowerSaving = rememberIsPowerSaveMode()
    val context = LocalContext.current
    val isWeak = remember(context) { context.getSystemService(ActivityManager::class.java).isLowRamDevice }
    CompositionLocalProvider(
        LocalPlainPanels provides (!canHaveGlass || reduceTransparency || isPowerSaving || isWeak),
        // Blurs a smaller copy of what's behind. Side by side it looks the same, but takes a quarter less of the GPU.
        LocalHazePerformanceMode provides HazePerformanceMode.Performance,
        LocalStain provides MaterialTheme.colorScheme.let { remember(it) { Stain(it) } },
        content = content,
    )
}

/**
 * A screen with glass: its own sources, and a [background] for the glass to show. The content goes over it.
 *
 * @param cover told where the glass is, if there's a picture under it
 */
@Composable
fun GlassScreen(
    modifier: Modifier = Modifier,
    cover: GlassCover? = null,
    background: @Composable BoxScope.() -> Unit = { AmbientBackground() },
    content: @Composable BoxScope.() -> Unit,
) {
    val state = rememberHazeState()
    CompositionLocalProvider(
        LocalHazeState provides state,
        LocalGlassCover provides cover,
        LocalContentColor provides MaterialTheme.colorScheme.onSurface,
    ) {
        Box(modifier.fillMaxSize()) {
            Box(Modifier.matchParentSize().glassSource(state, BACKGROUND_LAYER)) { background() }
            content()
        }
    }
}

/**
 * For a background that takes time to draw: it's drawn once and kept. Otherwise every piece of glass over it would draw it
 * anew in every frame.
 */
fun Modifier.drawnOnce(alpha: () -> Float = { 1f }): Modifier = graphicsLayer {
    this.alpha = alpha()
    compositingStrategy = CompositingStrategy.Offscreen
}

/** Marks scrolling content, which the glass floating over it refracts. */
@Composable
fun Modifier.glassContent(): Modifier = glassSource(LocalHazeState.current, CONTENT_LAYER)

/** Without glass there's nothing to keep a copy of what's drawn for. */
private fun Modifier.glassSource(state: HazeState, layer: Float) = if (canHaveGlass) hazeSource(state, layer) else this

/**
 * Soft patches of the wallpaper's colours: something for the glass to show without catching the eye. In the light theme it's
 * white paper.
 */
@Composable
fun AmbientBackground(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val backdrop = backdropColor
    if (!isDark) {
        Box(modifier.fillMaxSize().background(backdrop))
        return
    }
    Canvas(modifier.fillMaxSize().drawnOnce()) {
        drawRect(backdrop)
        fun patch(color: Color, center: Offset, radius: Float) = drawCircle(
            Brush.radialGradient(listOf(color.copy(alpha = 0.85f), color.copy(alpha = 0f)), center, radius),
            radius,
            center,
        )
        patch(colors.primaryContainer, Offset(size.width * 0.1f, size.height * 0.08f), size.width * 0.95f)
        patch(colors.tertiaryContainer, Offset(size.width * 1.05f, size.height * 0.45f), size.width * 0.9f)
        patch(colors.secondaryContainer, Offset(size.width * 0.15f, size.height * 0.92f), size.width)
    }
}

/**
 * Glass under this element's content. Only corner shapes can be glass: [panelShape] and [CircleShape].
 *
 * @param interactionSource of what can be pressed: only then the glass gives way and lights up. Without a source Haze
 * would take any touch for a press, and a whole panel would flash under a finger scrolling its content.
 */
@Composable
fun Modifier.glass(
    shape: Shape,
    style: GlassStyle = GlassStyles.Regular,
    interactionSource: MutableInteractionSource? = null,
): Modifier {
    if (style === GlassStyles.SheetOnLight) return background(Color.White, shape).border(1.dp, LocalStain.current.rim, shape)
    if (LocalPlainPanels.current) return plainPanel(shape, overPicture = style === GlassStyles.Clear, isKey = style === GlassStyles.KeyOnLight || shape === CircleShape)
    val state = LocalHazeState.current
    val isPressable = interactionSource != null
    val themed = if (style === GlassStyles.Regular && !isDark) GlassStyles.OnLight else style
    val shaped = remember(themed, shape, isPressable) {
        themed.then {
            if (isPressable) pressed {
                scale(0.95f)
                lightingIntensity(1f)
            }
            shape(shape as? RoundedCornerShape ?: error("Glass needs a corner shape, not $shape"))
        }
    }
    val glass = hazeGlass(HazeInput.Backdrop(state), shaped, interactionSource = interactionSource)
        .coverWith(LocalGlassCover.current)
    if (isDark || style === GlassStyles.Clear) return glass
    // What's small and round is deeper in colour. A bar of navigation isn't small.
    val isKey = style === GlassStyles.KeyOnLight || style === GlassStyles.Regular && shape === CircleShape
    return glass.stained(shape, LocalStain.current, isKey, alpha = 0.85f)
}

@Composable
private fun Modifier.plainPanel(shape: Shape, overPicture: Boolean, isKey: Boolean = false): Modifier {
    val colors = MaterialTheme.colorScheme
    return if (overPicture) {
        background(Color.Black.copy(alpha = 0.6f), shape)
    } else if (isDark) {
        background(colors.surfaceContainer, shape).border(1.dp, colors.outlineVariant, shape)
    } else {
        stained(shape, LocalStain.current, isKey)
    }
}

/** A surface of glass. Its content is clipped to the [shape]. */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = panelShape(28.dp),
    style: GlassStyle = GlassStyles.Regular,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.glass(shape, style).clip(shape), contentAlignment = contentAlignment, content = content)
}

/** Glass that can be pressed: it gives way under the finger. */
@Composable
fun GlassButtonSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    style: GlassStyle = GlassStyles.Regular,
    role: Role = Role.Button,
    contentAlignment: Alignment = Alignment.Center,
    enabled: Boolean = true,
    touch: Touch = Touch.Press,
    content: @Composable BoxScope.() -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    // Plain panels don't give way, so they show the press as usual.
    val indication = if (LocalPlainPanels.current) LocalIndication.current else null
    Box(
        modifier = modifier
            .glass(shape, style, interactions)
            .clip(shape)
            .clickable(interactions, indication, enabled, role = role, onClick = onClick.felt(touch)),
        contentAlignment = contentAlignment,
        content = content,
    )
}

/**
 * What looks like [GlassButtonSurface] over the screen's background, for the many cards of a scrolling list. The
 * background is too soft for refraction to show, while real glass is rendered anew for every card in every frame.
 *
 * @param fillsWidth whether the content has to be as wide as the surface, should that be wider
 * @param longClickLabel what [onLongClick] does, for those who can't see
 */
@Composable
fun GlassCardSurface(
    onClick: () -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    fillsWidth: Boolean = false,
    look: PillLook = PillLook.Glass,
    onLongClick: (() -> Unit)? = null,
    longClickLabel: String? = null,
    touch: Touch = Touch.Press,
    content: @Composable BoxScope.() -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val isPlain = LocalPlainPanels.current
    val isPressed by interactions.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = if (isPressed && !isPlain) 0.96f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "press",
    )
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .then(
                when {
                    look == PillLook.Flat -> if (isDark) Modifier else Modifier.stained(shape, LocalStain.current, isKey = true)
                    look == PillLook.Outline -> Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                    isPlain -> Modifier.plainPanel(shape, overPicture = false)
                    else -> Modifier.frostedPanel(shape)
                },
            )
            .clip(shape)
            .combinedClickable(
                interactions,
                if (isPlain) LocalIndication.current else null,
                role = Role.Button,
                onLongClickLabel = longClickLabel,
                onLongClick = onLongClick,
                onClick = onClick.felt(touch),
            ),
        propagateMinConstraints = fillsWidth,
        content = content,
    )
}

enum class PillLook {
    Glass,
    /** An even colour, for buttons of the content itself. */
    Flat,
    /** Only a line around it, for what shouldn't draw the eye. */
    Outline,
}

/**
 * A small button of any width, or a tab, that scrolls with the content.
 *
 * @param color instead of glass, or of the usual one of [PillLook.Flat]
 * @param sidePadding the least there is: more if the button is made wider than it needs to be
 */
@Composable
fun GlassPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color? = null,
    look: PillLook = PillLook.Glass,
    sidePadding: Dp = 16.dp,
    touch: Touch = Touch.Press,
    content: @Composable RowScope.() -> Unit,
) = GlassCardSurface(onClick, CircleShape, modifier, fillsWidth = true, look = look, touch = touch) {
    val fill = color ?: MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f).takeIf { look == PillLook.Flat && isDark }
    Row(
        Modifier
            .then(if (fill != null) Modifier.background(fill) else Modifier)
            .heightIn(min = if (look == PillLook.Glass) 40.dp else 36.dp)
            .padding(horizontal = sidePadding, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** The colours that [GlassStyles.Regular] has over the background, with light on its rim. */
@Composable
private fun Modifier.frostedPanel(shape: Shape): Modifier {
    return if (isDark) {
        background(DarkFrost, shape).border(1.dp, DarkRim, shape)
    } else {
        stained(shape, LocalStain.current, isKey = shape === CircleShape)
    }
}

private val DarkFrost = Color(0x80525256)
private val DarkRim = Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x14FFFFFF), Color(0x24FFFFFF)))
/** A round glass button with an icon: 48 dp, as a finger needs. */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    iconSize: Dp = 24.dp,
    style: GlassStyle = GlassStyles.Regular,
    tint: Color = LocalContentColor.current,
    enabled: Boolean = true,
    touch: Touch = Touch.Press,
) {
    GlassButtonSurface(onClick, modifier.size(size), style = style, enabled = enabled, touch = touch) {
        Icon(icon, contentDescription, Modifier.size(iconSize), tint = if (enabled) tint else tint.copy(alpha = 0.35f))
    }
}

@Composable
private fun rememberIsPowerSaveMode(): Boolean {
    val context = LocalContext.current
    val power = remember(context) { context.getSystemService(PowerManager::class.java) }
    var isSaving by remember(power) { mutableStateOf(power.isPowerSaveMode) }
    DisposableEffect(context, power) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                isSaving = power.isPowerSaveMode
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        isSaving = power.isPowerSaveMode
        onDispose { context.unregisterReceiver(receiver) }
    }
    return isSaving
}
