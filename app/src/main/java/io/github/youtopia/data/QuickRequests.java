package io.github.youtopia.data;

import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.googlecommon.common.helpers.RetrofitOkHttpHelper;
import com.liskovsoft.googlecommon.common.converters.jsonpath.typeadapter.JsonPathTypeAdapter;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.youtubeapi.app.AppService;
import com.liskovsoft.youtubeapi.browse.v2.BrowseApi;
import com.liskovsoft.youtubeapi.browse.v2.BrowseApiHelper;
import com.liskovsoft.youtubeapi.browse.v2.gen.BrowseHelperKt;
import com.liskovsoft.youtubeapi.browse.v2.gen.BrowseResultTV;
import com.liskovsoft.youtubeapi.browse.v2.gen.ReelResult;
import com.liskovsoft.youtubeapi.browse.v2.gen.ReelWatchEndpoint;
import com.liskovsoft.youtubeapi.common.helpers.AppClient;
import com.liskovsoft.youtubeapi.common.helpers.PostDataHelper;
import com.liskovsoft.youtubeapi.common.helpers.QueryBuilder;
import com.liskovsoft.youtubeapi.common.models.gen.ItemWrapper;
import com.liskovsoft.youtubeapi.common.models.gen.ThumbnailItem;
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.MediaGroupOptions;
import com.liskovsoft.youtubeapi.common.models.impl.mediagroup.SubscribedShortsMediaGroup;
import com.liskovsoft.youtubeapi.common.models.impl.mediaitem.ShortsMediaItem;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaItemFormatInfo;
import com.liskovsoft.youtubeapi.videoinfo.models.VideoInfo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Videos the quick way. The core asks for them one after another, as a TV: before the first of them it has to prove it's
 * one and to solve YouTube's puzzle, which takes it some three and a half seconds. The client used here needs neither and
 * may ask for many at once. It has no account, so it's only for what everybody may see. And the same for lists of Shorts.
 *
 * <p>It's Java because what it takes from the core is internal there, which only Kotlin minds.
 */
final class QuickRequests {
    private static final String PLAYER_URL = "https://www.youtube.com/youtubei/v1/player";
    private static final String FIRST_URL = "https://www.youtube.com/youtubei/v1/reel/reel_item_watch";
    private static final String SEQUENCE_URL = "https://www.youtube.com/youtubei/v1/reel/reel_watch_sequence";
    private static final AppClient CLIENT = AppClient.VISIONOS;
    /**
     * It tells of all the sound there is, surround included, which the other keeps to itself. But not where to get it:
     * for that one has to prove who's asking.
     */
    private static final AppClient SOUND_CLIENT = AppClient.ANDROID;
    private static final String SOUND_FIELDS = "streamingData.adaptiveFormats(mimeType,audioChannels)";
    /** The only one that tells when a video was published and what it's about, though it doesn't get the video itself. */
    private static final AppClient ABOUT_CLIENT = AppClient.WEB;
    private static final String ABOUT_FIELDS = "microformat.playerMicroformatRenderer.";
    /** The version of YouTube's player: only what this client doesn't get depends on it. The core has the same for such cases. */
    private static final int ANY_TIMESTAMP = 20522;
    /** All that's read of the answer: half of what it'd be otherwise. */
    private static final String PLAYER_FIELDS =
            "playabilityStatus,videoDetails,streamingData,captions,storyboards,playerConfig.audioConfig";
    private static final String NONCE = "0123456789abcdef";

    private QuickRequests() {
    }

    /** Who's asking, for one without an account: YouTube takes those who don't tell for robots. */
    static String newVisitor() {
        return AppService.instance().getVisitorData();
    }

    /** What the player needs, as YouTube tells it. */
    static JSONObject player(String videoId, String visitor) throws IOException {
        return player(CLIENT, videoId, visitor, PLAYER_FIELDS);
    }

    /** Of the same only what kinds of sound there are. */
    static JSONObject sounds(String videoId, String visitor) throws IOException {
        return player(SOUND_CLIENT, videoId, visitor, SOUND_FIELDS);
    }

    /** Like "2014-11-10T06:05:55-08:00", null if it isn't told. */
    static String published(String videoId, String visitor) throws IOException {
        return about(videoId, visitor, "publishDate");
    }

    /** Like "Music", in English whatever the language is. Null if it isn't told. */
    static String category(String videoId, String visitor) throws IOException {
        return about(videoId, visitor, "category");
    }

    private static String about(String videoId, String visitor, String field) throws IOException {
        JSONObject about = at(player(ABOUT_CLIENT, videoId, visitor, ABOUT_FIELDS + field), "microformat", "playerMicroformatRenderer");
        return about != null && about.has(field) ? about.optString(field) : null;
    }

    private static JSONObject player(AppClient client, String videoId, String visitor, String fields) throws IOException {
        String body = new QueryBuilder(client)
                .setVideoId(videoId)
                .setVisitorData(visitor)
                .setClientPlaybackNonce(NONCE)
                .setSignatureTimestamp(ANY_TIMESTAMP)
                .build();
        return post(new Request.Builder().url(PLAYER_URL)
                .header("User-Agent", client.getUserAgent())
                .header("X-Youtube-Client-Name", client.getInnerTubeName())
                .header("X-Youtube-Client-Version", client.getClientVersion())
                .header("X-Goog-FieldMask", fields), body, visitor);
    }

    /**
     * The core's view of the same, for it to make a manifest of.
     *
     * @param isWhole whether with subtitles and the frames to seek by: there are over a hundred translations to go through
     */
    static MediaItemFormatInfo formats(JSONObject player, boolean isWhole) {
        // Nothing else is needed, and the core reads it slowly. It'd skip the first line.
        JSONObject needed = new JSONObject();
        try {
            for (String name : new String[]{"streamingData", "videoDetails", "playabilityStatus"}) needed.put(name, player.opt(name));
            if (isWhole) for (String name : new String[]{"captions", "storyboards"}) needed.put(name, player.opt(name));
        } catch (JSONException e) {
            return null;
        }
        JsonPathTypeAdapter<VideoInfo> adapter = RetrofitHelper.adaptJsonPathSkip(VideoInfo.class);
        VideoInfo info = adapter.read(new ByteArrayInputStream(("\n" + needed).getBytes(StandardCharsets.UTF_8)));
        if (info == null) return null;
        info.setClient(CLIENT);
        return YouTubeMediaItemFormatInfo.from(info);
    }

    /**
     * Some more of them, without a word on what they are.
     *
     * @param token from the page before, also from long ago: they're others each time. Null if there's none.
     */
    static Page page(String token, String visitor) throws IOException {
        String from = token;
        if (from == null) {
            JSONObject first = post(new Request.Builder().url(FIRST_URL), BrowseApiHelper.INSTANCE.getReelQuery(), visitor);
            from = first.optString("sequenceContinuation");
        }
        JSONObject json = post(new Request.Builder().url(SEQUENCE_URL),
                BrowseApiHelper.INSTANCE.getReelContinuationQuery(AppClient.WEB, from), visitor);
        List<Entry> entries = new ArrayList<>();
        JSONArray all = json.optJSONArray("entries");
        for (int i = 0; all != null && i < all.length(); i++) {
            JSONObject endpoint = at(all.optJSONObject(i), "command", "reelWatchEndpoint");
            String id = endpoint != null ? endpoint.optString("videoId") : "";
            // Advertising comes among them, up to a third of all.
            if (id.isEmpty() || endpoint.has("adClientParams")) continue;
            JSONObject thumbnail = endpoint.optJSONObject("thumbnail");
            JSONArray pictures = thumbnail != null ? thumbnail.optJSONArray("thumbnails") : null;
            JSONObject picture = pictures != null ? pictures.optJSONObject(pictures.length() - 1) : null;
            entries.add(new Entry(id, endpoint.optString("params"), picture != null ? picture.optString("url") : null));
        }
        JSONObject next = at(json, "continuationEndpoint", "continuationCommand");
        String nextToken = next != null ? next.optString("token") : "";
        return new Page(entries, nextToken.isEmpty() ? null : nextToken);
    }

    /** New ones from the subscriptions, null if there are none. The core asks for all the others along with them. */
    static MediaGroup subscribed() {
        YouTubeSignInService.instance().checkAuth();
        AppClient client = MediaGroupOptions.Companion.create(MediaGroup.TYPE_SHORTS, null).getClientTV();
        BrowseResultTV result = RetrofitHelper.get(
                RetrofitHelper.create(BrowseApi.class).getBrowseResultTV(BrowseApiHelper.INSTANCE.getSubscriptionsQuery(client)));
        List<ItemWrapper> items = result != null ? BrowseHelperKt.getShortItems(result) : null;
        return items != null ? new SubscribedShortsMediaGroup(items) : null;
    }

    /** All that a list shows of one, null if it isn't there. */
    static MediaItem details(String id, String params, String pictureUrl) {
        ReelResult result = RetrofitHelper.get(RetrofitHelper.create(BrowseApi.class)
                .getReelResult(BrowseApiHelper.INSTANCE.getReelDetailsQuery(AppClient.WEB, id, params)), false);
        if (result == null) return null;
        ThumbnailItem picture = new ThumbnailItem(Collections.singletonList(new ThumbnailItem.Thumbnail(pictureUrl, null, null)), null);
        return new ShortsMediaItem(new ReelWatchEndpoint(id, null, params, picture, null), result);
    }

    /** Without the account, which these clients don't have. */
    private static JSONObject post(Request.Builder builder, String body, String visitor) throws IOException {
        if (visitor != null) builder.header("X-Goog-Visitor-Id", visitor);
        Request request = builder.post(RequestBody.create(MediaType.parse("application/json"), body)).build();
        RetrofitOkHttpHelper.addAuthSkip(request);
        try (Response response = RetrofitOkHttpHelper.getClient().newCall(request).execute()) {
            return new JSONObject(response.body() != null ? response.body().string() : "");
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private static JSONObject at(JSONObject json, String... names) {
        JSONObject found = json;
        for (String name : names) found = found != null ? found.optJSONObject(name) : null;
        return found;
    }

    static final class Page {
        final List<Entry> entries;
        final String next;

        Page(List<Entry> entries, String next) {
            this.entries = entries;
            this.next = next;
        }
    }

    static final class Entry {
        final String id;
        final String params;
        final String pictureUrl;

        Entry(String id, String params, String pictureUrl) {
            this.id = id;
            this.params = params;
            this.pictureUrl = pictureUrl;
        }
    }
}
