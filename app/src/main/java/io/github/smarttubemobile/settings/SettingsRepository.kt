package io.github.smarttubemobile.settings

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException

/** What's kept from one video to another. */
data class PlayerSettings(
    /** Like 1080, null to let the player decide. */
    val quality: Int? = null,
    val skipSponsors: Boolean = true,
    /** On leaving the app the video goes on in a small window, or else only the sound goes on. */
    val pictureInPicture: Boolean = true,
    /** Whether the app has asked to show the controls in the notification shade: once is enough. */
    val askedForNotifications: Boolean = false,
    /** Whether YouTube learns what's watched. */
    val keepHistory: Boolean = true,
)

/** There must be one for the app: DataStore doesn't allow two on the same file. */
class SettingsRepository(context: Context) {
    private val store: DataStore<Preferences> = PreferenceDataStoreFactory.create(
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
                skipSponsors = it[SKIP_SPONSORS] ?: true,
                pictureInPicture = it[PICTURE_IN_PICTURE] ?: true,
                askedForNotifications = it[ASKED_FOR_NOTIFICATIONS] ?: false,
                keepHistory = it[KEEP_HISTORY] ?: true,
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

    suspend fun setReduceTransparency(reduce: Boolean) = store.edit { it[REDUCE_TRANSPARENCY] = reduce }

    /** @param lines null to let the player decide */
    suspend fun setQuality(lines: Int?) = store.edit { it[QUALITY] = lines ?: 0 }

    suspend fun setSkipSponsors(skip: Boolean) = store.edit { it[SKIP_SPONSORS] = skip }

    suspend fun setPictureInPicture(enabled: Boolean) = store.edit { it[PICTURE_IN_PICTURE] = enabled }

    suspend fun setAskedForNotifications() = store.edit { it[ASKED_FOR_NOTIFICATIONS] = true }

    suspend fun setKeepHistory(keep: Boolean) = store.edit { it[KEEP_HISTORY] = keep }

    private companion object {
        const val TAG = "Settings"
        val QUALITY = intPreferencesKey("quality")
        val SKIP_SPONSORS = booleanPreferencesKey("skip_sponsors")
        val REDUCE_TRANSPARENCY = booleanPreferencesKey("reduce_transparency")
        val PICTURE_IN_PICTURE = booleanPreferencesKey("picture_in_picture")
        val ASKED_FOR_NOTIFICATIONS = booleanPreferencesKey("asked_for_notifications")
        val KEEP_HISTORY = booleanPreferencesKey("keep_history")
    }
}
