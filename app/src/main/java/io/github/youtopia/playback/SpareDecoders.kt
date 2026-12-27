package io.github.youtopia.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import java.util.concurrent.ConcurrentHashMap

/** The device's decoders in the usual order, but those that have let the player down come after all the others. */
@OptIn(UnstableApi::class)
class SpareDecoders(private val all: MediaCodecSelector = MediaCodecSelector.DEFAULT) : MediaCodecSelector {
    // Asked for on the playback thread.
    private val failed = ConcurrentHashMap.newKeySet<String>()

    fun putLast(decoder: String) {
        failed += decoder
    }

    override fun getDecoderInfos(mimeType: String, requiresSecureDecoder: Boolean, requiresTunnelingDecoder: Boolean): List<MediaCodecInfo> =
        all.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder).sortedBy { it.name in failed }
}
