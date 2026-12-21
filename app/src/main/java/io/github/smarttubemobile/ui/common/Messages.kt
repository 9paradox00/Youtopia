package io.github.smarttubemobile.ui.common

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.glass.GlassStyle
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.AppError
import io.github.smarttubemobile.ui.glass.GlassIconButton
import io.github.smarttubemobile.ui.glass.GlassStyles
import io.github.smarttubemobile.ui.glass.GlassSurface

@Composable
fun AppError.message(): String = when (this) {
    AppError.Network -> stringResource(R.string.network_error)
    is AppError.VideoUnavailable -> reason ?: stringResource(R.string.video_unavailable)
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
fun RetryButton(onClick: () -> Unit) = Button(onClick) { Text(stringResource(R.string.retry)) }

/** Round glass, as the other buttons of the floating bars. */
@Composable
fun BackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.Unspecified,
    style: GlassStyle = GlassStyles.Regular,
    size: Dp = 48.dp,
) {
    GlassIconButton(
        icon = Icons.AutoMirrored.Filled.ArrowBack,
        contentDescription = stringResource(R.string.back),
        onClick = onClick,
        modifier = modifier,
        size = size,
        style = style,
        tint = tint.takeOrElse { MaterialTheme.colorScheme.onSurface },
    )
}
