package io.github.youtopia

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.graphics.drawable.toDrawable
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
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch


class MainActivity : ComponentActivity() {
    /** What another app has asked to open. */
    private var link by mutableStateOf<YouTubeLink?>(null)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        AppLanguage.applyTo(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val look = appContainer.look
        dress(look.isLight.value)
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            // Told on every start as well: an update of the app makes the system forget it.
            if (look.isLight.value) haveSplash(isLight = true)
            look.isLight.drop(1).collect { isLight ->
                dress(isLight)
                haveSplash(isLight)
            }
        }
        // A recreated activity still has the intent it was started with, but that link has been opened already.
        if (savedInstanceState == null) takeLink(intent)
        val settings = appContainer.settings
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { appContainer.downloads.resume() } }
        // One built for debugging is signed with another key, no release goes over it.
        if (!BuildConfig.DEBUG) lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { appContainer.updates.checkIfDue() }
        }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { tellOfNetworks() } }
        setContent {
            val reduceTransparency by settings.reduceTransparency.collectAsStateWithLifecycle(initialValue = false)
            val touchFeedback by settings.touchFeedback.collectAsStateWithLifecycle(initialValue = true)
            val isLight by look.isLight.collectAsStateWithLifecycle()
            AppTheme(isLight, reduceTransparency) { TouchSettings(touchFeedback) {
                CompositionLocalProvider(LocalWatchPositions provides appContainer.history.positions.collectAsStateWithLifecycle()) {
                    Scaled(APP_SCALE) { AppNavigation(link, onLinkTaken = { link = null }) }
                }
            } }
        }
    }

    /** The window behind the app and the icons in the system's bars, by the app's own theme and not the phone's. */
    private fun dress(isLight: Boolean) {
        setTheme(if (isLight) R.style.Theme_Youtopia_Light else R.style.Theme_Youtopia)
        window.setBackgroundDrawable(TypedValue().run {
            theme.resolveAttribute(android.R.attr.colorBackground, this, true)
            data.toDrawable()
        })
        enableEdgeToEdge(
            SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { !isLight },
            SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { !isLight },
        )
    }

    /** What's seen while the app starts. The system shows that by itself and keeps what it's told. */
    private fun haveSplash(isLight: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        splashScreen.setSplashScreenTheme(if (isLight) R.style.Theme_Youtopia_Light else Resources.ID_NULL)
    }

    override fun onStart() {
        super.onStart()
        dismissUpdateNotice()
    }

    /** The TVs are only looked for once the user wants one. */
    private suspend fun tellOfNetworks(): Nothing = appContainer.homeNetwork.network.collectLatest { network ->
        // It's only known a moment after the app has come back. Until then the TVs aren't gone.
        if (network == null) delay(NETWORK_TOLD)
        appContainer.tvs.onNetwork(network)
    }

    /** While the remote control is open they're for the TV. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val control = controlFor(keyCode) ?: return super.onKeyDown(keyCode, event)
        control.stepVolume(isUp = keyCode == KeyEvent.KEYCODE_VOLUME_UP)
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = controlFor(keyCode) != null || super.onKeyUp(keyCode, event)

    private fun controlFor(keyCode: Int) =
        appContainer.tvs.control.value?.takeIf { it.isWanted && !appContainer.tvs.isHeardHere && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) }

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

/** Under the system's buttons, the same as [enableEdgeToEdge] has by itself. */
private const val LIGHT_SCRIM = 0xE6FFFFFF.toInt()
private const val DARK_SCRIM = 0x801B1B1B.toInt()

private val NETWORK_TOLD = 2.seconds
