package io.github.youtopia.ui.video

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.youtopia.R
import io.github.youtopia.data.SkipCategory
import io.github.youtopia.data.Subtitles
import io.github.youtopia.playback.Quality
import io.github.youtopia.playback.Sleep
import io.github.youtopia.playback.UpNext
import io.github.youtopia.playback.Voice
import io.github.youtopia.ui.common.SwitchRow
import io.github.youtopia.ui.glass.GlassGroup
import io.github.youtopia.ui.glass.isDark
import io.github.youtopia.ui.glass.GlassSheet
import io.github.youtopia.ui.glass.panelShape
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt



fun speedText(speed: Float) = "${speed.toString().removeSuffix(".0")}×"

private val SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)

/** Settings of the playing video, on a sheet of glass over it. */
@Composable
fun BoxScope.PlaybackSettingsSheet(
    visible: Boolean,
    qualities: List<Quality>,
    selectedQuality: Quality?,
    playingQuality: Quality?,
    soundOnly: Boolean,
    speed: Float,
    voices: List<Voice>,
    voice: Voice?,
    subtitles: List<Subtitles>,
    shownSubtitles: Subtitles?,
    sleep: Sleep?,
    autoplay: Boolean,
    skipped: Set<SkipCategory>,
    pictureInPicture: Boolean,
    pauseOnLeave: Boolean,
    pauseOnScreenOff: Boolean,
    onQuality: (Quality?) -> Unit,
    onSoundOnly: () -> Unit,
    onSpeed: (Float) -> Unit,
    onVoice: () -> Unit,
    onSubtitles: () -> Unit,
    onSleep: () -> Unit,
    onAutoplay: (Boolean) -> Unit,
    onSkip: () -> Unit,
    onPictureInPicture: (Boolean) -> Unit,
    onPauseOnLeave: (Boolean) -> Unit,
    onPauseOnScreenOff: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    GlassSheet(visible, onDismiss) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.playback_settings),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                style = MaterialTheme.typography.titleLarge,
            )
            if (qualities.isNotEmpty() || soundOnly) {
                GlassGroup {
                    Choice(
                        title = stringResource(R.string.quality),
                        options = listOf(Picture.Auto) + qualities.map(Picture::Of) + Picture.None,
                        selected = when {
                            soundOnly -> Picture.None
                            selectedQuality != null -> Picture.Of(selectedQuality)
                            else -> Picture.Auto
                        },
                        label = {
                            when (it) {
                                is Picture.Of -> it.quality.label
                                Picture.None -> stringResource(R.string.sound_only)
                                Picture.Auto if selectedQuality == null && playingQuality != null && !soundOnly ->
                                    stringResource(R.string.quality_auto_now, playingQuality.label)
                                Picture.Auto -> stringResource(R.string.quality_auto)
                            }
                        },
                        onSelect = {
                            when (it) {
                                is Picture.Of -> onQuality(it.quality)
                                Picture.Auto -> onQuality(null)
                                Picture.None -> onSoundOnly()
                            }
                        },
                    )
                }
            }
            GlassGroup {
                Choice(
                    title = stringResource(R.string.speed),
                    options = SPEEDS,
                    selected = speed,
                    label = { speedText(it) },
                    onSelect = onSpeed,
                )
            }
            GlassGroup {
                if (voices.size > 1) SheetRow(stringResource(R.string.voice), voice?.let { voiceText(it) }.orEmpty(), onVoice)
                if (subtitles.isNotEmpty()) SheetRow(
                    stringResource(R.string.subtitles),
                    shownSubtitles?.name ?: stringResource(R.string.subtitles_off),
                    onSubtitles,
                )
                SheetRow(stringResource(R.string.sleep_timer), sleepText(sleep), onSleep)
                SheetRow(stringResource(R.string.skip_title), skipText(skipped), onSkip)
            }
            GlassGroup {
                SwitchRow(
                    title = stringResource(R.string.autoplay),
                    hint = stringResource(R.string.autoplay_hint, UpNext.COUNTDOWN_MS / 1000),
                    checked = autoplay,
                    onChange = onAutoplay,
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                if (canHavePictureInPicture) SwitchRow(
                    title = stringResource(R.string.picture_in_picture),
                    hint = stringResource(R.string.picture_in_picture_hint),
                    checked = pictureInPicture,
                    onChange = onPictureInPicture,
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SwitchRow(
                    title = stringResource(R.string.pause_on_leave),
                    hint = stringResource(R.string.pause_on_leave_hint),
                    checked = pauseOnLeave,
                    onChange = onPauseOnLeave,
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SwitchRow(
                    title = stringResource(R.string.pause_on_screen_off),
                    hint = stringResource(R.string.pause_on_screen_off_hint),
                    checked = pauseOnScreenOff,
                    onChange = onPauseOnScreenOff,
                )
            }
        }
    }
}

/** What there may be to see. */
private sealed interface Picture {
    data object Auto : Picture
    data class Of(val quality: Quality) : Picture
    data object None : Picture
}

/** Opens a sheet of its own. */
@Composable
private fun SheetRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(panelShape(24.dp)).clickable(role = Role.Button, onClick = onClick.felt()).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
    }
}

@Composable
fun <T> Choice(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    Text(title, Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp), style = MaterialTheme.typography.titleMedium)
    FlowRow(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach {
            FilterChip(
                selected = it == selected,
                onClick = { onSelect(it) }.felt(Touch.Choice),
                label = { Text(label(it)) },
                // One of them, where a chip by itself is a check box.
                modifier = Modifier.semantics { role = Role.RadioButton },
                shape = CircleShape,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = if (isDark) Color.Transparent else Color.White.copy(alpha = 0.8f),
                    labelColor = MaterialTheme.colorScheme.onSurface,
                    selectedContainerColor = if (isDark) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primary,
                    selectedLabelColor = if (isDark) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimary,
                ),
                // The usual colour is lost on glass over something bright.
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = it == selected,
                    borderColor = MaterialTheme.colorScheme.run { if (isDark) onSurface.copy(alpha = 0.3f) else primary.copy(alpha = 0.3f) },
                ),
            )
        }
    }
}
