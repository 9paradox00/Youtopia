package io.github.smarttubemobile.ui.video

import android.os.SystemClock
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withStarted
import io.github.smarttubemobile.R
import io.github.smarttubemobile.playback.Sleep
import io.github.smarttubemobile.ui.glass.GlassSheet
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow

private val MINUTES = listOf(10, 15, 20, 30, 45, 60, 90)

/** How much longer one who's still awake gets. */
private const val MORE_MINUTES = 15

/** When the video is to stop by itself. */
@Composable
fun BoxScope.SleepSheet(visible: Boolean, sleep: Sleep?, isLive: Boolean, onSelect: (Sleep?) -> Unit, onDismiss: () -> Unit) =
    GlassSheet(visible, onDismiss) {
        LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
            item { SheetHeading(stringResource(R.string.sleep_timer)) }
            item { LanguageRow(stringResource(R.string.sleep_off), isSelected = sleep == null) { onSelect(null) } }
            // Nobody knows when a live stream ends.
            if (!isLive) item { LanguageRow(stringResource(R.string.sleep_at_end), isSelected = sleep == Sleep.AtEnd) { onSelect(Sleep.AtEnd) } }
            items(MINUTES) { minutes ->
                val set = (sleep as? Sleep.After)?.takeIf { it.minutes == minutes }
                LanguageRow(stringResource(R.string.minutes, minutes), isSelected = set != null, note = set?.let { sleepText(it) }) {
                    onSelect(Sleep.After(minutes))
                }
            }
        }
    }

/** Like "12 min left". */
@Composable
fun sleepText(sleep: Sleep?): String = when (sleep) {
    null -> stringResource(R.string.sleep_off)
    Sleep.AtEnd -> stringResource(R.string.sleep_at_end)
    is Sleep.After -> {
        val minutes by produceState(minutesUntil(sleep.atMs), sleep) {
            while (true) {
                value = minutesUntil(sleep.atMs)
                delay(1_000.milliseconds)
            }
        }
        stringResource(R.string.sleep_left, minutes)
    }
}

/** A minute that has begun counts as a whole one. */
private fun minutesUntil(atMs: Long): Int = ((atMs - SystemClock.elapsedRealtime() + 59_999) / 60_000).toInt().coerceAtLeast(1)

/** Tells why the video has stopped, once the screen is in sight. */
@Composable
fun SleepMessages(snackbar: SnackbarHostState, slept: Flow<Unit>, onMore: (minutes: Int) -> Unit) {
    val resources = LocalResources.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val more by rememberUpdatedState(onMore)
    LaunchedEffect(slept, lifecycle) {
        slept.collect {
            lifecycle.withStarted {}
            val result = snackbar.showSnackbar(
                message = resources.getString(R.string.slept),
                actionLabel = resources.getString(R.string.sleep_more, MORE_MINUTES),
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) more(MORE_MINUTES)
        }
    }
}
