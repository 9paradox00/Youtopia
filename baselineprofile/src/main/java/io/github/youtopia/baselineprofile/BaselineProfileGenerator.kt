package io.github.youtopia.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Records what the app runs, for Android to compile ahead of time: ./gradlew :app:generateBaselineProfile */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    /** Also laid out first in the APK, for the start. */
    @Test
    fun startup() = rule.collect(PACKAGE, includeInStartupProfile = true) {
        startToFeed()
        startFromLink()
    }

    @Test
    fun journeys() = rule.collect(PACKAGE) {
        startToFeed()
        scrollFeed()
        watchFromFeed()
        watchShorts()
        search()
        openAccount()
    }
}
