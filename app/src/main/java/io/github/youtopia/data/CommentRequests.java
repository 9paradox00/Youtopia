package io.github.youtopia.data;

import com.liskovsoft.youtubeapi.common.helpers.PostDataHelper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Iterator;

import okhttp3.MediaType;
import okhttp3.RequestBody;
import okhttp3.internal.http.UnrepeatableRequestBody;
import okio.Buffer;
import okio.BufferedSink;
import okio.ByteString;

/**
 * Writes comments under videos and replies to them, changes and deletes them, which the core can't do yet. How to ask for
 * it is from https://github.com/yuliskov/MediaServiceCore/pull/40 and https://github.com/owenconnorz/StreamCloud, and how to
 * change a reply from YouTube's own answer to that.
 */
final class CommentRequests {
    private static final String URL = "https://www.youtube.com/youtubei/v1/comment/";
    private static final int DELETE = 6;

    private CommentRequests() {
    }

    /**
     * @return the comment as YouTube shows it
     * @throws Refused if YouTube doesn't take it
     */
    static Comment create(String videoId, String text) throws IOException {
        return comment(post("create_comment", createBody(videoId, text)), text);
    }

    /**
     * @param parentId of the comment itself, also if it's to another reply
     * @return the reply as YouTube shows it
     * @throws Refused if YouTube doesn't take it
     */
    static Comment reply(String videoId, String parentId, String text) throws IOException {
        return replyTo(parentId, comment(post("create_comment_reply", replyBody(videoId, parentId, text)), text));
    }

    /** Should the answer tell of the comment as well, the reply mustn't be taken for it: it may be deleted by its id. */
    static Comment replyTo(String parentId, Comment reply) {
        return reply.getId().startsWith(parentId + ".") ? reply : reply.withId(newId());
    }

    /**
     * @return the comment as YouTube shows it now, without what it isn't told of here, like its likes
     * @throws Refused if YouTube doesn't take it
     */
    static Comment update(String videoId, String commentId, String text) throws IOException {
        boolean isReply = commentId.indexOf('.') >= 0;
        return comment(isReply
                ? post("update_comment_reply", updateReplyBody(videoId, commentId, text))
                : post("update_comment", updateBody(videoId, commentId, text)), text);
    }

    /** @throws Refused if YouTube doesn't do it */
    static void delete(String videoId, String commentId) throws IOException {
        checkDone(parse(post("perform_comment_action", deleteBody(videoId, commentId))));
    }

    private static String post(String action, String body) throws IOException {
        YouTubeRequests.Answer answer = YouTubeRequests.post(URL + action, new OnceBody(body));
        if (!answer.isDone) throw new Refused(YouTubeRequests.reason(answer.text));
        return answer.text;
    }

    static String createBody(String videoId, String text) {
        // An empty message is the 5th field.
        String params = params(new Buffer().write(field(2, videoId)).write(ByteString.of((byte) 0x2A, (byte) 0)).write(field(10, 7)));
        return PostDataHelper.createQueryTV("\"createCommentParams\":\"" + params + "\",\"commentText\":" + JSONObject.quote(text));
    }

    static String replyBody(String videoId, String parentId, String text) {
        // The 5th field is a message with a zero in it.
        String params = params(new Buffer().write(field(2, videoId)).write(field(4, parentId))
                .write(ByteString.of((byte) 0x2A, (byte) 2, (byte) 8, (byte) 0)).write(field(10, 7)));
        return PostDataHelper.createQueryTV("\"createReplyParams\":\"" + params + "\",\"commentText\":" + JSONObject.quote(text));
    }

    static String updateBody(String videoId, String commentId, String text) {
        String params = params(new Buffer().write(field(1, commentId)).write(field(4, videoId)));
        return PostDataHelper.createQueryTV("\"updateCommentParams\":\"" + params + "\",\"commentText\":" + JSONObject.quote(text));
    }

    static String updateReplyBody(String videoId, String replyId, String text) {
        // The rest is a message with a zero in it, a zero and an empty message.
        String params = params(new Buffer().write(field(1, replyId)).write(field(4, videoId)).write(ByteString.decodeHex("2a0208004000920100")));
        return PostDataHelper.createQueryTV("\"updateReplyParams\":\"" + params + "\",\"replyText\":" + JSONObject.quote(text));
    }

    static String deleteBody(String videoId, String commentId) {
        String params = params(new Buffer().write(field(1, DELETE)).write(field(2, 2)).write(field(3, commentId)).write(field(5, videoId)));
        return PostDataHelper.createQueryTV("\"actions\":[\"" + params + "\"]");
    }

    private static String params(Buffer message) {
        try {
            return URLEncoder.encode(message.readByteString().base64(), "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Of a protobuf message, with a number below 128. */
    private static ByteString field(int number, int value) {
        return ByteString.of((byte) (number << 3), (byte) value);
    }

    /** Of a protobuf message, with a text. */
    private static ByteString field(int number, String value) {
        ByteString text = ByteString.encodeUtf8(value);
        Buffer field = new Buffer().writeByte(number << 3 | 2);
        int length = text.size();
        // Seven bits at a time: a reply's id may be longer than one byte tells.
        for (; length > 0x7F; length >>>= 7) field.writeByte(length & 0x7F | 0x80);
        return field.writeByte(length).write(text).readByteString();
    }

    private static JSONObject parse(String answer) throws Refused {
        try {
            return new JSONObject(answer);
        } catch (JSONException e) {
            throw new Refused(null);
        }
    }

    /** Without a word about it, it's done: to ask for it again would be worse. */
    static void checkDone(JSONObject answer) throws Refused {
        JSONObject result = find(answer, "actionResult", "status");
        if (result != null && !"STATUS_SUCCEEDED".equals(result.optString("status"))) {
            throw new Refused(text(result.optJSONObject("feedbackText")));
        }
    }

    static Comment comment(String answer, String text) throws Refused {
        JSONObject json = parse(answer);
        checkDone(json);
        JSONObject comment = find(json.opt("actions"), "commentRenderer", "commentId");
        // That's where a changed reply is.
        if (comment == null && json.optJSONObject("contents") != null) comment = json.optJSONObject("contents").optJSONObject("commentRenderer");
        if (comment == null) comment = new JSONObject();
        JSONObject thumbnail = comment.optJSONObject("authorThumbnail");
        JSONArray pictures = thumbnail != null ? thumbnail.optJSONArray("thumbnails") : null;
        JSONObject picture = pictures != null ? pictures.optJSONObject(pictures.length() - 1) : null;
        String photoUrl = picture != null ? picture.optString("url") : "";
        String id = comment.optString("commentId");
        return new Comment(
                id.isEmpty() ? newId() : id,
                text,
                text(comment.optJSONObject("authorText")),
                photoUrl.isEmpty() ? null : photoUrl,
                text(comment.optJSONObject("publishedTimeText")),
                null, null, null, false, null
        );
    }

    /** See {@link Comment#isKnown}. */
    private static String newId() {
        return "new " + System.nanoTime();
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

    /** The first object with the name that has the field, however deep it is. */
    private static JSONObject find(Object json, String name, String field) {
        if (json instanceof JSONObject) {
            JSONObject object = (JSONObject) json;
            JSONObject found = object.optJSONObject(name);
            if (found != null && !found.has(field)) found = null;
            for (Iterator<String> names = object.keys(); found == null && names.hasNext(); ) found = find(object.opt(names.next()), name, field);
            return found;
        }
        JSONObject found = null;
        if (json instanceof JSONArray) {
            JSONArray array = (JSONArray) json;
            for (int i = 0; found == null && i < array.length(); i++) found = find(array.opt(i), name, field);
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
