package io.github.youtopia.ui.theme

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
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
    // The glass goes by it.
    val dark = remember(system) {
        Configuration(system).apply { uiMode = uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or Configuration.UI_MODE_NIGHT_YES }
    }
    CompositionLocalProvider(LocalConfiguration provides dark) {
        MaterialExpressiveTheme(
            colorScheme = remember(context, system) { colors(context, isDark = true) },
            motionScheme = MaterialTheme.motionScheme,
            content = content,
        )
    }
}

/** The wallpaper's colours, with springy expressive motion. */
@Composable
fun AppTheme(reduceTransparency: Boolean = false, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colors = colors(context, isSystemInDarkTheme())
    MaterialExpressiveTheme(colorScheme = colors, motionScheme = MotionScheme.expressive()) {
        GlassSettings(reduceTransparency, content)
    }
}

/** The wallpaper's from Android 12 on, before that Material's own. */
private fun colors(context: Context, isDark: Boolean): ColorScheme = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    isDark -> darkColorScheme()
    else -> lightColorScheme()
}
