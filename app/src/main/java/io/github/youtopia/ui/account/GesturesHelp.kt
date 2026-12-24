package io.github.youtopia.ui.account

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.youtopia.R
import io.github.youtopia.ui.glass.GlassGroup
import io.github.youtopia.ui.video.SheetHeading

/** What can be done by touch alone, with no button to tell of it. */
@Composable
fun GesturesHelp() = Column(
    Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) {
    SheetHeading(stringResource(R.string.gestures))
    Gestures.forEach { (place, gestures) ->
        Text(
            stringResource(place),
            Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp).semantics { heading() },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleSmall,
        )
        GlassGroup { gestures.forEach { GestureRow(it) } }
    }
}

@Composable
private fun GestureRow(gesture: Gesture) = Column(
    // Read out as one.
    Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp, vertical = 10.dp),
) {
    Text(stringResource(gesture.name), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(gesture.effect), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

private class Gesture(@StringRes val name: Int, @StringRes val effect: Int)

private val Gestures = listOf(
    R.string.gestures_lists to listOf(
        Gesture(R.string.gesture_hold, R.string.gesture_card_menu),
        Gesture(R.string.gesture_pull, R.string.gesture_refresh),
    ),
    R.string.gestures_player to listOf(
        Gesture(R.string.gesture_two_taps_side, R.string.gesture_seek),
        Gesture(R.string.gesture_two_fingers_side, R.string.gesture_chapter),
        Gesture(R.string.gesture_hold_rest, R.string.gesture_fast),
        Gesture(R.string.gesture_hold_left, R.string.gesture_back),
        Gesture(R.string.gesture_up, R.string.gesture_up_effect),
        Gesture(R.string.gesture_down, R.string.gesture_down_effect),
        Gesture(R.string.gesture_pinch, R.string.gesture_zoom),
        Gesture(R.string.gesture_seek_bar, R.string.gesture_frames),
    ),
    R.string.mini_player to listOf(
        Gesture(R.string.gesture_drag, R.string.gesture_mini_drag),
        Gesture(R.string.gesture_two_taps_or_pinch, R.string.gesture_mini_size),
        Gesture(R.string.gesture_down, R.string.gesture_mini_close),
    ),
    R.string.shorts to listOf(
        Gesture(R.string.gesture_two_taps, R.string.gesture_like),
        Gesture(R.string.gesture_hold_right_side, R.string.gesture_fast),
        Gesture(R.string.gesture_hold_left_side, R.string.gesture_back),
        Gesture(R.string.gesture_hold_middle, R.string.gesture_short_menu),
    ),
)
