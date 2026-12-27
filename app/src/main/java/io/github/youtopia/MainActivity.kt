package io.github.youtopia

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.github.youtopia.data.Video
import io.github.youtopia.data.YouTubeLink
import io.github.youtopia.ui.common.Scaled
import io.github.youtopia.ui.feed.LocalWatchPositions
import io.github.youtopia.ui.navigation.AppNavigation
import io.github.youtopia.ui.theme.AppTheme
import io.github.youtopia.ui.touch.TouchSettings
import io.github.youtopia.updates.dismissUpdateNotice
import kotlinx.coroutines.launch


class MainActivity : ComponentActivity() {
    /** What another app has asked to open. */
    private var link by mutableStateOf<YouTubeLink?>(null)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        AppLanguage.applyTo(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A recreated activity still has the intent it was started with, but that link has been opened already.
        if (savedInstanceState == null) takeLink(intent)
        val settings = appContainer.settings
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { appContainer.downloads.resume() } }
        // One built for debugging is signed with another key, no release goes over it.
        if (!BuildConfig.DEBUG) lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { appContainer.updates.checkIfDue() }
        }
        setContent {
            val reduceTransparency by settings.reduceTransparency.collectAsStateWithLifecycle(initialValue = false)
            val touchFeedback by settings.touchFeedback.collectAsStateWithLifecycle(initialValue = true)
            AppTheme(reduceTransparency) { TouchSettings(touchFeedback) {
                CompositionLocalProvider(LocalWatchPositions provides appContainer.history.positions.collectAsStateWithLifecycle()) {
                    Scaled(APP_SCALE) { AppNavigation(link, onLinkTaken = { link = null }) }
                }
            } }
        }
    }

    override fun onStart() {
        super.onStart()
        dismissUpdateNotice()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeLink(intent)
        // Its screen is only made after this. Not when the app is just starting: that has enough to do.
        (link as? YouTubeLink.ToVideo)?.let { appContainer.quickStreams.getReadyToOpen(Video(it.id, title = "", isShorts = it.isShorts)) }
    }

    private fun takeLink(intent: Intent) {
        // Opened from the recent apps it isn't asked for anew.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val text = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            else -> return
        }
        val found = YouTubeLink.find(text.orEmpty())
        if (found != null) link = found else appContainer.notices.tell(R.string.link_not_supported)
    }
}

/** Denser than Material has it, to show more at once. */
private const val APP_SCALE = 0.8f
