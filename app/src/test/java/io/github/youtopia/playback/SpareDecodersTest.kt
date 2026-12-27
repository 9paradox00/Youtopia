package io.github.youtopia.playback

import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SpareDecodersTest {
    @Test
    fun theOneThatHasFailedComesLast() {
        val all = listOf("own", "other", "google").map { MediaCodecInfo.newInstance(it, MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H264, null, true, false, true, false, false) }
        val decoders = SpareDecoders { _, _, _ -> all }
        fun names() = decoders.getDecoderInfos(MimeTypes.VIDEO_H264, false, false).map { it.name }
        assertEquals(listOf("own", "other", "google"), names())
        decoders.putLast("own")
        assertEquals(listOf("other", "google", "own"), names())
    }
}
