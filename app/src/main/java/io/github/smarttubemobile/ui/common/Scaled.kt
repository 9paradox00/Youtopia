package io.github.smarttubemobile.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/**
 * Makes everything inside larger or smaller by [scale], as if the screen had another density: texts, icons and the gaps
 * between them. How much room there is, see [windowRoom], stays as it is, and so does the font size of the user's choice.
 */
@Composable
fun Scaled(scale: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density * scale, density.fontScale), content = content)
}
