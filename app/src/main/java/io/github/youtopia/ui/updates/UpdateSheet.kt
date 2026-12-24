package io.github.youtopia.ui.updates

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.youtopia.BuildConfig
import io.github.youtopia.R
import io.github.youtopia.ui.downloads.percentText
import io.github.youtopia.ui.glass.GlassSheet
import io.github.youtopia.ui.touch.felt
import io.github.youtopia.updates.UpdateState
import io.github.youtopia.updates.update

/** What's new, and the button that installs it. Closing it stops the download. */
@Composable
fun BoxScope.UpdateSheet(visible: Boolean, state: UpdateState, viewModel: UpdatesViewModel, onDismiss: () -> Unit) {
    val close = {
        viewModel.cancel()
        onDismiss()
    }
    GlassSheet(visible, onDismiss = close) {
        val update = state.update ?: return@GlassSheet
        Column(
            Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.update_to, update.versionName), style = MaterialTheme.typography.titleLarge)
            val notes = update.notesIn(LocalConfiguration.current.locales[0].language)
            if (notes.isNotBlank()) Text(
                notes,
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                when (state) {
                    is UpdateState.Downloading -> stringResource(R.string.downloading_update, percentText(state.progress))
                    is UpdateState.Installing -> stringResource(R.string.installing_update)
                    is UpdateState.Asking -> stringResource(R.string.confirm_update)
                    is UpdateState.Available if state.isFailed -> stringResource(R.string.update_failed)
                    else -> stringResource(R.string.update_hint, Formatter.formatShortFileSize(LocalContext.current, update.downloadBytes(BuildConfig.VERSION_CODE)))
                },
                color = if (state is UpdateState.Available && state.isFailed) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            when (state) {
                is UpdateState.Downloading -> LinearProgressIndicator(progress = { state.progress }, Modifier.fillMaxWidth())
                is UpdateState.Installing -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> {}
            }
            if (state !is UpdateState.Installing) Row(Modifier.align(Alignment.End), Arrangement.spacedBy(8.dp)) {
                val isGoing = state is UpdateState.Downloading || state is UpdateState.Asking
                TextButton(close.felt()) { Text(stringResource(if (isGoing) R.string.cancel else R.string.not_now)) }
                if (!isGoing) Button(viewModel::install.felt()) { Text(stringResource(R.string.update)) }
            }
        }
    }
}

/** The installed version, and whether there's a newer one. */
@Composable
fun VersionRow(state: UpdateState, onCheck: () -> Unit, onUpdate: () -> Unit) {
    val update = state.update
    ListItem(
        headlineContent = { Text(stringResource(R.string.app_name) + " " + BuildConfig.VERSION_NAME) },
        modifier = Modifier.clickable(onClick = (if (update != null) onUpdate else onCheck).felt()),
        supportingContent = {
            Text(
                when {
                    update != null -> stringResource(R.string.update_to, update.versionName)
                    state is UpdateState.Checking -> stringResource(R.string.checking_for_updates)
                    state is UpdateState.UpToDate -> stringResource(R.string.up_to_date)
                    state is UpdateState.Unknown && state.isFailed -> stringResource(R.string.update_check_failed)
                    else -> stringResource(R.string.check_for_updates)
                },
                color = if (update != null) MaterialTheme.colorScheme.primary else Color.Unspecified,
            )
        },
        leadingContent = { Icon(Icons.Default.Info, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}
