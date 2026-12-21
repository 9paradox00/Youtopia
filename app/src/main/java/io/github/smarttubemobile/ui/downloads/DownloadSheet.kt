package io.github.smarttubemobile.ui.downloads

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.AppError
import io.github.smarttubemobile.downloads.DownloadOption
import io.github.smarttubemobile.downloads.DownloadOptions
import io.github.smarttubemobile.downloads.DownloadState
import io.github.smarttubemobile.downloads.VideoDownload
import io.github.smarttubemobile.ui.common.RetryButton
import io.github.smarttubemobile.ui.common.message
import io.github.smarttubemobile.ui.glass.GlassGroup
import io.github.smarttubemobile.ui.glass.GlassSheet
import io.github.smarttubemobile.ui.touch.Touch
import io.github.smarttubemobile.ui.touch.felt
import kotlin.math.roundToInt


/** What a video can be downloaded in, as far as it's known. */
sealed interface OptionsState {
    data object Loading : OptionsState
    class Ready(val options: DownloadOptions) : OptionsState
    class Failed(val error: AppError) : OptionsState
}

/** What a video can be downloaded in, or what to do with it if it's downloaded already. */
@Composable
fun BoxScope.DownloadSheets(
    isOpen: Boolean,
    download: VideoDownload?,
    options: OptionsState,
    onSelect: (DownloadOption) -> Unit,
    onReload: () -> Unit,
    onRetry: (VideoDownload) -> Unit,
    onRemove: (VideoDownload) -> Unit,
    onDismiss: () -> Unit,
) {
    // Which one it is, is up to when it was opened: it shouldn't turn into the other.
    val hasDownload = remember(isOpen) { download != null }
    DownloadOptionsSheet(
        visible = isOpen && !hasDownload,
        state = options,
        onSelect = {
            onSelect(it)
            onDismiss()
        },
        onRetry = onReload,
        onDismiss = onDismiss,
    )
    DownloadedSheet(isOpen && hasDownload && download != null, download, onRetry, onRemove, onDismiss)
}

/** To download a video: asks for the quality. */
@Composable
private fun BoxScope.DownloadOptionsSheet(
    visible: Boolean,
    state: OptionsState,
    onSelect: (DownloadOption) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) = DownloadSheet(visible, stringResource(R.string.download_title), onDismiss) {
    when (state) {
        OptionsState.Loading -> Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularWavyProgressIndicator() }
        is OptionsState.Failed -> Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                when (val error = state.error) {
                    is AppError.VideoUnavailable -> error.reason ?: stringResource(R.string.cannot_download)
                    else -> error.message()
                },
                style = MaterialTheme.typography.bodyLarge,
            )
            RetryButton(onRetry)
        }
        is OptionsState.Ready -> {
            val free = state.options.freeBytes
            GlassGroup {
                state.options.options.forEachIndexed { index, option ->
                    if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    OptionRow(option, isEnabled = (option.bytes ?: 0) + SPARE_BYTES < free) { onSelect(option) }
                }
            }
            Text(
                stringResource(R.string.free_space, sizeText(free)),
                Modifier.padding(horizontal = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun OptionRow(option: DownloadOption, isEnabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(isEnabled, role = Role.Button, onClick = onClick.felt(Touch.Done))
            .alpha(if (isEnabled) 1f else 0.4f)
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(option.quality.label, style = MaterialTheme.typography.titleMedium)
        option.bytes?.let {
            Text(sizeText(it), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** What can be done about a video that's downloaded, or on its way. */
@Composable
fun BoxScope.DownloadedSheet(
    visible: Boolean,
    download: VideoDownload?,
    onRetry: (VideoDownload) -> Unit,
    onRemove: (VideoDownload) -> Unit,
    onDismiss: () -> Unit,
) = DownloadSheet(visible, download?.video?.title.orEmpty(), onDismiss) {
    if (download == null) return@DownloadSheet
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(download.statusText(), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
        (download.state as? DownloadState.Running)?.let {
            LinearProgressIndicator(progress = { it.progress }, Modifier.fillMaxWidth())
        }
        Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val isGoing = download.state is DownloadState.Running || download.state is DownloadState.Waiting
            TextButton(
                onClick = {
                    onRemove(download)
                    onDismiss()
                }.felt(),
            ) {
                Text(
                    stringResource(if (isGoing) R.string.cancel_download else R.string.remove_download),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (download.state is DownloadState.Failed) {
                Button(
                    onClick = {
                        onRetry(download)
                        onDismiss()
                    }.felt(),
                ) { Text(stringResource(R.string.retry)) }
            }
        }
    }
}

@Composable
private fun BoxScope.DownloadSheet(visible: Boolean, title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    GlassSheet(visible, onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                title,
                Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleLarge,
            )
            content()
        }
    }

/** Like "1080p • 340 MB", or how far it's got. */
@Composable
fun VideoDownload.statusText(): String = when (state) {
    DownloadState.Done -> listOf(info.quality, sizeText(downloadedBytes)).joinToString(" • ")
    is DownloadState.Running ->
        if (totalBytes == null) percentText(state.progress)
        else stringResource(R.string.downloaded_of, percentText(state.progress), sizeText(totalBytes))
    is DownloadState.Waiting -> stringResource(if (state.isOffline) R.string.download_waits_for_network else R.string.download_waits)
    is DownloadState.Failed -> when (val error = state.error) {
        null, AppError.Unknown -> stringResource(R.string.download_failed)
        AppError.Network -> stringResource(R.string.download_interrupted)
        is AppError.VideoUnavailable -> error.reason ?: stringResource(R.string.cannot_download)
    }
}

fun percentText(progress: Float) = "${(progress * 100).roundToInt()}\u00A0%"

@Composable
private fun sizeText(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

/** The phone needs some room itself. */
private const val SPARE_BYTES = 200L * 1024 * 1024
