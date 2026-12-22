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
 * Creates playlists on YouTube instead of the core. The core asks as a web page would, which YouTube refuses to those
 * signed in as on a TV. The core doesn't tell and keeps such a playlist on the phone. YouTube only takes it from a player
 * embedded on a TV, and only from an account with a channel, as the authors of Electric Eel have found out.
 *
 * <p>It's Java because what it takes from the core is internal there, which only Kotlin minds.
 */
final class PlaylistRequests {
    private static final String CREATE_URL = "https://www.youtube.com/youtubei/v1/playlist/create";
    /** YouTube's own ids are longer, but for the two playlists that everybody has. */
    private static final int LOCAL_ID_LENGTH = 12;

    private PlaylistRequests() {
    }

    /**
     * @return its id
     * @throws PlaylistRefused if YouTube doesn't take it
     */
    static String create(String title, List<String> videoIds) throws IOException {
        // Renews the token if it's time to.
        YouTubeSignInService.instance().checkAuth();
        // The core's client adds the account to it.
        Request request = new Request.Builder()
                .url(CREATE_URL)
                .post(RequestBody.create(MediaType.parse("application/json"), body(title, videoIds)))
                .build();
        try (Response response = RetrofitOkHttpHelper.getClient().newCall(request).execute()) {
            return id(response.body() != null ? response.body().string() : "");
        }
    }

    static String body(String title, List<String> videoIds) {
        String data = "\"title\":" + JSONObject.quote(title) + ",\"privacyStatus\":\"PRIVATE\"";
        if (!videoIds.isEmpty()) data += ",\"videoIds\":" + new JSONArray(videoIds);
        return PostDataHelper.createQuery(AppClient.TV_EMBED, data);
    }

    static String id(String answer) throws PlaylistRefused {
        try {
            JSONObject json = new JSONObject(answer);
            String id = json.optString("playlistId");
            if (!id.isEmpty()) return id;
            JSONObject error = json.optJSONObject("error");
            String reason = error != null ? error.optString("message") : "";
            throw new PlaylistRefused(reason.isEmpty() ? null : reason);
        } catch (JSONException e) {
            throw new PlaylistRefused(null);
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
