package io.github.youtopia.data;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.youtubeapi.app.AppService;
import com.liskovsoft.youtubeapi.common.helpers.AppClient;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaItemFormatInfo;
import com.liskovsoft.youtubeapi.track.TrackingService;
import com.liskovsoft.youtubeapi.videoinfo.V2.VideoInfoService;
import com.liskovsoft.youtubeapi.videoinfo.models.VideoInfo;

import java.util.Objects;

/**
 * Those of the core's clients that needn't prove to YouTube what they are. To make that proof, a "poToken", the core runs
 * a script of YouTube's in a WebView: an old one takes up to a minute to fail, or makes one that isn't believed. And the
 * core's usual way always begins with clients that need it.
 *
 * It's Java because what it takes from the core is internal there, which only Kotlin minds.
 */
public final class CoreClients {
    /** The last one asked for, with the account it was asked for. */
    @Nullable private static MediaItemFormatInfo kept;
    /** Whether that was a request to sign in. The core tells it apart, but doesn't pass it on. */
    private static boolean keptNeedsAccount;
    /** The one YouTube has last been told of. */
    @Nullable private static MediaItemFormatInfo watched;
    @Nullable private static Account account;

    private CoreClients() {
    }

    /** What a TV is told of a video, one that knows the account. Null if there's no answer. */
    @Nullable
    public static synchronized MediaItemFormatInfo tv(String videoId) {
        checkAccount();
        if (kept == null || !videoId.equals(kept.getVideoId()) || !kept.isCacheActual()) {
            VideoInfo info = ask(AppClient.TV_DOWNGRADED, videoId);
            keptNeedsAccount = info != null && info.isAgeRestricted();
            kept = formats(info);
        }
        return kept;
    }

    /** Whether the last answer to {@link #tv} was that one has to sign in. */
    public static synchronized boolean needsAccount() {
        return kept != null && keptNeedsAccount;
    }

    /** The one that gives what is on now as HLS. */
    @Nullable
    public static synchronized MediaItemFormatInfo headset(String videoId) {
        return formats(ask(AppClient.VISIONOS, videoId));
    }

    /** So that the next answer is a new one. */
    public static synchronized void forget() {
        kept = null;
    }

    /** Puts the video into the account's history, or changes how far it's been watched. As the core does it. */
    public static synchronized void tellWatched(String videoId, float positionSec) {
        checkAccount();
        if (watched == null || !videoId.equals(watched.getVideoId())) {
            if (kept != null && videoId.equals(kept.getVideoId()) && kept.isAuth()) {
                watched = kept;
            } else {
                AppService.instance().resetClientPlaybackNonce();
                watched = formats(VideoInfoService.instance().getAuthVideoInfo(videoId, null));
            }
        }
        if (watched == null || Helpers.anyNull(watched.getEventId(), watched.getVisitorMonitoringData(), watched.getOfParam())) {
            watched = null;
            throw new IllegalStateException("Nothing to tell it with");
        }
        TrackingService.instance().updateWatchTime(videoId, positionSec, Helpers.parseFloat(watched.getLengthSeconds()),
                watched.getEventId(), watched.getVisitorMonitoringData(), watched.getOfParam());
    }

    @Nullable
    private static VideoInfo ask(AppClient client, String videoId) {
        // It's one for each answer, and what's watched is told with it.
        AppService.instance().resetClientPlaybackNonce();
        return VideoInfoService.instance().getVideoInfo(client, videoId, null);
    }

    @Nullable
    private static MediaItemFormatInfo formats(@Nullable VideoInfo info) {
        return info != null ? YouTubeMediaItemFormatInfo.from(info) : null;
    }

    private static void checkAccount() {
        YouTubeSignInService service = YouTubeSignInService.instance();
        service.checkAuth();
        Account selected = service.getSelectedAccount();
        if (!Objects.equals(selected, account)) {
            kept = null;
            watched = null;
            account = selected;
        }
    }
}
