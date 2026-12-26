package io.github.youtopia.data

import android.app.Application
import android.media.MediaCodecInfo
import android.media.MediaFormat
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowMediaCodecList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SurroundSoundTest {
    private val surround = SurroundSound(RuntimeEnvironment.getApplication())

    private fun types(vararg formats: String) =
        SurroundSound.types(JSONObject("""{"streamingData": {"adaptiveFormats": [${formats.joinToString()}]}}"""))

    @Test
    fun typesAreThoseOfMoreThanTwoChannels() {
        val stereo = """{"mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "audioChannels": 2}"""
        val picture = """{"mimeType": "video/mp4; codecs=\"avc1.64001f\""}"""
        assertEquals(emptySet<String>(), types(stereo, picture))
        assertEquals(
            setOf(MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_AAC),
            types(
                stereo, picture,
                """{"mimeType": "audio/mp4; codecs=\"mp4a.40.2\"", "audioChannels": 6}""",
                """{"mimeType": "audio/mp4; codecs=\"ec-3\"", "audioChannels": 6}""",
                """{"mimeType": "audio/mp4; codecs=\"ac-3\"", "audioChannels": 6}""",
            ),
        )
        assertTrue(SurroundSound.types(JSONObject()).isEmpty())
    }

    /** The codecs are remembered between tests. */
    @Before
    fun setUp() = MediaCodecUtil.clearDecoderInfoCache()

    @Test
    fun plainDeviceHasNoUseForIt() {
        assertEquals(emptyList<String>(), SurroundSound.TYPES.filter(surround::canPlay))
    }

    @Test
    fun dolbyNeedsADecoder() {
        val format = MediaFormat.createAudioFormat(MimeTypes.AUDIO_E_AC3, 48_000, 6)
        ShadowMediaCodecList.addCodec(
            MediaCodecInfoBuilder.newBuilder().setName("c2.dolby.eac3.decoder").setCapabilities(
                MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder().setMediaFormat(format)
                    .setProfileLevels(arrayOf<MediaCodecInfo.CodecProfileLevel>()).build(),
            ).build(),
        )
        assertEquals(listOf(MimeTypes.AUDIO_E_AC3), SurroundSound.TYPES.filter(surround::canPlay))
    }
}
