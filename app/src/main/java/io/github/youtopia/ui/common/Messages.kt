package io.github.youtopia.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withStarted
import io.github.youtopia.R
import io.github.youtopia.appContainer
import io.github.youtopia.data.AppError
import io.github.youtopia.ui.glass.GlassIconButton
import io.github.youtopia.ui.glass.GlassSurface
import io.github.youtopia.ui.touch.felt
import kotlinx.coroutines.flow.first


@Composable
fun AppError.message(): String = when (this) {
    AppError.Network -> stringResource(R.string.network_error)
    is AppError.VideoUnavailable -> reason ?: stringResource(R.string.video_unavailable)
    AppError.NoVideos -> stringResource(R.string.feed_empty)
    AppError.Unknown -> stringResource(R.string.unknown_error)
}

/** A text, and buttons under it, on glass in the middle of the screen. */
@Composable
fun CenteredMessage(
    text: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    actions: @Composable ColumnScope.() -> Unit = {},
) {
    // Scrolls in a low window.
    Box(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        GlassSurface(Modifier.widthIn(max = 480.dp)) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (title != null) {
                    Text(title, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineSmall)
                }
                Text(
                    text = text,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                )
                actions()
            }
        }
    }
}

@Composable
fun RetryButton(onClick: () -> Unit) = Button(onClick.felt()) { Text(stringResource(R.string.retry)) }

/** Presses itself once the network is back, if that's what was missing. */
@Composable
fun RetryButton(error: AppError, onClick: () -> Unit) {
    RetryButton(onClick)
    if (error != AppError.Network) return
    val isOnline = LocalContext.current.appContainer.isOnline
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentOnClick by rememberUpdatedState(onClick)
    LaunchedEffect(isOnline, lifecycle) {
        isOnline.first { !it }
        isOnline.first { it }
        lifecycle.withStarted { currentOnClick() }
    }
}

/** Round glass, as the other buttons of the floating bars. */
@Composable
fun BackButton(onClick: () -> Unit) = GlassIconButton(
    icon = Icons.AutoMirrored.Filled.ArrowBack,
    contentDescription = stringResource(R.string.back),
    onClick = onClick,
    tint = MaterialTheme.colorScheme.onSurface,
)
