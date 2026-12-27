package io.github.youtopia.ui.tv

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.youtopia.R
import io.github.youtopia.appContainer
import io.github.youtopia.playback.phoneLanguages
import io.github.youtopia.tv.FullRemote
import io.github.youtopia.tv.TvControl
import io.github.youtopia.ui.common.SmallCassette
import io.github.youtopia.ui.account.ownName
import io.github.youtopia.ui.glass.GlassSheet
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt
import io.github.youtopia.ui.touch.play
import io.github.youtopia.ui.video.LanguageRow
import io.github.youtopia.ui.video.SheetHeading
import java.io.IOException
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the remote control has opened. @param onSheet opens another one, or none */
@Composable
fun BoxScope.RemoteSheets(sheet: RemoteSheet?, onSheet: (RemoteSheet?) -> Unit) {
    val app = LocalContext.current.appContainer
    val control = app.tvs.control.collectAsStateWithLifecycle().value
    val close = { onSheet(null) }
    TvSheet(
        sheet == RemoteSheet.Tvs,
        onSelect = {
            app.tvs.open(it)
            close()
        },
        onDismiss = close,
        isAtOnce = false,
    )
    if (control == null) return
    val state by control.state.collectAsStateWithLifecycle()

    @Composable
    fun Sheet(which: RemoteSheet, content: @Composable () -> Unit) = GlassSheet(sheet == which, close, Modifier.imePadding()) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 16.dp)) { content() }
    }
    Sheet(RemoteSheet.Full) { FullLinking(control, state, onLinked = close) }
    Sheet(RemoteSheet.Keyboard) { Keyboard(control) }
    Sheet(RemoteSheet.Apps) { Apps(control, state, onDone = close) }
    Sheet(RemoteSheet.Sleep) {
        val set = app.tvSleep.state.collectAsStateWithLifecycle().value?.takeIf { it.tvId == state.tv.id }
        SheetHeading(stringResource(R.string.tv_sleep))
        Hint(stringResource(R.string.tv_sleep_hint))
        LanguageRow(stringResource(R.string.sleep_off), isSelected = set == null) {
            app.tvSleep.set(state.tv, null)
            close()
        }
        MINUTES.forEach { minutes ->
            val chosen = set?.takeIf { it.minutes == minutes }
            LanguageRow(stringResource(R.string.minutes, minutes), isSelected = chosen != null, note = chosen?.let { leftText(it.atMs) }) {
                app.tvSleep.set(state.tv, minutes)
                close()
            }
        }
    }
    Sheet(RemoteSheet.Subtitles) {
        SheetHeading(stringResource(R.string.subtitles))
        LanguageRow(stringResource(R.string.subtitles_off), isSelected = false) {
            control.setSubtitles(null)
            close()
        }
        val languages = remember { (phoneLanguages().map { Locale.forLanguageTag(it).language } + MORE_LANGUAGES).distinct() }
        languages.forEach { language ->
            LanguageRow(Locale.forLanguageTag(language).ownName(), isSelected = false) {
                control.setSubtitles(language)
                close()
            }
        }
    }
}

@Composable
private fun leftText(atMs: Long): String {
    fun minutes() = ((atMs - SystemClock.elapsedRealtime() + 59_999) / 60_000).toInt().coerceAtLeast(1)
    val left by produceState(minutes(), atMs) {
        while (true) {
            delay(1_000.milliseconds)
            value = minutes()
        }
    }
    return stringResource(R.string.sleep_left, left)
}

/** The TV shows a code, once and for all. */
@Composable
private fun FullLinking(control: TvControl, state: TvControl.State, onLinked: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val text = rememberTextFieldState()
    var linking by remember { mutableStateOf<FullRemote.Linking?>(null) }
    var isGoing by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }
    // The code goes from the TV along with the sheet.
    DisposableEffect(linking) {
        val shown = linking
        onDispose { shown?.close() }
    }
    fun go(step: suspend () -> Unit) {
        if (isGoing) return
        isGoing = true
        problem = null
        scope.launch {
            try {
                step()
            } catch (_: IOException) {
                linking = null
                problem = R.string.tv_no_answer
            } finally {
                isGoing = false
            }
        }
    }
    fun show() = go { linking = control.linkFull() }
    fun finish() = go {
        val fingerprint = linking?.finish(text.text.toString().trim())
        if (fingerprint == null) {
            haptic.play(Touch.Refused)
            text.clearText()
            linking = control.linkFull()
            problem = R.string.tv_full_wrong
        } else {
            haptic.play(Touch.Done)
            control.onFullLinked(fingerprint)
            onLinked()
        }
    }
    if (linking != null) {
        CodeForm(R.string.tv_full, stringResource(R.string.tv_full_code), text, KeyboardType.Password, FullRemote.CODE_LENGTH, isGoing, problem, ::finish)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SheetHeading(stringResource(R.string.tv_full))
        Hint(stringResource(if (state.canLinkFull) R.string.tv_full_hint else R.string.tv_full_none))
        problem?.let { Hint(stringResource(it)) }
        if (state.canLinkFull) Button(::show.felt(), Modifier.align(Alignment.End).padding(end = 4.dp), enabled = !isGoing) {
            if (isGoing) SmallCassette() else Text(stringResource(R.string.tv_full_get_code))
        }
    }
}

@Composable
private fun Keyboard(control: TvControl) {
    val text = rememberTextFieldState()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SheetHeading(stringResource(R.string.tv_keyboard))
        Hint(stringResource(R.string.tv_keyboard_hint))
        val send = {
            if (text.text.isNotBlank()) control.write(text.text.toString())
        }
        Field(text, stringResource(R.string.search), KeyboardType.Text, maxLength = 200, isCode = false, send)
        Button(send.felt(), Modifier.align(Alignment.End).padding(end = 4.dp), enabled = text.text.isNotBlank()) { Text(stringResource(R.string.tv_send_text)) }
    }
}

@Composable
private fun Apps(control: TvControl, state: TvControl.State, onDone: () -> Unit) {
    SheetHeading(stringResource(R.string.tv_apps))
    val apps = state.tv.apps.mapNotNull { id -> appName(id)?.let { id to it } }
    apps.forEach { (id, name) ->
        LanguageRow(name, isSelected = id == state.full?.app) {
            control.openThere("market://launch?id=$id")
            onDone()
        }
    }
    Hint(stringResource(R.string.tv_apps_hint))
}

/** The TV only tells the ids. Null for what isn't an app to open, like the home screen. */
internal fun appName(id: String): String? = when {
    id in APP_NAMES -> APP_NAMES[id]
    "smarttube" in id || "smartyoutubetv" in id || id == "com.teamsmart.videomanager.tv" -> SMART_TUBE
    NOT_APPS.any { it in id } -> null
    // Like "Player" of "com.some.player".
    else -> id.split('.').lastOrNull { it !in COMMON_PARTS && it.length > 2 }?.replaceFirstChar { it.titlecase(Locale.ROOT) }
}

private val APP_NAMES = mapOf(
    "com.google.android.youtube.tv" to "YouTube", "com.google.android.youtube.tvmusic" to "YouTube Music", "com.netflix.ninja" to "Netflix",
    "com.amazon.amazonvideo.livingroom" to "Prime Video", "com.disney.disneyplus" to "Disney+", "com.spotify.tv.android" to "Spotify", "org.videolan.vlc" to "VLC",
    "org.xbmc.kodi" to "Kodi", "com.plexapp.android" to "Plex", "org.jellyfin.androidtv" to "Jellyfin", "tv.twitch.android.app" to "Twitch",
    "com.android.vending" to "Google Play", "com.android.tv.settings" to "Settings", "ru.kinopoisk.tv" to "Кинопоиск", "ru.ivi.client" to "Иви",
    "ru.more.play" to "Okko", "ru.rutube.app" to "RUTUBE", "com.wbd.stream" to "Max", "com.apple.atve.androidtv.appletv" to "Apple TV",
)
private val NOT_APPS = listOf("launcher", "tvrecommendations", "systemui", "katniss", "setupwraith", "inputmethod", "dreamx", "backdrop", "packageinstaller", "tungsten")
private val COMMON_PARTS = setOf("com", "org", "net", "tv", "android", "androidtv", "app", "client", "google", "mobile", "stable", "beta", "release")
private val MINUTES = listOf(15, 30, 45, 60, 90, 120)

/** After those of the phone. */
private val MORE_LANGUAGES = listOf("en", "ru", "es", "de", "fr", "pt", "uk", "tr", "ar", "hi", "id", "vi", "ja", "ko")
