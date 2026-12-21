package io.github.smarttubemobile.ui.links
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.YouTubeLink
import io.github.smarttubemobile.ui.common.BackButton
import io.github.smarttubemobile.ui.common.CenteredMessage
import io.github.smarttubemobile.ui.common.RetryButton
import io.github.smarttubemobile.ui.common.appViewModel
import io.github.smarttubemobile.ui.common.message
import io.github.smarttubemobile.ui.glass.GlassScreen
import io.github.smarttubemobile.ui.glass.GlassTopBar


/** Shown for the moment it takes to learn what the [link] leads to. */
@Composable
fun LinkScreen(
    link: YouTubeLink,
    onBack: () -> Unit,
    onFound: (LinkTarget) -> Unit,
    viewModel: LinkViewModel = appViewModel { app, _ -> LinkViewModel(app.context, link, app.youTube, app.downloads) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val currentOnFound by rememberUpdatedState(onFound)
    LaunchedEffect(state) { (state as? LinkState.Found)?.let { currentOnFound(it.target) } }

    GlassScreen {
        when (val current = state) {
            is LinkState.Loading, is LinkState.Found -> CircularWavyProgressIndicator(Modifier.align(Alignment.Center))
            is LinkState.NoChannel -> CenteredMessage(stringResource(R.string.channel_not_found)) { RetryButton(viewModel::load) }
            is LinkState.Failed -> CenteredMessage(current.error.message()) { RetryButton(viewModel::load) }
        }
        GlassTopBar(title = null, Modifier.align(Alignment.TopCenter), navigation = { BackButton(onBack) })
    }
}
