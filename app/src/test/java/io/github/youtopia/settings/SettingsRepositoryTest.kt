package io.github.youtopia.settings

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.datastore.preferences.preferencesDataStoreFile
import io.github.youtopia.data.SkipCategory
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
    fun aDamagedFileIsStartedAnew() = runTest {
        context.preferencesDataStoreFile("settings").apply { parentFile!!.mkdirs() }.writeBytes(ByteArray(64) { -1 })
        val settings = SettingsRepository(context)
        assertEquals(PlayerSettings(), settings.player.first())
        settings.setAutoplay(false)
        assertEquals(false, settings.player.first().autoplay)
    }

    @Test
    fun whatCannotBeWrittenIsNotKept() = runTest {
        // A file where the folder should be.
        context.preferencesDataStoreFile("settings").parentFile!!.apply { parentFile!!.mkdirs() }.writeText("")
        val settings = SettingsRepository(context)
        settings.setAutoplay(false)
        assertEquals(PlayerSettings(), settings.player.first())
    }

    @Test
    fun oldSettingsAreTakenOver() = runTest {
        context.getSharedPreferences("player", Context.MODE_PRIVATE).edit {
            putInt("quality", 720)
            putBoolean("skip_sponsors", false)
            putBoolean("asked_for_notifications", true)
        }
        assertEquals(PlayerSettings(720, skipCategories = emptySet(), askedForNotifications = true), SettingsRepository(context).player.first())
    }

    @Test
    fun onlyPaidAdsAreSkippedAtFirst() = runTest {
        assertEquals(setOf(SkipCategory.Sponsor), SettingsRepository(context).player.first().skipCategories)
    }

    @Test
    fun skippingTurnedOnBeforeMeansPaidAdsOnly() = runTest {
        context.getSharedPreferences("player", Context.MODE_PRIVATE).edit { putBoolean("skip_sponsors", true) }
        assertEquals(setOf(SkipCategory.Sponsor), SettingsRepository(context).player.first().skipCategories)
    }

    @Test
    fun skippingNothingIsKept() = runTest {
        val settings = SettingsRepository(context)
        settings.setSkip(emptySet())
        assertEquals(emptySet<SkipCategory>(), settings.player.first().skipCategories)
    }

    @Test
    fun choosingAQualityBringsThePictureBack() = runTest {
        val settings = SettingsRepository(context)
        settings.setSoundOnly(true)
        assertEquals(true, settings.player.first().soundOnly)
        settings.setQuality(720)
        assertEquals(PlayerSettings(quality = 720), settings.player.first())
    }

    @Test
    fun pausingOnLeaveIsOffAtFirstAndKept() = runTest {
        val settings = SettingsRepository(context)
        assertEquals(false, settings.player.first().pauseOnLeave)
        settings.setPauseOnLeave(true)
        assertEquals(true, settings.player.first().pauseOnLeave)
    }

    @Test
    fun pausingWithTheScreenOffIsSetApart() = runTest {
        val settings = SettingsRepository(context)
        assertEquals(false, settings.player.first().pauseOnScreenOff)
        settings.setPauseOnLeave(true)
        assertEquals(PlayerSettings(pauseOnLeave = true, pauseOnScreenOff = false), settings.player.first())
        settings.setPauseOnScreenOff(true)
        assertEquals(PlayerSettings(pauseOnLeave = true, pauseOnScreenOff = true), settings.player.first())
        settings.setPauseOnLeave(false)
        assertEquals(PlayerSettings(pauseOnLeave = false, pauseOnScreenOff = true), settings.player.first())
    }

    @Test
    fun oneSwitchForBothPausesStaysAsItWas() = runTest {
        // As kept by the versions before.
        context.getSharedPreferences("player", Context.MODE_PRIVATE).edit(commit = true) { putBoolean("pause_on_leave", true) }
        val settings = SettingsRepository(context)
        assertEquals(PlayerSettings(pauseOnLeave = true, pauseOnScreenOff = true), settings.player.first())
        settings.setPauseOnLeave(false)
        assertEquals(PlayerSettings(pauseOnScreenOff = true), settings.player.first())
    }

    @Test
    fun changesAreKept() = runTest {
        val settings = SettingsRepository(context)
        settings.setQuality(1080)
        settings.setSkip(setOf(SkipCategory.Intro, SkipCategory.Filler))
        settings.setAutoplay(false)
        assertEquals(PlayerSettings(1080, skipCategories = setOf(SkipCategory.Intro, SkipCategory.Filler), autoplay = false), settings.player.first())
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
