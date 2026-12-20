package io.github.smarttubemobile.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.AppError

@Composable
fun AppError.message(): String = when (this) {
    AppError.Network -> stringResource(R.string.network_error)
    is AppError.VideoUnavailable -> reason ?: stringResource(R.string.video_unavailable)
    AppError.Unknown -> stringResource(R.string.unknown_error)
}

/** A text, and buttons under it, in the middle of the screen. */
@Composable
fun CenteredMessage(
    text: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    actions: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        if (title != null) {
            Text(title, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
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

@Composable
fun RetryButton(onClick: () -> Unit) = Button(onClick) { Text(stringResource(R.string.retry)) }

@Composable
fun BackButton(onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Color.Unspecified) {
    IconButton(onClick, modifier) {
        Icon(
            Icons.AutoMirrored.Filled.ArrowBack,
            stringResource(R.string.back),
            tint = tint.takeOrElse { MaterialTheme.colorScheme.onSurface },
        )
    }
}
