package io.github.youtopia.settings

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import io.github.youtopia.data.SkipCategory
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** What's kept from one video to another. */
data class PlayerSettings(
    /** Like 1080, null to let the player decide. */
    val quality: Int? = null,
    /** Only the sound of videos is played, and the picture isn't even loaded. Shorts are nothing without one. */
    val soundOnly: Boolean = false,
    /** What SponsorBlock users have marked to skip. Only paid ads at first, the rest may be what one wants to see. */
    val skipCategories: Set<SkipCategory> = setOf(SkipCategory.Sponsor),
    /** Whether a suggested video begins by itself after the current one. */
    val autoplay: Boolean = true,
    /** Whether the next Short comes by itself, or else each goes round until it's swiped away. */
    val shortsGoOn: Boolean = false,
    /** On leaving the app the video goes on in a small window, or else only the sound goes on. */
    val pictureInPicture: Boolean = true,
    /** Playback stops when the app is left; a small window goes on playing. */
    val pauseOnLeave: Boolean = false,
    /** Playback stops when the screen goes off. */
    val pauseOnScreenOff: Boolean = false,
    /** Whether the app has asked to show the controls in the notification shade: once is enough. */
    val askedForNotifications: Boolean = false,
    /** Whether YouTube learns what's watched. */
    val keepHistory: Boolean = true,
    /** The dub that was chosen last, see [io.github.youtopia.playback.Voice]. Null for the author's own sound. */
    val voice: String? = null,
    val showSubtitles: Boolean = false,
    /** Which subtitles were chosen last, null to go by the phone's language. */
    val subtitleLanguage: String? = null,
    /** Whether those were YouTube's automatic ones, rather than the author's. */
    val automaticSubtitles: Boolean = false,
)

/** There must be one for the app: DataStore doesn't allow two on the same file. */
class SettingsRepository(context: Context) {
    private val store: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        // A damaged file couldn't be written to either, and no setting would ever change again.
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
        // The first versions kept the same keys in SharedPreferences.
        migrations = listOf(SharedPreferencesMigration(context, "player")),
        produceFile = { context.preferencesDataStoreFile("settings") },
    )

    val player: Flow<PlayerSettings> = store.data
        .catch { e ->
            if (e !is IOException) throw e
            Log.e(TAG, "Couldn't read the settings", e)
            emit(emptyPreferences())
        }
        .map {
            PlayerSettings(
                quality = it[QUALITY]?.takeIf { lines -> lines > 0 },
                soundOnly = it[SOUND_ONLY] ?: false,
                skipCategories = it[SKIP_CATEGORIES]?.let { ids -> SkipCategory.entries.filter { c -> c.id in ids }.toSet() }
                    // Before, there was one switch for them all.
                    ?: if (it[SKIP_SPONSORS] == false) emptySet() else setOf(SkipCategory.Sponsor),
                autoplay = it[AUTOPLAY] ?: true,
                shortsGoOn = it[SHORTS_GO_ON] ?: false,
                pictureInPicture = it[PICTURE_IN_PICTURE] ?: true,
                pauseOnLeave = it[PAUSE_ON_LEAVE] ?: false,
                pauseOnScreenOff = it.pauseOnScreenOff,
                askedForNotifications = it[ASKED_FOR_NOTIFICATIONS] ?: false,
                keepHistory = it[KEEP_HISTORY] ?: true,
                voice = it[VOICE],
                showSubtitles = it[SHOW_SUBTITLES] ?: false,
                subtitleLanguage = it[SUBTITLE_LANGUAGE],
                automaticSubtitles = it[AUTOMATIC_SUBTITLES] ?: false,
            )
        }
        .distinctUntilChanged()

    /** The glass made calm and plain, for those it disturbs. */
    val reduceTransparency: Flow<Boolean> = store.data
        .catch { e ->
            if (e !is IOException) throw e
            emit(emptyPreferences())
        }
        .map { it[REDUCE_TRANSPARENCY] ?: false }
        .distinctUntilChanged()

    /** How many videos there are in a row on the home screen of a phone, from 1 to [MAX_HOME_COLUMNS]. */
    val homeColumns: Flow<Int> = store.data
        .catch { e ->
            if (e !is IOException) throw e
            emit(emptyPreferences())
        }
        .map { (it[HOME_COLUMNS] ?: 1).coerceIn(1, MAX_HOME_COLUMNS) }
        .distinctUntilChanged()

    suspend fun setHomeColumns(columns: Int) = edit { it[HOME_COLUMNS] = columns }

    /** Whether the tab with Shorts opens one of them at once, or else shows them all to choose from. */
    val shortsAtOnce: Flow<Boolean> = store.data
        .catch { e ->
            if (e !is IOException) throw e
            emit(emptyPreferences())
        }
        .map { it[SHORTS_AT_ONCE] ?: true }
        .distinctUntilChanged()

    suspend fun setShortsAtOnce(enabled: Boolean) = edit { it[SHORTS_AT_ONCE] = enabled }

    /** Whether presses are felt. */
    val touchFeedback: Flow<Boolean> = store.data
        .catch { e ->
            if (e !is IOException) throw e
            emit(emptyPreferences())
        }
        .map { it[TOUCH_FEEDBACK] ?: true }
        .distinctUntilChanged()

    /** The last version of the app the user has been told of, 0 if none. */
    val offeredUpdate: Flow<Int> = store.data
        .catch { e ->
            if (e !is IOException) throw e
            emit(emptyPreferences())
        }
        .map { it[OFFERED_UPDATE] ?: 0 }
        .distinctUntilChanged()

    suspend fun setOfferedUpdate(versionCode: Int) = edit { it[OFFERED_UPDATE] = versionCode }

    suspend fun setTouchFeedback(enabled: Boolean) = edit { it[TOUCH_FEEDBACK] = enabled }

    suspend fun setReduceTransparency(reduce: Boolean) = edit { it[REDUCE_TRANSPARENCY] = reduce }

    /** Of the picture, which is shown from now on. @param lines null to let the player decide */
    suspend fun setQuality(lines: Int?) = edit {
        it[QUALITY] = lines ?: 0
        it[SOUND_ONLY] = false
    }

    suspend fun setSoundOnly(enabled: Boolean) = edit { it[SOUND_ONLY] = enabled }

    suspend fun setSkip(categories: Set<SkipCategory>) = edit {
        it[SKIP_CATEGORIES] = categories.mapTo(HashSet()) { category -> category.id }
        it -= SKIP_SPONSORS
    }

    suspend fun setAutoplay(enabled: Boolean) = edit { it[AUTOPLAY] = enabled }

    suspend fun setShortsGoOn(enabled: Boolean) = edit { it[SHORTS_GO_ON] = enabled }

    suspend fun setPictureInPicture(enabled: Boolean) = edit { it[PICTURE_IN_PICTURE] = enabled }

    suspend fun setPauseOnLeave(pause: Boolean) = edit {
        // As it was, now that they part.
        it[PAUSE_ON_SCREEN_OFF] = it.pauseOnScreenOff
        it[PAUSE_ON_LEAVE] = pause
    }

    suspend fun setPauseOnScreenOff(pause: Boolean) = edit { it[PAUSE_ON_SCREEN_OFF] = pause }

    /** Before, there was one switch for both. */
    private val Preferences.pauseOnScreenOff: Boolean get() = this[PAUSE_ON_SCREEN_OFF] ?: this[PAUSE_ON_LEAVE] ?: false

    suspend fun setAskedForNotifications() = edit { it[ASKED_FOR_NOTIFICATIONS] = true }

    suspend fun setKeepHistory(keep: Boolean) = edit { it[KEEP_HISTORY] = keep }

    /** @param voice null for the author's own sound */
    suspend fun setVoice(voice: String?) = edit { if (voice != null) it[VOICE] = voice else it -= VOICE }

    suspend fun setShowSubtitles(show: Boolean) = edit { it[SHOW_SUBTITLES] = show }

    /** Shows them as well. */
    suspend fun setSubtitles(language: String, isAutomatic: Boolean) = edit {
        it[SHOW_SUBTITLES] = true
        it[SUBTITLE_LANGUAGE] = language
        it[AUTOMATIC_SUBTITLES] = isAutomatic
    }

    /** With no space left, say, the setting stays as it was. */
    private suspend fun edit(change: (MutablePreferences) -> Unit) {
        try {
            store.edit { change(it) }
        } catch (e: IOException) {
            Log.e(TAG, "Couldn't keep a setting", e)
        }
    }

    companion object {
        const val MAX_HOME_COLUMNS = 3
        private const val TAG = "Settings"
        private val HOME_COLUMNS = intPreferencesKey("home_columns")
        private val QUALITY = intPreferencesKey("quality")
        private val SOUND_ONLY = booleanPreferencesKey("sound_only")
        private val AUTOPLAY = booleanPreferencesKey("autoplay")
        private val SHORTS_AT_ONCE = booleanPreferencesKey("shorts_at_once")
        private val SHORTS_GO_ON = booleanPreferencesKey("shorts_go_on")
        private val SKIP_SPONSORS = booleanPreferencesKey("skip_sponsors")
        private val SKIP_CATEGORIES = stringSetPreferencesKey("skip_categories")
        private val REDUCE_TRANSPARENCY = booleanPreferencesKey("reduce_transparency")
        private val TOUCH_FEEDBACK = booleanPreferencesKey("touch_feedback")
        private val PICTURE_IN_PICTURE = booleanPreferencesKey("picture_in_picture")
        private val PAUSE_ON_LEAVE = booleanPreferencesKey("pause_on_leave")
        private val PAUSE_ON_SCREEN_OFF = booleanPreferencesKey("pause_on_screen_off")
        private val ASKED_FOR_NOTIFICATIONS = booleanPreferencesKey("asked_for_notifications")
        private val OFFERED_UPDATE = intPreferencesKey("offered_update")
        private val KEEP_HISTORY = booleanPreferencesKey("keep_history")
        private val VOICE = stringPreferencesKey("voice")
        private val SHOW_SUBTITLES = booleanPreferencesKey("show_subtitles")
        private val SUBTITLE_LANGUAGE = stringPreferencesKey("subtitle_language")
        private val AUTOMATIC_SUBTITLES = booleanPreferencesKey("automatic_subtitles")
    }
}
