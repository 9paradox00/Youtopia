package io.github.smarttubemobile.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize

/**
 * Makes everything inside larger or smaller by [scale], as if the screen had another density: texts, icons and the gaps
 * between them. How much room there is, see [windowRoom], stays as it is, and so do the font size of the user's choice
 * and the room that fingers get around small buttons.
 */
@Composable
fun Scaled(scale: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val touch = LocalViewConfiguration.current
    CompositionLocalProvider(
        LocalDensity provides remember(density, scale) { Density(density.density * scale, density.fontScale) },
        LocalViewConfiguration provides remember(touch, scale) { ScaledTouch(touch, scale) },
        content = content,
    )
}

private class ScaledTouch(private val usual: ViewConfiguration, private val scale: Float) : ViewConfiguration by usual {
    override val minimumTouchTargetSize: DpSize get() = usual.minimumTouchTargetSize / scale
}
