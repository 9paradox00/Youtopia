package io.github.youtopia.playback

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.test.utils.FakeMediaSource
import androidx.media3.test.utils.FakeTimeline
import androidx.media3.test.utils.FakeTimeline.TimelineWindowDefinition
import androidx.media3.test.utils.TestExoPlayerBuilder
import org.robolectric.RuntimeEnvironment

/** Videos of ten seconds without a picture and a sound. Those with an error in [errors] fail with it instead, once each. */
class FakeVideos : MediaSource.Factory {
    val errors = ArrayDeque<Exception>()

    /** The videos asked for, in order. */
    val opened = mutableListOf<String>()
    var onOpened: (videoId: String) -> Unit = {}

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        opened += mediaItem.mediaId
        onOpened(mediaItem.mediaId)
        val error = errors.removeFirstOrNull()
        val timeline = FakeTimeline(
            TimelineWindowDefinition.Builder().setUid(mediaItem.mediaId).setMediaItem(mediaItem)
                .setDurationUs(10 * C.MICROS_PER_SECOND).setDefaultPositionUs(0).setWindowPositionInFirstPeriodUs(0).build(),
        )
        return object : FakeMediaSource(timeline.takeIf { error == null }) {
            private var item = mediaItem
            override fun getMediaItem() = item
            // As the real ones do.
            override fun canUpdateMediaItem(mediaItem: MediaItem) = VideoItems.areSame(item, mediaItem)
            override fun updateMediaItem(mediaItem: MediaItem) {
                item = mediaItem
            }
            override fun maybeThrowSourceInfoRefreshError() = if (error != null) throw error else super.maybeThrowSourceInfoRefreshError()
        }
    }

    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider) = this
    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy) = this
    override fun getSupportedTypes() = intArrayOf(C.CONTENT_TYPE_OTHER)

    /** A real player, but for the clock, which runs as fast as it can. */
    fun player(): ExoPlayer = TestExoPlayerBuilder(RuntimeEnvironment.getApplication()).setMediaSourceFactory(this).build()
}
