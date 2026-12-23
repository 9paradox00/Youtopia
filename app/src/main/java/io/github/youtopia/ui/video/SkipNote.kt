package io.github.youtopia.ui.video

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.youtopia.R
import io.github.youtopia.data.SkipSegment
import io.github.youtopia.ui.glass.GlassButtonSurface
import io.github.youtopia.ui.glass.GlassStyles
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest

/** What has just been skipped in the video, for as long as it's told about. */
class JustSkipped {
    /** Which video it was in: the next one may begin meanwhile. */
    private var inVideo by mutableStateOf<String?>(null)
    private var segment by mutableStateOf<SkipSegment?>(null)

    fun of(videoId: String): SkipSegment? = segment.takeIf { inVideo == videoId }

    fun clear() {
        segment = null
    }

    suspend fun follow(skipped: Flow<SkipSegment>, videoId: () -> String?, timeoutMs: Long) = skipped.collectLatest {
        inVideo = videoId()
        segment = it
        delay(timeoutMs)
        segment = null
    }
}

@Composable
fun rememberJustSkipped(skipped: Flow<SkipSegment>, videoId: () -> String?): JustSkipped {
    val just = remember { JustSkipped() }
    val currentVideoId by rememberUpdatedState(videoId)
    // Some need longer to read it and to find the button, which there's a setting for in the system.
    val timeoutMs = LocalAccessibilityManager.current
        ?.calculateRecommendedTimeoutMillis(NOTE_MS, containsText = true, containsControls = true)
        ?: NOTE_MS
    LaunchedEffect(skipped, timeoutMs) { just.follow(skipped, { currentVideoId() }, timeoutMs) }
    return just
}

/** Tells what has been skipped, small enough not to get in the way. A tap goes back to it. */
@Composable
fun SkipNote(skipped: SkipSegment?, onUndo: (SkipSegment) -> Unit, modifier: Modifier = Modifier) {
    // Goes on being shown while it fades out.
    var shown by remember { mutableStateOf(skipped) }
    if (skipped != null) shown = skipped
    AnimatedVisibility(skipped != null, modifier, enter = fadeIn(), exit = fadeOut()) {
        shown?.let { segment ->
            GlassButtonSurface(
                { onUndo(segment) },
                Modifier.height(SkipNoteHeight).semantics { liveRegion = LiveRegionMode.Polite },
                style = GlassStyles.Clear,
            ) {
                Row(
                    // Clear glass alone wouldn't keep it readable over a bright picture.
                    Modifier.fillMaxHeight().background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.skipped, stringResource(segment.category.title)),
                        Modifier.weight(1f, fill = false),
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        stringResource(R.string.undo),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

val SkipNoteHeight = 30.dp

private const val NOTE_MS = 5_000L
