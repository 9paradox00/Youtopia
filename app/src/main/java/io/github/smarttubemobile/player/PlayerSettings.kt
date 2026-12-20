package io.github.smarttubemobile.player

import android.content.Context
import androidx.core.content.edit

/** What's kept from one video to another. */
class PlayerSettings(context: Context) {
    private val prefs = context.getSharedPreferences("player", Context.MODE_PRIVATE)

    /** Like 1080, null to let the player decide. */
    var quality: Int?
        get() = prefs.getInt("quality", 0).takeIf { it > 0 }
        set(value) = prefs.edit { putInt("quality", value ?: 0) }

    var skipSponsors: Boolean
        get() = prefs.getBoolean("skip_sponsors", true)
        set(value) = prefs.edit { putBoolean("skip_sponsors", value) }

    /** Whether the app has asked to show the controls in the notification shade: once is enough. */
    var askedForNotifications: Boolean
        get() = prefs.getBoolean("asked_for_notifications", false)
        set(value) = prefs.edit { putBoolean("asked_for_notifications", value) }
}
