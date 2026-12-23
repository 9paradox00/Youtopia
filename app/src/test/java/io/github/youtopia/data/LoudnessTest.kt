package io.github.youtopia.data

import com.liskovsoft.youtubeapi.service.data.YouTubeMediaItemFormatInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class LoudnessTest {
    /** The core's own formula is used, to notice should it change. */
    private fun volume(loudnessDb: Float): Float {
        val info = YouTubeMediaItemFormatInfo::class.java.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        YouTubeMediaItemFormatInfo::class.java.getDeclaredField("mLoudnessDb").apply { isAccessible = true }.setFloat(info, loudnessDb)
        return volumeFor(info.volumeLevel)
    }

    @Test
    fun louderOnesAreTurnedDown() {
        assertEquals(0.708f, volume(3f), 0.001f)
        assertEquals(0.531f, volume(5.5f), 0.001f)
        assertEquals("the loudest", 0.513f, volume(9f), 0.001f)
    }

    @Test
    fun usualOnesAreLeftAlone() = listOf(0f, -0.5f, -0.9f).forEach { assertEquals(1f, volume(it), 0f) }

    @Test
    fun quieterOnesAreMadeLouder() {
        assertEquals(1.413f, volume(-3f), 0.001f)
        assertEquals("no more than twice", 2f, volume(-12f), 0f)
    }
}
