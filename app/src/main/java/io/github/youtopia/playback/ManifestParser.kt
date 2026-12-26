package io.github.youtopia.playback

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.dash.manifest.Descriptor

/**
 * The core doesn't write how many channels there are, so to the player all the sound would be the same, and it'd never
 * take the surround one. It does where Android can play it, headphones included as soon as they're put on.
 */
@OptIn(UnstableApi::class)
class ManifestParser : DashManifestParser() {
    override fun buildFormat(
        id: String?,
        containerMimeType: String?,
        width: Int,
        height: Int,
        frameRate: Float,
        audioChannels: Int,
        audioSamplingRate: Int,
        bitrate: Int,
        language: String?,
        roleDescriptors: List<Descriptor>,
        accessibilityDescriptors: List<Descriptor>,
        codecs: String?,
        supplementalCodecs: String?,
        supplementalProfiles: String?,
        essentialProperties: List<Descriptor>,
        supplementalProperties: List<Descriptor>,
    ): Format {
        // The core adds to YouTube's number if there are several of a kind.
        val isSurround = id?.substringBefore('-') in SURROUND
        return super.buildFormat(
            id, containerMimeType, width, height, frameRate,
            if (isSurround) 6 else audioChannels, if (isSurround) 48_000 else audioSamplingRate,
            bitrate, language, roleDescriptors, accessibilityDescriptors, codecs, supplementalCodecs, supplementalProfiles,
            essentialProperties, supplementalProperties,
        )
    }

    private companion object {
        /**
         * AAC and Dolby's two. There's also 256, AAC of half the bitrate: that one goes without, or else the player would
         * change between the two.
         */
        val SURROUND = setOf("258", "328", "380")
    }
}
