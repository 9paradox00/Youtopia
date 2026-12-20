package io.github.smarttubemobile.ui.video

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.smarttubemobile.R
import io.github.smarttubemobile.playback.Quality

private val SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaybackSettingsSheet(
    qualities: List<Quality>,
    selectedQuality: Quality?,
    speed: Float,
    skipSponsors: Boolean,
    pictureInPicture: Boolean,
    onQuality: (Quality?) -> Unit,
    onSpeed: (Float) -> Unit,
    onSkipSponsors: (Boolean) -> Unit,
    onPictureInPicture: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (qualities.isNotEmpty()) {
                Choice(
                    title = stringResource(R.string.quality),
                    options = listOf(null) + qualities,
                    selected = selectedQuality,
                    label = { it?.label ?: stringResource(R.string.quality_auto) },
                    onSelect = onQuality,
                )
            }
            Choice(
                title = stringResource(R.string.speed),
                options = SPEEDS,
                selected = speed,
                label = { "${it.toString().removeSuffix(".0")}×" },
                onSelect = onSpeed,
            )
            SwitchRow(
                title = stringResource(R.string.skip_sponsors),
                hint = stringResource(R.string.skip_sponsors_hint),
                checked = skipSponsors,
                onChange = onSkipSponsors,
            )
            SwitchRow(
                title = stringResource(R.string.picture_in_picture),
                hint = stringResource(R.string.picture_in_picture_hint),
                checked = pictureInPicture,
                onChange = onPictureInPicture,
            )
        }
    }
}

@Composable
private fun SwitchRow(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
private fun <T> Choice(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach {
            FilterChip(selected = it == selected, onClick = { onSelect(it) }, label = { Text(label(it)) })
        }
    }
}
