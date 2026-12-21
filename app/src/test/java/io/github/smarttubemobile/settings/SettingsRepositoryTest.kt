package io.github.smarttubemobile.settings

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SettingsRepositoryTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    @Test
    fun defaults() = runTest {
        assertEquals(PlayerSettings(), SettingsRepository(context).player.first())
    }

    @Test
    fun oldSettingsAreTakenOver() = runTest {
        context.getSharedPreferences("player", Context.MODE_PRIVATE).edit {
            putInt("quality", 720)
            putBoolean("skip_sponsors", false)
            putBoolean("asked_for_notifications", true)
        }
        assertEquals(PlayerSettings(720, skipSponsors = false, askedForNotifications = true), SettingsRepository(context).player.first())
    }

    @Test
    fun changesAreKept() = runTest {
        val settings = SettingsRepository(context)
        settings.setQuality(1080)
        settings.setSkipSponsors(false)
        settings.setAutoplay(false)
        assertEquals(PlayerSettings(1080, skipSponsors = false, autoplay = false), settings.player.first())
        settings.setQuality(null)
        assertEquals(null, settings.player.first().quality)
    }

    @Test
    fun transparencyIsReducedOnlyOnRequest() = runTest {
        val settings = SettingsRepository(context)
        assertEquals(false, settings.reduceTransparency.first())
        settings.setReduceTransparency(true)
        assertEquals(true, settings.touchFeedback.first())
        settings.setTouchFeedback(false)
        assertEquals(false, settings.touchFeedback.first())
        assertEquals(true, settings.reduceTransparency.first())
    }
}
