package io.github.youtopia.ui.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.youtopia.R
import io.github.youtopia.appContainer
import io.github.youtopia.data.Blacklist
import io.github.youtopia.data.HiddenVideo
import io.github.youtopia.data.Video
import io.github.youtopia.ui.common.BackButton
import io.github.youtopia.ui.common.MaxTextWidth
import io.github.youtopia.ui.common.rememberDeviceFling
import io.github.youtopia.ui.feed.Thumbnail
import io.github.youtopia.ui.glass.GlassScreen
import io.github.youtopia.ui.glass.GlassSurface
import io.github.youtopia.ui.glass.GlassTopBar
import io.github.youtopia.ui.glass.StatusBarBlur
import io.github.youtopia.ui.glass.glassBarsPadding
import io.github.youtopia.ui.glass.glassContent
import io.github.youtopia.ui.glass.rememberHidingBarState
import io.github.youtopia.ui.glass.smoothShape
import io.github.youtopia.ui.touch.felt

/** What isn't recommended, each to be taken back: see [Blacklist] and [io.github.youtopia.data.WatchedVideos]. */
@Composable
fun BlacklistScreen(onBack: () -> Unit) {
    val container = LocalContext.current.appContainer
    val blacklist = container.blacklist
    val hidden by blacklist.hidden.collectAsStateWithLifecycle()
    val watched by container.watched.count.collectAsStateWithLifecycle()
    val bar = rememberHidingBarState()

    GlassScreen {
        Box(Modifier.nestedScroll(bar.nestedScrollConnection)) {
            LazyColumn(
                modifier = Modifier.glassContent().fillMaxSize(),
                contentPadding = glassBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                flingBehavior = rememberDeviceFling(),
            ) {
                item(key = "watched") {
                    GlassSurface(Modifier.width().padding(top = 4.dp)) {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(stringResource(R.string.watched_whole), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                Text("$watched", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyLarge)
                            }
                            Hint(stringResource(R.string.watched_whole_hint))
                        }
                    }
                }
                if (hidden.channels.isEmpty() && hidden.videos.isEmpty()) item(key = "empty") {
                    GlassSurface(Modifier.width()) { Box(Modifier.padding(16.dp)) { Hint(stringResource(R.string.blacklist_empty)) } }
                }
                if (hidden.channels.isNotEmpty()) {
                    item(key = "channels") { Title(stringResource(R.string.channels)) }
                    items(hidden.channels, key = { "channel $it" }) { ChannelRow(it, onRemove = { blacklist.removeChannel(it) }) }
                }
                if (hidden.videos.isNotEmpty()) {
                    item(key = "videos") { Title(stringResource(R.string.videos)) }
                    items(hidden.videos, key = { "video ${it.id}" }) { VideoRow(it, onRemove = { blacklist.removeVideo(it.id) }) }
                }
            }
        }
        StatusBarBlur(Modifier.align(Alignment.TopCenter))
        GlassTopBar(
            title = stringResource(R.string.blacklist),
            modifier = Modifier.align(Alignment.TopCenter),
            state = bar,
            navigation = { BackButton(onBack) },
        )
    }
}

@Composable
private fun LazyItemScope.ChannelRow(name: String, onRemove: () -> Unit) = Entry(onRemove, Modifier.animateItem()) {
    Icon(Icons.Default.AccountCircle, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun LazyItemScope.VideoRow(video: HiddenVideo, onRemove: () -> Unit) = Entry(onRemove, Modifier.animateItem()) {
    Thumbnail(Video(video.id, video.title, thumbnailUrl = video.thumbnailUrl), Modifier.width(96.dp).aspectRatio(16f / 9), smoothShape(12.dp))
    Column(Modifier.weight(1f)) {
        Text(video.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
        video.channel?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun Entry(onRemove: () -> Unit, modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    GlassSurface(modifier.width(), smoothShape(24.dp)) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            content()
            IconButton(onRemove.felt()) { Icon(Icons.Default.Close, stringResource(R.string.recommend_again)) }
        }
    }
}

@Composable
private fun Title(text: String) =
    Text(text, Modifier.width().padding(start = 16.dp, top = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)

@Composable
private fun Hint(text: String) = Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

private fun Modifier.width() = padding(horizontal = 12.dp).widthIn(max = MaxTextWidth).fillMaxWidth()
