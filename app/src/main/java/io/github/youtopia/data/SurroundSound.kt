package io.github.youtopia.data

import android.content.Context
import android.media.AudioManager
import android.media.Spatializer
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import org.json.JSONObject

/**
 * Whether surround sound is of any use on this device. That's how the player decides on it, see DefaultTrackSelector, but
 * for what changes while a video is playing: Android can give it to headphones as spatial sound, even if there are none now.
 * Where Android can't, Dolby's may still be played by a decoder of the device, or by what it's connected to.
 */
@OptIn(UnstableApi::class)
class SurroundSound(private val context: Context) {
    /** Null before Android 12L, which can't. */
    private val spatializer by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) context.getSystemService(AudioManager::class.java).spatializer else null
    }

    /** @param mimeType one of [TYPES] */
    fun canPlay(mimeType: String): Boolean {
        val isSpatial = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2 &&
            spatializer?.immersiveAudioLevel.let { it != null && it != Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE }
        return if (mimeType == MimeTypes.AUDIO_AAC) isSpatial else isDecoded(mimeType) || !isSpatial && isPassedOn(mimeType)
    }

    private fun isDecoded(mimeType: String) = try {
        MediaCodecUtil.getDecoderInfos(mimeType, /* secure= */ false, /* tunneling= */ false).isNotEmpty()
    } catch (_: MediaCodecUtil.DecoderQueryException) {
        false
    }

    private fun isPassedOn(mimeType: String): Boolean {
        val format = Format.Builder().setSampleMimeType(mimeType).setChannelCount(6).setSampleRate(48_000).build()
        val attributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        return AudioCapabilities.getCapabilities(context, attributes, /* routedDevice= */ null)
            .isPassthroughPlaybackSupported(format, attributes)
    }

    companion object {
        /** What YouTube has it in. */
        val TYPES = listOf(MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_AAC)

        /** Those of a video. @param player see [QuickRequests.sounds] */
        internal fun types(player: JSONObject): Set<String> {
            val formats = player.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats") ?: return emptySet()
            return (0..<formats.length()).map(formats::getJSONObject).filter { it.optInt("audioChannels") > 2 }
                .mapNotNullTo(HashSet()) { MimeTypes.getMediaMimeType(CODECS.find(it.optString("mimeType"))?.groupValues?.get(1)) }
        }

        private val CODECS = Regex("codecs=\"(.*?)\"")
    }
}
