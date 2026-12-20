package io.github.smarttubemobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import io.github.smarttubemobile.ui.MainScreen
import io.github.smarttubemobile.ui.MainViewModel
import io.github.smarttubemobile.ui.theme.AppTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (BuildConfig.DEBUG) {
            viewModel.logTestSearch()
        }

        setContent {
            AppTheme {
                MainScreen()
            }
        }
    }
}
