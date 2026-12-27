package io.github.youtopia.settings

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Dark whatever the phone's own theme is, unless the light one is asked for. Kept apart from the other settings: it has to
 * be known at once, or the first picture would flash in the wrong one.
 */
class Look(context: Context) {
    private val kept = context.getSharedPreferences("look", Context.MODE_PRIVATE)
    private val chosen = MutableStateFlow(kept.getBoolean(LIGHT, false))

    val isLight: StateFlow<Boolean> = chosen.asStateFlow()

    fun setLight(light: Boolean) {
        kept.edit { putBoolean(LIGHT, light) }
        chosen.value = light
    }

    private companion object {
        const val LIGHT = "light"
    }
}
