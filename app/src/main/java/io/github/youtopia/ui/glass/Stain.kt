package io.github.youtopia.ui.glass

import androidx.compose.foundation.background
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/**
 * The glass of the light theme: over a white background it has the wallpaper's colours itself, one passing into another from
 * corner to corner.
 */
@Immutable
internal class Stain(colors: ColorScheme) {
    // Android's black-and-white palette has these two dark in the light theme as well.
    private val first = colors.primaryContainer.takeIf { it.isLight } ?: colors.secondaryContainer
    private val second = colors.tertiaryContainer.takeIf { it.isLight } ?: colors.secondaryContainer

    val panel: Brush = brush(0.42f)
    /** Deeper, for what can be pressed. */
    val key: Brush = brush(0.72f)
    val rim: Brush = SolidColor(colors.primary.copy(alpha = 0.2f))

    private fun brush(depth: Float) = Brush.linearGradient(listOf(lerp(Color.White, first, depth), lerp(Color.White, second, depth)))
}

private val Color.isLight get() = luminance() > 0.4f

internal val LocalStain = staticCompositionLocalOf { Stain(lightColorScheme()) }

/** Stained, with a fine line around it and a gleam inside of the line. */
internal fun Modifier.stained(shape: Shape, stain: Stain, isKey: Boolean, alpha: Float = 1f): Modifier = drawWithCache {
    val line = 1.dp.toPx()
    val radius = (shape.createOutline(size, layoutDirection, this) as? Outline.Rounded)?.roundRect?.topLeftCornerRadius ?: CornerRadius.Zero
    onDrawBehind {
        fun ring(brush: Brush, inset: Float) = drawRoundRect(
            brush, Offset(inset, inset), Size(size.width - inset * 2, size.height - inset * 2),
            CornerRadius((radius.x - inset).coerceAtLeast(0f)), style = Stroke(line),
        )
        drawRoundRect(if (isKey) stain.key else stain.panel, cornerRadius = radius, alpha = alpha)
        ring(Gleam, line * 1.5f)
        ring(stain.rim, line / 2)
    }
}

private val Gleam = SolidColor(Color.White.copy(alpha = 0.85f))
