package io.github.youtopia.ui.downloads

import android.Manifest
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.youtopia.R
import io.github.youtopia.appContainer
import io.github.youtopia.data.AppError
import io.github.youtopia.downloads.DownloadOption
import io.github.youtopia.downloads.DownloadOptions
import io.github.youtopia.downloads.DownloadState
import io.github.youtopia.downloads.ExportState
import io.github.youtopia.downloads.KeptCopies
import io.github.youtopia.downloads.VideoDownload
import io.github.youtopia.downloads.mayWriteFiles
import io.github.youtopia.ui.common.Cassette
import io.github.youtopia.ui.common.RetryButton
import io.github.youtopia.ui.common.message
import io.github.youtopia.ui.glass.GlassGroup
import io.github.youtopia.ui.glass.GlassSheet
import io.github.youtopia.ui.glass.QuestionSheet
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt
import kotlin.math.roundToInt


/** What a video can be downloaded in, as far as it's known. */
sealed interface OptionsState {
    data object Loading : OptionsState
    class Ready(val options: DownloadOptions) : OptionsState
    class Failed(val error: AppError) : OptionsState
}

/** What a video can be downloaded in, with the picture and without, or what to do with what's downloaded already. */
@Composable
fun BoxScope.DownloadSheets(
    isOpen: Boolean,
    copies: KeptCopies,
    options: OptionsState,
    onSelect: (DownloadOption) -> Unit,
    onReload: () -> Unit,
    onRetry: (VideoDownload) -> Unit,
    onRemove: (VideoDownload) -> Unit,
    onDismiss: () -> Unit,
) = AskingToRemove(onRemove) { askToRemove ->
    // What's there is up to when it was opened: one shouldn't turn into the other.
    val had = remember(isOpen) { copies }
    val select = { option: DownloadOption ->
        onSelect(option)
        onDismiss()
    }
    val free = (options as? OptionsState.Ready)?.options?.freeBytes ?: 0
    DownloadSheet(isOpen, stringResource(R.string.download_title), onDismiss) {
        if (had.video != null) {
            Kind(stringResource(R.string.download_video))
            copies.video?.let { DownloadActions(it, onRetry, askToRemove, onDismiss) }
        }
        if (had.sound != null) {
            Kind(stringResource(R.string.download_sound))
            copies.sound?.let { DownloadActions(it, onRetry, askToRemove, onDismiss) }
        }
        if (!had.areAll) Options(options, onReload) { ready ->
            if (had.video == null && ready.pictures.isNotEmpty()) {
                Kind(stringResource(R.string.download_video))
                OptionRows(ready.pictures, free, select)
            }
            if (had.sound == null && ready.sound != null) {
                Kind(stringResource(R.string.download_sound))
                OptionRows(listOf(ready.sound), free, select)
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
private fun Kind(text: String) = Text(
    text,
    Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp).semantics { heading() },
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    style = MaterialTheme.typography.titleSmall,
)

@Composable
private fun OptionRows(options: List<DownloadOption>, free: Long, onSelect: (DownloadOption) -> Unit) = GlassGroup {
    options.forEachIndexed { index, option ->
        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        OptionRow(option, isEnabled = (option.bytes ?: 0) + SPARE_BYTES < free) { onSelect(option) }
    }
}

/** Until they're known, says so. */
@Composable
private fun Options(state: OptionsState, onRetry: () -> Unit, content: @Composable (DownloadOptions) -> Unit) {
    when (state) {
        OptionsState.Loading -> Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { Cassette() }
        is OptionsState.Failed -> Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                when (val error = state.error) {
                    is AppError.VideoUnavailable -> error.reason ?: stringResource(R.string.cannot_download)
                    else -> error.message()
                },
                style = MaterialTheme.typography.bodyLarge,
            )
            RetryButton(state.error, onRetry)
        }
        is OptionsState.Ready -> content(state.options)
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
        Text(option.quality?.label ?: stringResource(R.string.only_sound), style = MaterialTheme.typography.titleMedium)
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
) = AskingToRemove(onRemove) { askToRemove ->
    DownloadSheet(visible, download?.video?.title.orEmpty(), onDismiss) {
        if (download != null) DownloadActions(download, onRetry, askToRemove, onDismiss)
    }
}

/** Asks before a finished download is removed, once the sheet it was asked for in is closed. One on its way just stops. */
@Composable
private fun BoxScope.AskingToRemove(onRemove: (VideoDownload) -> Unit, sheet: @Composable BoxScope.(askToRemove: (VideoDownload) -> Unit) -> Unit) {
    var isAsking by remember { mutableStateOf(false) }
    /** Stays after the question is closed, for it to show while it slides away. */
    var toRemove by remember { mutableStateOf<VideoDownload?>(null) }
    sheet {
        if (it.state == DownloadState.Done) {
            toRemove = it
            isAsking = true
        } else {
            onRemove(it)
        }
    }
    QuestionSheet(
        visible = isAsking,
        question = stringResource(R.string.remove_download_title, toRemove?.video?.title.orEmpty()),
        confirm = stringResource(R.string.remove),
        onConfirm = { toRemove?.let(onRemove) },
        onDismiss = { isAsking = false },
        text = stringResource(R.string.remove_download_text),
    )
}

@Composable
private fun DownloadActions(
    download: VideoDownload,
    onRetry: (VideoDownload) -> Unit,
    onRemove: (VideoDownload) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val exports = context.appContainer.exports
    // Refused, it fails, and the sheet says so.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { exports.start(download) }
    val export = exports.states.collectAsStateWithLifecycle().value[download.info.id]
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(download.statusText(), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
        (download.state as? DownloadState.Running)?.let {
            LinearProgressIndicator(progress = { it.progress }, Modifier.fillMaxWidth())
        }
        when (export) {
            is ExportState.Running -> {
                Text(stringResource(R.string.saving_file), style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(progress = { export.progress }, Modifier.fillMaxWidth())
            }
            is ExportState.Done -> Text(stringResource(R.string.file_saved, export.folder), style = MaterialTheme.typography.bodyMedium)
            ExportState.Failed -> Text(stringResource(R.string.file_not_saved), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            null -> Unit
        }
        FlowRow(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            val isGoing = download.state is DownloadState.Running || download.state is DownloadState.Waiting
            // It's being read.
            if (export !is ExportState.Running) TextButton(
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
            if (download.state == DownloadState.Done && (export == null || export == ExportState.Failed)) {
                val save = {
                    if (context.mayWriteFiles()) exports.start(download) else permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }
                Button(save.felt(Touch.Done)) { Text(stringResource(R.string.save_file)) }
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
        null, AppError.NoVideos, AppError.Unknown -> stringResource(R.string.download_failed)
        AppError.Network -> stringResource(R.string.download_interrupted)
        is AppError.VideoUnavailable -> error.reason ?: stringResource(R.string.cannot_download)
    }
}

fun percentText(progress: Float) = "${(progress * 100).roundToInt()}\u00A0%"

@Composable
private fun sizeText(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

/** The phone needs some room itself. */
private const val SPARE_BYTES = 200L * 1024 * 1024
