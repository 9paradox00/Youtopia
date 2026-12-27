package io.github.youtopia.ui.feed

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import io.github.youtopia.appContainer
import io.github.youtopia.data.Video
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Has the streams of those [videos] looked up that are in sight, so that they begin sooner. Only once the list has come to
 * rest: what passes by isn't looked at. The key of each is [videoKey], or its id.
 */
@Composable
fun LookUpVisible(videos: List<Video>, state: LazyGridState) = LookUpVisible(videos, state) {
    if (state.isScrollInProgress) emptyList() else state.layoutInfo.visibleItemsInfo.map { it.key }
}

@Composable
fun LookUpVisible(videos: List<Video>, state: LazyListState) = LookUpVisible(videos, state) {
    if (state.isScrollInProgress) emptyList() else state.layoutInfo.visibleItemsInfo.map { it.key }
}

@Composable
private fun LookUpVisible(videos: List<Video>, state: Any, visibleKeys: () -> List<Any>) {
    val container = LocalContext.current.appContainer
    val current by rememberUpdatedState(videos)
    LaunchedEffect(state) {
        snapshotFlow(visibleKeys).distinctUntilChanged().collectLatest { keys ->
            if (keys.isEmpty()) return@collectLatest
            delay(REST_MS)
            val visible = keys.toSet()
            container.lookUpVisible(current.filter { videoKey(it) in visible || it.id in visible })
        }
    }
}

/** In a grid with other things than videos. */
fun videoKey(video: Video) = "$VIDEO_KEY${video.id}"

/** Null if it's the key of something else. */
fun videoIdOf(key: Any): String? = (key as? String)?.takeIf { it.startsWith(VIDEO_KEY) }?.removePrefix(VIDEO_KEY)

private const val VIDEO_KEY = "video "

private const val REST_MS = 300L
