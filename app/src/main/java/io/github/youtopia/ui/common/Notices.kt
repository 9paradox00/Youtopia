package io.github.youtopia.ui.common

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.youtopia.AppLanguage
import io.github.youtopia.ui.glass.GlassSnackbar
import io.github.youtopia.ui.glass.LocalPlainPanels
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * What the app has to say whatever screen is open, in place of the system's toasts. While the app is away it waits
 * until the user is back.
 */
class Notices(private val context: Context) {
    private val channel = Channel<String>(capacity = 3, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val texts: Flow<String> = channel.receiveAsFlow()

    fun tell(text: String) {
        channel.trySend(text)
    }

    fun tell(@StringRes text: Int) = tell(AppLanguage.of(context).getString(text))
}

/** Shows the [notices] over all the screens. */
@Composable
fun BoxScope.NoticesHost(notices: Notices) {
    val snackbar = remember { SnackbarHostState() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(notices, lifecycle) {
        // Not in the small window over other apps, which has no room for them.
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            notices.texts.collect { snackbar.showSnackbar(it, duration = SnackbarDuration.Long) }
        }
    }
    // Glass belongs to a screen and only sees what's on it, while these are over all of them.
    CompositionLocalProvider(LocalPlainPanels provides true, LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp),
        ) { GlassSnackbar(it) }
    }
}
