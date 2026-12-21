package io.github.youtopia.updates

import io.github.youtopia.data.assumeLiveTests
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The releases on GitHub, as the app sees them. */
class ReleaseSourceLiveTest {
    private val source = ReleaseSource()

    @Before
    fun setUp() = assumeLiveTests()

    @Test
    fun latestReleaseCanBeDownloaded() {
        val latest = source.latest()
        assertTrue(latest.versionCode >= 2)
        // An APK is a zip.
        assertEquals("PK", source.download(latest) { it.readNBytes(2).decodeToString() })
    }
}
