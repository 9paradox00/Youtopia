package io.github.smarttubemobile.ui.video

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.smarttubemobile.R
import io.github.smarttubemobile.playback.Voice
import io.github.smarttubemobile.playback.phoneLanguages
import io.github.smarttubemobile.ui.glass.GlassSheet
import java.util.Locale

/** What the video can be heard in. */
@Composable
fun BoxScope.VoicesSheet(
    visible: Boolean,
    voices: List<Voice>,
    playing: Voice?,
    onSelect: (Voice) -> Unit,
    onDismiss: () -> Unit,
) = GlassSheet(visible, onDismiss) {
    val sorted = remember(voices) {
        val mine = phoneLanguages().map { Locale.forLanguageTag(it).language }
        voices.sortedWith(compareBy({ it.kind != Voice.Kind.Original }, { it.language !in mine }, { it.name() }))
    }
    LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
        item { SheetHeading(stringResource(R.string.voice)) }
        items(sorted) { LanguageRow(it.name(), isSelected = it == playing, note = it.kindText()) { onSelect(it) } }
    }
}

/** Like "Русский, дубляж". */
@Composable
fun voiceText(voice: Voice): String = listOfNotNull(voice.name(), voice.kindText()?.replaceFirstChar { it.lowercase() }).joinToString()

@Composable
private fun Voice.kindText(): String? = when (kind) {
    Voice.Kind.Original -> R.string.voice_original
    Voice.Kind.Dubbed -> R.string.voice_dubbed
    Voice.Kind.DubbedAutomatically -> R.string.voice_dubbed_automatically
    Voice.Kind.Descriptive -> R.string.voice_descriptive
    Voice.Kind.Secondary, null -> null
}?.let { stringResource(it) }
