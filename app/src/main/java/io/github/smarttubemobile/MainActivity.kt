package io.github.smarttubemobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.smarttubemobile.ui.navigation.AppNavigation
import io.github.smarttubemobile.ui.theme.AppTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val settings = appContainer.settings
        setContent {
            val reduceTransparency by settings.reduceTransparency.collectAsStateWithLifecycle(initialValue = false)
            AppTheme(reduceTransparency) {
                AppNavigation()
            }
        }
    }
}
