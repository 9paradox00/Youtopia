package io.github.smarttubemobile.ui.video

import androidx.annotation.OptIn
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.state.observeState
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.Subtitles
import io.github.smarttubemobile.playback.phoneLanguages
import io.github.smarttubemobile.ui.glass.GlassSheet
import io.github.smarttubemobile.ui.glass.smoothShape
import io.github.smarttubemobile.ui.touch.Touch
import io.github.smarttubemobile.ui.touch.felt
import java.util.Locale
import kotlinx.coroutines.flow.Flow

/**
 * What's being said, in letters that grow with the picture and with the phone's text size.
 *
 * @param bottom how much of the picture's bottom is taken
 */
@Composable
fun SubtitlesOverPicture(player: Player, modifier: Modifier, bottom: Dp) {
    val cues = rememberCues(player)
    val space by animateDpAsState(bottom)
    BoxWithConstraints(modifier) {
        val fontScale = LocalDensity.current.fontScale.coerceIn(0.85f, 1.5f)
        val size = (minOf(maxHeight, maxWidth * 9 / 16) * 0.052f).coerceIn(15.dp, 30.dp) * fontScale
        val (above, below) = cues.partition { it.isAtTop }
        // Beside a camera cutout there's room enough, and in the middle of the picture it stays.
        val width = Modifier.widthIn(max = maxWidth * 0.86f)
        CueText(above, size, width.align(Alignment.TopCenter).padding(top = ControlsPadding))
        CueText(below, size, width.align(Alignment.BottomCenter).padding(bottom = space))
    }
}

@Composable
private fun CueText(cues: List<Cue>, size: Dp, modifier: Modifier) {
    val text = cues.text().ifEmpty { return }
    val sp = with(LocalDensity.current) { size.toSp() }
    Text(
        text,
        modifier
            .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = Color.White,
        fontSize = sp,
        lineHeight = sp * 1.3f,
        textAlign = TextAlign.Center,
    )
}

/**
 * YouTube fills its automatic subtitles up to two lines with empty ones. Some authors have the same text twice, one over
 * the other, to give it an outline.
 */
internal fun List<Cue>.text(): String = map { cue -> cue.text?.lines().orEmpty().map { it.trim() }.filter { it.isNotEmpty() } }
    .distinct().flatten().joinToString("\n")

/** Someone has moved them out of the way of what's written at the bottom of the picture. */
private val Cue.isAtTop: Boolean
    get() = when (lineType) {
        Cue.LINE_TYPE_FRACTION -> line in 0f..0.4f
        Cue.LINE_TYPE_NUMBER -> line in 0f..5f
        else -> false
    }

@OptIn(UnstableApi::class)
@Composable
private fun rememberCues(player: Player): List<Cue> {
    var cues by remember(player) { mutableStateOf(emptyList<Cue>()) }
    LaunchedEffect(player) { player.observeState(Player.EVENT_CUES) { cues = it.currentCues.cues }.observe() }
    return cues
}

/** @param onSelect null to show none */
@Composable
fun BoxScope.SubtitlesSheet(
    visible: Boolean,
    subtitles: List<Subtitles>,
    shown: Subtitles?,
    onSelect: (Subtitles?) -> Unit,
    onDismiss: () -> Unit,
) = GlassSheet(visible, onDismiss) {
    val (translated, own) = remember(subtitles) {
        val mine = phoneLanguages().map { Locale.forLanguageTag(it).language }
        // What's heard in a dub is a translation as well.
        val (translated, own) = subtitles.partition { it.kind == Subtitles.Kind.Translated || it.kind == Subtitles.Kind.Dub }
        translated.sortedByDescending { Locale.forLanguageTag(it.language).language in mine } to own
    }
    LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
        item { SheetHeading(stringResource(R.string.subtitles)) }
        item { LanguageRow(stringResource(R.string.subtitles_off), isSelected = shown == null) { onSelect(null) } }
        items(own) { LanguageRow(it.name, isSelected = it == shown) { onSelect(it) } }
        if (translated.isNotEmpty()) {
            item { SheetHeading(stringResource(R.string.translated_subtitles)) }
            items(translated) { LanguageRow(it.name, isSelected = it == shown) { onSelect(it) } }
        }
    }
}

@Composable
fun SheetHeading(text: String) =
    Text(text, Modifier.padding(horizontal = 12.dp, vertical = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)

@Composable
fun LanguageRow(name: String, isSelected: Boolean, note: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clip(smoothShape(16.dp))
            .selectable(isSelected, role = Role.RadioButton, onClick = onClick.felt(Touch.Choice))
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            if (note != null) Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        if (isSelected) Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
fun SubtitleMessages(snackbar: SnackbarHostState, refused: Flow<Unit>) {
    val resources = LocalResources.current
    LaunchedEffect(refused) { refused.collect { snackbar.showSnackbar(resources.getString(R.string.subtitles_refused)) } }
}
