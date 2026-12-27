package io.github.youtopia.data;

import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.youtubeapi.browse.v2.BrowseApi;
import com.liskovsoft.youtubeapi.browse.v2.BrowseApiHelper;
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.MediaGroupOptions;
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.WatchNexContinuationMediaGroup;
import com.liskovsoft.youtubeapi.next.v2.gen.WatchNextResultContinuation;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;

/**
 * The account's history from any page on. The core goes on only from the page before, which is gone along with the app.
 *
 * <p>It's Java because what it takes from the core is internal there, which only Kotlin minds.
 */
final class HistoryRequests {
    private HistoryRequests() {
    }

    /** @param token what the page before has told to ask for this one with, also a while ago */
    static MediaGroup page(String token) {
        YouTubeSignInService.instance().checkAuth();
        MediaGroupOptions options = MediaGroupOptions.Companion.create(MediaGroup.TYPE_HISTORY, null);
        WatchNextResultContinuation result = RetrofitHelper.get(RetrofitHelper.create(BrowseApi.class)
                .getContinuationResultTV(BrowseApiHelper.INSTANCE.getContinuationQuery(options.getClientTV(), token)));
        return result != null ? new WatchNexContinuationMediaGroup(result, options, null, null) : null;
    }
}
