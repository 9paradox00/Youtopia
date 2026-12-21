package io.github.smarttubemobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.smarttubemobile.ui.common.Scaled
import io.github.smarttubemobile.ui.feed.LocalWatchPositions
import io.github.smarttubemobile.ui.navigation.AppNavigation
import io.github.smarttubemobile.ui.theme.AppTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val settings = appContainer.settings
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { appContainer.downloads.resume() } }
        setContent {
            val reduceTransparency by settings.reduceTransparency.collectAsStateWithLifecycle(initialValue = false)
            AppTheme(reduceTransparency) {
                CompositionLocalProvider(LocalWatchPositions provides appContainer.history.positions.collectAsStateWithLifecycle()) {
                    Scaled(APP_SCALE) { AppNavigation() }
                }
            }
        }
    }
}

/** Denser than Material has it, to show more at once. */
private const val APP_SCALE = 0.8f
