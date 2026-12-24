package io.github.youtopia.data;

import com.liskovsoft.googlecommon.common.helpers.RetrofitOkHttpHelper;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;

import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * What the core can't ask of YouTube, or doesn't tell the answer to.
 *
 * <p>It's Java because what it takes from the core is internal there, which only Kotlin minds.
 */
final class YouTubeRequests {
    private YouTubeRequests() {
    }

    /** On behalf of the selected account. */
    static Answer post(String url, RequestBody body) throws IOException {
        // Renews the token if it's time to.
        YouTubeSignInService.instance().checkAuth();
        // The core's client adds the account to it.
        Request request = new Request.Builder().url(url).post(body).build();
        try (Response response = RetrofitOkHttpHelper.getClient().newCall(request).execute()) {
            return new Answer(response.isSuccessful(), response.body() != null ? response.body().string() : "");
        }
    }

    /** YouTube's explanation, null if there's none. */
    static String reason(String answer) {
        try {
            JSONObject error = new JSONObject(answer).optJSONObject("error");
            String reason = error != null ? error.optString("message") : "";
            return reason.isEmpty() ? null : reason;
        } catch (JSONException e) {
            return null;
        }
    }

    static final class Answer {
        final boolean isDone;
        final String text;

        Answer(boolean isDone, String text) {
            this.isDone = isDone;
            this.text = text;
        }
    }
}
