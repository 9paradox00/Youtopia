package io.github.youtopia.data;

import com.liskovsoft.googlecommon.common.helpers.RetrofitOkHttpHelper;
import com.liskovsoft.mediaserviceinterfaces.data.ItemGroup;
import com.liskovsoft.youtubeapi.common.helpers.AppClient;
import com.liskovsoft.youtubeapi.common.helpers.PostDataHelper;
import com.liskovsoft.youtubeapi.playlistgroups.PlaylistGroupServiceImpl;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Creates and removes playlists on YouTube instead of the core. The core asks as a web page would, which YouTube refuses to those
 * signed in as on a TV. The core doesn't tell and keeps such a playlist on the phone. YouTube only takes it from a player
 * embedded on a TV, and only from an account with a channel, as the authors of Electric Eel have found out.
 *
 * <p>It's Java because what it takes from the core is internal there, which only Kotlin minds.
 */
final class PlaylistRequests {
    private static final String CREATE_URL = "https://www.youtube.com/youtubei/v1/playlist/create";
    private static final String DELETE_URL = "https://www.youtube.com/youtubei/v1/playlist/delete";
    private static final String FORGET_URL = "https://www.youtube.com/youtubei/v1/like/removelike";
    /** YouTube's own ids are longer, but for the two playlists that everybody has. */
    private static final int LOCAL_ID_LENGTH = 12;

    private PlaylistRequests() {
    }

    /**
     * @return its id
     * @throws PlaylistRefused if YouTube doesn't take it
     */
    static String create(String title, List<String> videoIds) throws IOException {
        return id(post(CREATE_URL, body(title, videoIds)).text);
    }

    /**
     * Deletes one of the account's own, or forgets one it has saved.
     *
     * @throws PlaylistRefused if YouTube does neither
     */
    static void remove(String playlistId) throws IOException {
        if (!isLocal(playlistId)) {
            String id = JSONObject.quote(playlistId);
            Answer deleted = post(DELETE_URL, PostDataHelper.createQuery(AppClient.TV_EMBED, "\"playlistId\":" + id));
            // Someone else's can't be deleted, only forgotten.
            if (!deleted.isDone && !post(FORGET_URL, PostDataHelper.createQueryTV("\"target\":{\"playlistId\":" + id + "}")).isDone) {
                throw new PlaylistRefused(reason(deleted.text));
            }
        }
        // The core keeps a copy of some, and would go on listing it.
        removeLocal(playlistId);
    }

    private static Answer post(String url, String body) throws IOException {
        // Renews the token if it's time to.
        YouTubeSignInService.instance().checkAuth();
        // The core's client adds the account to it.
        Request request = new Request.Builder()
                .url(url)
                .post(RequestBody.create(MediaType.parse("application/json"), body))
                .build();
        try (Response response = RetrofitOkHttpHelper.getClient().newCall(request).execute()) {
            return new Answer(response.isSuccessful(), response.body() != null ? response.body().string() : "");
        }
    }

    private static final class Answer {
        final boolean isDone;
        final String text;

        Answer(boolean isDone, String text) {
            this.isDone = isDone;
            this.text = text;
        }
    }

    static String body(String title, List<String> videoIds) {
        String data = "\"title\":" + JSONObject.quote(title) + ",\"privacyStatus\":\"PRIVATE\"";
        if (!videoIds.isEmpty()) data += ",\"videoIds\":" + new JSONArray(videoIds);
        return PostDataHelper.createQuery(AppClient.TV_EMBED, data);
    }

    static String id(String answer) throws PlaylistRefused {
        try {
            String id = new JSONObject(answer).optString("playlistId");
            if (!id.isEmpty()) return id;
        } catch (JSONException e) {
            // Not an answer at all.
        }
        throw new PlaylistRefused(reason(answer));
    }

    /** YouTube's explanation, null if there's none. */
    private static String reason(String answer) {
        try {
            JSONObject error = new JSONObject(answer).optJSONObject("error");
            String reason = error != null ? error.optString("message") : "";
            return reason.isEmpty() ? null : reason;
        } catch (JSONException e) {
            return null;
        }
    }

    /** Whether the core has it on the phone only. */
    static boolean isLocal(String playlistId) {
        return playlistId.length() == LOCAL_ID_LENGTH && PlaylistGroupServiceImpl.findPlaylistGroup(playlistId) != null;
    }

    static List<String> localVideos(String playlistId) {
        List<String> ids = new ArrayList<>();
        ItemGroup playlist = PlaylistGroupServiceImpl.findPlaylistGroup(playlistId);
        if (playlist == null) return ids;
        for (ItemGroup.Item item : playlist.getItems()) {
            if (item.getVideoId() != null) ids.add(item.getVideoId());
        }
        return ids;
    }

    static void removeLocal(String playlistId) {
        PlaylistGroupServiceImpl.removePlaylistGroup(playlistId);
    }
}
