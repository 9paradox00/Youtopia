package io.github.youtopia.ui.glass

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.youtopia.ui.touch.felt


@Composable
fun GlassSnackbar(data: SnackbarData) {
    GlassSurface(
        Modifier.takesBottom().padding(horizontal = 12.dp).widthIn(max = 560.dp).fillMaxWidth(),
        shape = CircleShape,
        style = denseGlass(),
    ) {
        Row(Modifier.padding(start = 20.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(data.visuals.message, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 5)
            data.visuals.actionLabel?.let { label ->
                TextButton(data::performAction.felt()) { Text(label, style = MaterialTheme.typography.labelLarge) }
            }
        }
    }
}
