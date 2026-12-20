package io.github.smarttubemobile.data

import com.liskovsoft.mediaserviceinterfaces.ServiceManager
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import kotlinx.coroutines.rx2.awaitFirst

/**
 * The only way to the core for the rest of the app: turns its RxJava calls into coroutines.
 *
 * The core does its work on its own threads. A result it doesn't have comes as an exception.
 */
class YouTubeRepository(
    private val service: ServiceManager = YouTubeServiceManager.instance(),
) {
    suspend fun search(query: String): List<MediaGroup> =
        service.contentService.getSearchObserve(query).awaitFirst()
}
