package io.github.youtopia.data;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo.ClientInfo;
import com.liskovsoft.youtubeapi.common.helpers.AppClient;

/** It's Java because what it takes from the core is internal there, which only Kotlin minds. */
final class CoreClients {
    private CoreClients() {
    }

    /**
     * Whether YouTube wants a proof (a "poToken") that it's really this client. The core makes it in a WebView. Where that
     * can't be done, it only gives the first minute of a video.
     */
    static boolean needsProof(ClientInfo client) {
        return client instanceof AppClient && (((AppClient) client).isTvPotRequired() || ((AppClient) client).isWebPotRequired());
    }
}
