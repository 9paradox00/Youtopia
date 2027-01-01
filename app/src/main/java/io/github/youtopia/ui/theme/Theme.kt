package io.github.youtopia.ui.theme

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import io.github.youtopia.ui.glass.GlassSettings

/** For a screen that's dark whatever the system is. */
@Composable
fun DarkTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val system = LocalConfiguration.current
    CompositionLocalProvider(LocalConfiguration provides configuration(isLight = false)) {
        MaterialExpressiveTheme(
            colorScheme = remember(context, system) { colors(context, isDark = true) },
            motionScheme = MaterialTheme.motionScheme,
            typography = AppTypography,
            content = content,
        )
    }
}

/** The wallpaper's colours, with springy expressive motion. */
@Composable
fun AppTheme(isLight: Boolean = false, reduceTransparency: Boolean = false, content: @Composable () -> Unit) {
    val colors = colors(LocalContext.current, isDark = !isLight)
    CompositionLocalProvider(LocalConfiguration provides configuration(isLight)) {
        MaterialExpressiveTheme(colorScheme = colors, motionScheme = MotionScheme.expressive(), typography = AppTypography) {
            GlassSettings(reduceTransparency, content)
        }
    }
}

/** The phone's own, but for the theme: whoever asks for that is to get the one that's shown. */
@Composable
private fun configuration(isLight: Boolean): Configuration {
    val system = LocalConfiguration.current
    val night = if (isLight) Configuration.UI_MODE_NIGHT_NO else Configuration.UI_MODE_NIGHT_YES
    return remember(system, night) {
        Configuration(system).apply { uiMode = uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or night }
    }
}

/** The wallpaper's from Android 12 on, before that Material's own. */
private fun colors(context: Context, isDark: Boolean): ColorScheme = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    isDark -> darkColorScheme()
    else -> lightColorScheme()
}
