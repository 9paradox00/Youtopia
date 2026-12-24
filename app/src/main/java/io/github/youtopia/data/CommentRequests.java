package io.github.youtopia.data;

import android.util.Base64;

import com.liskovsoft.youtubeapi.common.helpers.PostDataHelper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;

import okhttp3.MediaType;
import okhttp3.RequestBody;
import okhttp3.internal.http.UnrepeatableRequestBody;
import okio.BufferedSink;

/**
 * Writes comments under videos, which the core can't do yet. How to ask for it is from
 * https://github.com/yuliskov/MediaServiceCore/pull/40. Replies need a proof that a TV doesn't have.
 */
final class CommentRequests {
    private static final String CREATE_URL = "https://www.youtube.com/youtubei/v1/comment/create_comment";

    private CommentRequests() {
    }

    /**
     * @return the comment as YouTube shows it
     * @throws Refused if YouTube doesn't take it
     */
    static Comment create(String videoId, String text) throws IOException {
        YouTubeRequests.Answer answer = YouTubeRequests.post(CREATE_URL, new OnceBody(body(videoId, text)));
        if (!answer.isDone) throw new Refused(YouTubeRequests.reason(answer.text));
        return comment(answer.text, text);
    }

    static String body(String videoId, String text) throws IOException {
        return PostDataHelper.createQueryTV("\"createCommentParams\":\"" + params(videoId) + "\",\"commentText\":" + JSONObject.quote(text));
    }

    /** A protobuf message: the video is its field 2, the 5th is an empty message, and the 10th is 7. */
    private static String params(String videoId) throws IOException {
        byte[] id = videoId.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x12);
        out.write(id.length);
        out.write(id);
        out.write(new byte[]{0x2A, 0, 0x50, 7});
        return URLEncoder.encode(Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP), "UTF-8");
    }

    static Comment comment(String answer, String text) throws Refused {
        JSONObject json;
        try {
            json = new JSONObject(answer);
        } catch (JSONException e) {
            throw new Refused(null);
        }
        JSONObject result = json.optJSONObject("actionResult");
        // Without a word about it, it's taken: to send it again would be worse.
        if (result != null && !"STATUS_SUCCEEDED".equals(result.optString("status", "STATUS_SUCCEEDED"))) {
            throw new Refused(text(result.optJSONObject("feedbackText")));
        }
        JSONObject comment = find(json.opt("actions"), "commentRenderer");
        if (comment == null) comment = new JSONObject();
        JSONObject thumbnail = comment.optJSONObject("authorThumbnail");
        JSONArray pictures = thumbnail != null ? thumbnail.optJSONArray("thumbnails") : null;
        JSONObject picture = pictures != null ? pictures.optJSONObject(pictures.length() - 1) : null;
        String photoUrl = picture != null ? picture.optString("url") : "";
        String id = comment.optString("commentId");
        return new Comment(
                id.isEmpty() ? "new " + System.nanoTime() : id,
                text,
                text(comment.optJSONObject("authorText")),
                photoUrl.isEmpty() ? null : photoUrl,
                text(comment.optJSONObject("publishedTimeText")),
                null, null, null, false, null
        );
    }

    /** What YouTube writes as one string or in parts, null if there's nothing. */
    private static String text(JSONObject json) {
        if (json == null) return null;
        StringBuilder text = new StringBuilder(json.optString("simpleText"));
        JSONArray runs = json.optJSONArray("runs");
        for (int i = 0; runs != null && i < runs.length(); i++) {
            JSONObject run = runs.optJSONObject(i);
            if (run != null) text.append(run.optString("text"));
        }
        return text.length() == 0 ? null : text.toString();
    }

    /** The first object with the name, however deep it is. */
    private static JSONObject find(Object json, String name) {
        if (json instanceof JSONObject) {
            JSONObject object = (JSONObject) json;
            JSONObject found = object.optJSONObject(name);
            for (Iterator<String> names = object.keys(); found == null && names.hasNext(); ) found = find(object.opt(names.next()), name);
            return found;
        }
        JSONObject found = null;
        if (json instanceof JSONArray) {
            JSONArray array = (JSONArray) json;
            for (int i = 0; found == null && i < array.length(); i++) found = find(array.opt(i), name);
        }
        return found;
    }

    /** Isn't sent again by itself if the connection breaks: there might be two comments then. */
    private static final class OnceBody extends RequestBody implements UnrepeatableRequestBody {
        private final RequestBody body;

        OnceBody(String json) {
            body = RequestBody.create(MediaType.parse("application/json"), json);
        }

        @Override
        public MediaType contentType() {
            return body.contentType();
        }

        @Override
        public long contentLength() throws IOException {
            return body.contentLength();
        }

        @Override
        public void writeTo(BufferedSink sink) throws IOException {
            body.writeTo(sink);
        }
    }
}
