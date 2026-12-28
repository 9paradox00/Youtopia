package io.github.youtopia.data;

import androidx.annotation.Nullable;

import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.youtubeapi.browse.v2.BrowseApi;
import com.liskovsoft.youtubeapi.browse.v2.BrowseApiHelper;
import com.liskovsoft.youtubeapi.browse.v2.BrowseService2Wrapper;
import com.liskovsoft.youtubeapi.browse.v2.gen.BrowseResultTV;
import com.liskovsoft.youtubeapi.common.helpers.AppClient;
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.BrowseMediaGroupTV;
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.MediaGroupOptions;
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.WatchNexContinuationMediaGroup;
import com.liskovsoft.youtubeapi.next.v2.gen.WatchNextResultContinuation;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * What the channels have published.
 *
 * <p>It's Java because what it takes from the core is internal there, which only Kotlin minds.
 */
final class UploadRequests {
    private UploadRequests() {
    }

    /** The videos of a channel, the newest first. The user's look at the channel isn't told of. */
    @Nullable
    static MediaGroup ofChannel(String channelId) {
        YouTubeSignInService.instance().checkAuth();
        return BrowseService2Wrapper.INSTANCE.getChannelAsGrid(channelId);
    }

    /**
     * The feed of the subscriptions in English, whatever the language of the app. YouTube tells there how old a video is only in
     * words, like "2 days ago", and this way it's always the same ones.
     *
     * @param token what the page before has told to ask for this one with, null for the first one
     */
    @Nullable
    static MediaGroup page(@Nullable String token) throws JSONException {
        YouTubeSignInService.instance().checkAuth();
        MediaGroupOptions options = MediaGroupOptions.Companion.create(MediaGroup.TYPE_SUBSCRIPTIONS, null);
        BrowseApi api = RetrofitHelper.create(BrowseApi.class);
        AppClient client = options.getClientTV();
        if (token == null) {
            BrowseResultTV result = RetrofitHelper.get(api.getBrowseResultTV(inEnglish(BrowseApiHelper.INSTANCE.getSubscriptionsQuery(client))));
            return result != null ? new BrowseMediaGroupTV(result, options, null, null) : null;
        }
        WatchNextResultContinuation result =
                RetrofitHelper.get(api.getContinuationResultTV(inEnglish(BrowseApiHelper.INSTANCE.getContinuationQuery(client, token))));
        return result != null ? new WatchNexContinuationMediaGroup(result, options, null, null) : null;
    }

    private static String inEnglish(String query) throws JSONException {
        JSONObject json = new JSONObject(query);
        JSONObject client = json.getJSONObject("context").getJSONObject("client");
        client.put(client.has("acceptLanguage") ? "acceptLanguage" : "hl", "en");
        return json.toString();
    }
}
