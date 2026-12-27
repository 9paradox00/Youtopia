package io.github.youtopia.data;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.youtubeapi.common.helpers.AppClient;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaItemFormatInfo;
import com.liskovsoft.youtubeapi.videoinfo.V2.VideoInfoService;
import com.liskovsoft.youtubeapi.videoinfo.models.VideoInfo;

/** It's Java because what it takes from the core is internal there, which only Kotlin minds. */
public final class CoreClients {
    private CoreClients() {
    }

    /**
     * Asks YouTube on behalf of the one of the core's TVs that needn't prove what it is. To make that proof, a "poToken",
     * the core runs a script of YouTube's in a WebView: an old one takes up to a minute to fail, or makes one that isn't
     * believed. And the core's usual way waits for it.
     */
    @Nullable
    public static MediaItemFormatInfo withoutProof(String videoId) {
        YouTubeSignInService.instance().checkAuth();
        VideoInfo info = VideoInfoService.instance().getVideoInfo(AppClient.TV_DOWNGRADED, videoId, null);
        return info != null ? YouTubeMediaItemFormatInfo.from(info) : null;
    }
}
