package io.github.youtopia.ui.video

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.youtopia.R
import io.github.youtopia.data.Video
import io.github.youtopia.ui.common.rememberDeviceFling
import io.github.youtopia.ui.feed.VideoRow
import io.github.youtopia.ui.glass.GlassSurface
import io.github.youtopia.ui.touch.felt

/** What the user has queued: how much and what's first, and the way to the others. */
@Composable
fun QueueCard(queued: List<Video>, onClick: () -> Unit, modifier: Modifier = Modifier) {
    GlassSurface(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = stringResource(R.string.open_queue), role = Role.Button, onClick = onClick.felt())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(ImageVector.vectorResource(R.drawable.ic_add_to_queue), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("${stringResource(R.string.queue)} • ${queued.size}", style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.up_next, queued.firstOrNull()?.title.orEmpty()),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

/** The queued videos, over what's under the player. */
@Composable
fun QueuePanel(
    visible: Boolean,
    queued: List<Video>,
    handlesBack: Boolean,
    onVideoClick: (Video) -> Unit,
    onRemove: (Video) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(enabled = visible && handlesBack, onBack = onDismiss)
    InfoPanel(visible, stringResource(R.string.queue), onBack = null, onDismiss) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 12.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
            flingBehavior = rememberDeviceFling(),
        ) {
            items(queued, key = { it.id }) { video ->
                VideoRow(video, onClick = { onVideoClick(video) }, Modifier.animateItem()) {
                    IconButton({ onRemove(video) }.felt()) { Icon(Icons.Default.Close, stringResource(R.string.remove_from_queue)) }
                }
            }
            if (queued.size > 1) item(key = "clear") {
                Box(Modifier.fillMaxWidth().padding(8.dp).animateItem(), Alignment.Center) {
                    TextButton(onClear.felt()) { Text(stringResource(R.string.clear)) }
                }
            }
        }
    }
}
