package io.github.youtopia.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

/** The account's picture, or a generic one without an account. */
@Composable
fun Avatar(url: String?, contentDescription: String?, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    if (url == null) {
        Icon(Icons.Default.AccountCircle, contentDescription, modifier.size(size))
    } else {
        AsyncImage(
            model = url,
            contentDescription = contentDescription,
            modifier = modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
            error = rememberVectorPainter(Icons.Default.AccountCircle),
            contentScale = ContentScale.Crop,
        )
    }
}
