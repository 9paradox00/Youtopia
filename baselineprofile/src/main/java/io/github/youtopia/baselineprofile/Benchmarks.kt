package io.github.youtopia.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The start to the first videos of the feed, compiled as right after an installation without the profile and as with
 * it: ./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest
 *
 * Scrolling isn't measured here: on the emulator Macrobenchmark finds no frames in its traces. SmartTubeMobile-tools'
 * scroll.sh reads them from the system instead.
 */
@RunWith(AndroidJUnit4::class)
class Benchmarks {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test fun startupNone() = startup(CompilationMode.None())

    @Test fun startupProfile() = startup(CompilationMode.Partial(BaselineProfileMode.Require))

    private fun startup(compilation: CompilationMode) = rule.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = compilation,
        startupMode = StartupMode.COLD,
        iterations = 8,
    ) {
        startToFeed()
    }
}
