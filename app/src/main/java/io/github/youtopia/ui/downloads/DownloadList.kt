package io.github.youtopia.ui.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.youtopia.R
import io.github.youtopia.downloads.DownloadState
import io.github.youtopia.downloads.VideoDownload
import io.github.youtopia.ui.common.CenteredMessage
import io.github.youtopia.ui.common.rememberDeviceFling
import io.github.youtopia.ui.feed.Thumbnail
import io.github.youtopia.ui.glass.GlassCardSurface
import io.github.youtopia.ui.glass.GlassPill
import io.github.youtopia.ui.glass.chosenColor
import io.github.youtopia.ui.glass.onChosenColor
import io.github.youtopia.ui.glass.panelShape
import io.github.youtopia.ui.touch.felt

/** The videos kept on the device, and those on their way there. Works without the internet. */
@Composable
fun DownloadList(
    downloads: List<VideoDownload>?,
    onClick: (VideoDownload) -> Unit,
    onMore: (VideoDownload) -> Unit,
    contentPadding: PaddingValues,
    gridState: LazyGridState,
    modifier: Modifier = Modifier,
) {
    if (downloads == null) return
    if (downloads.isEmpty()) {
        Box(modifier.padding(contentPadding)) {
            CenteredMessage(stringResource(R.string.no_downloads_hint), title = stringResource(R.string.no_downloads))
        }
        return
    }
    var isSound by rememberSaveable { mutableStateOf(false) }
    val shown = downloads.filter { it.video.isSoundOnly == isSound }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(340.dp),
        modifier = modifier.fillMaxSize(),
        state = gridState,
        contentPadding = contentPadding,
        flingBehavior = rememberDeviceFling(),
    ) {
        item(key = "kinds", span = { GridItemSpan(maxLineSpan) }) {
            Row(
                Modifier.selectableGroup().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KindTab(stringResource(R.string.videos), !isSound) { isSound = false }
                KindTab(stringResource(R.string.sounds), isSound) { isSound = true }
            }
        }
        if (shown.isEmpty()) item(key = "none", span = { GridItemSpan(maxLineSpan) }) {
            Text(
                stringResource(if (isSound) R.string.no_sounds_hint else R.string.no_videos_hint),
                Modifier.padding(horizontal = 24.dp, vertical = 48.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
        }
        items(shown, key = { it.info.id }) {
            DownloadCard(it, { onClick(it) }, { onMore(it) }, Modifier.animateItem())
        }
    }
}

@Composable
private fun KindTab(text: String, isSelected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    GlassPill(
        onClick,
        Modifier.semantics {
            role = Role.Tab
            selected = isSelected
        },
        color = if (isSelected) chosenColor else null,
    ) {
        Text(text, color = if (isSelected) onChosenColor else colors.onSurface, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

@Composable
private fun DownloadCard(download: VideoDownload, onClick: () -> Unit, onMore: () -> Unit, modifier: Modifier) {
    GlassCardSurface(onClick, panelShape(24.dp), modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumbnail(download.video, Modifier.width(136.dp).aspectRatio(16f / 9), panelShape(16.dp))
            Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    download.video.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                )
                val author = download.info.channel?.name ?: download.video.author
                if (author != null && download.state == DownloadState.Done) Secondary(author)
                Secondary(download.statusText(), isError = download.state is DownloadState.Failed)
                (download.state as? DownloadState.Running)?.let {
                    LinearProgressIndicator(progress = { it.progress }, Modifier.fillMaxWidth().padding(top = 4.dp))
                }
            }
            IconButton(onMore.felt()) { Icon(Icons.Default.MoreVert, stringResource(R.string.more_actions)) }
        }
    }
}

@Composable
private fun Secondary(text: String, isError: Boolean = false) = Text(
    text,
    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines = if (isError) 2 else 1,
    overflow = TextOverflow.Ellipsis,
    style = MaterialTheme.typography.bodySmall,
)
