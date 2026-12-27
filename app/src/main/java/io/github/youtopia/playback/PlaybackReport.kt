package io.github.youtopia.playback

import android.media.MediaCodec
import android.os.Build
import android.webkit.WebView
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer

/** The decoder that has failed, null if it's something else. */
@get:OptIn(UnstableApi::class)
val PlaybackException.failedDecoder: String?
    get() = generateSequence<Throwable>(this) { it.cause }.firstNotNullOfOrNull {
        when (it) {
            is MediaCodecRenderer.DecoderInitializationException -> it.codecInfo?.name
            is MediaCodecDecoderException -> it.codecInfo?.name
            else -> null
        }
    }

@get:OptIn(UnstableApi::class)
val PlaybackException.isOfPicture: Boolean
    get() = this is ExoPlaybackException && type == ExoPlaybackException.TYPE_RENDERER &&
        MimeTypes.getTrackType(rendererFormat?.sampleMimeType) == C.TRACK_TYPE_VIDEO

/**
 * What exactly went wrong, for those who mend the app: a photo of the screen may be all they get. The same in any
 * language. No messages of the exceptions, there may be signed addresses in them.
 */
@OptIn(UnstableApi::class)
fun PlaybackException.report(httpStatus: Int?): String {
    val chain = generateSequence<Throwable>(this) { it.cause }.toList()
    val format = (this as? ExoPlaybackException)?.rendererFormat
    return listOfNotNull(
        errorCodeName.removePrefix("ERROR_CODE_"),
        httpStatus?.let { "HTTP $it" },
        failedDecoder,
        format?.run { listOfNotNull(codecs ?: sampleMimeType, "${width}x$height".takeIf { width > 0 }).joinToString(" ") },
        chain.filterIsInstance<MediaCodec.CodecException>().firstOrNull()?.diagnosticInfo?.substringAfterLast('.')
            ?: chain.last().javaClass.simpleName.takeIf { httpStatus == null },
        // The proof for YouTube is made in it, see StreamRepository.
        httpStatus?.let { "WebView ${webViewVersion()}" },
        "Android ${Build.VERSION.RELEASE}",
    ).joinToString(" · ")
}

private fun webViewVersion(): String? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WebView.getCurrentWebViewPackage()?.versionName else null
