package io.github.smarttubemobile.ui.common

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.MarkProblem
import io.github.smarttubemobile.ui.glass.GlassPill
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest

/** Colourful as long as there's something to do. */
@Composable
fun SubscribeButton(isSubscribed: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    GlassPill({ onChange(!isSubscribed) }, modifier, color = if (isSubscribed) null else colors.primary) {
        Text(
            stringResource(if (isSubscribed) R.string.subscribed else R.string.subscribe),
            color = if (isSubscribed) colors.onSurface else colors.onPrimary,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
    }
}

/** Tells why a like or a subscription hasn't been left. */
@Composable
fun MarkMessages(
    snackbar: SnackbarHostState,
    problems: Flow<MarkProblem>,
    isEnabled: Boolean,
    onSignIn: (hasAccounts: Boolean) -> Unit,
) {
    val resources = LocalResources.current
    val signIn by rememberUpdatedState(onSignIn)
    if (isEnabled) LaunchedEffect(problems) {
        // Another tap doesn't have to wait for the previous message to go.
        problems.collectLatest {
            when (it) {
                MarkProblem.NotSaved -> snackbar.showSnackbar(resources.getString(R.string.mark_not_saved))
                is MarkProblem.SignInNeeded -> {
                    val result = snackbar.showSnackbar(
                        message = resources.getString(R.string.mark_needs_account),
                        actionLabel = resources.getString(R.string.sign_in_action),
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) signIn(it.hasAccounts)
                }
            }
        }
    }
}
