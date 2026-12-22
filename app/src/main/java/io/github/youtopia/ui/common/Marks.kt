package io.github.youtopia.ui.common

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.youtopia.R
import io.github.youtopia.data.MarkProblem
import io.github.youtopia.ui.glass.GlassPill
import io.github.youtopia.ui.glass.PillLook
import io.github.youtopia.ui.glass.smoothShape
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt
import io.github.youtopia.ui.touch.play
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest

/** Colourful as long as there's something to do, and then only an outline. */
@Composable
fun SubscribeButton(channelName: String, isSubscribed: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    var isAsking by rememberSaveable { mutableStateOf(false) }
    if (isAsking) UnsubscribeDialog(channelName, onConfirm = { onChange(false) }, onDismiss = { isAsking = false })
    GlassPill(
        { if (isSubscribed) isAsking = true else onChange(true) },
        modifier,
        color = if (isSubscribed) null else colors.primary,
        look = if (isSubscribed) PillLook.Outline else PillLook.Flat,
        sidePadding = 14.dp,
        touch = if (isSubscribed) Touch.Press else Touch.Done,
    ) {
        if (isSubscribed) Icon(Icons.Default.Check, contentDescription = null, Modifier.size(16.dp), colors.onSurfaceVariant)
        Text(
            stringResource(if (isSubscribed) R.string.subscribed else R.string.subscribe),
            color = if (isSubscribed) colors.onSurfaceVariant else colors.onPrimary,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
    }
}

/** One tap by mistake shouldn't cost a subscription. */
@Composable
private fun UnsubscribeDialog(channelName: String, onConfirm: () -> Unit, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    confirmButton = {
        TextButton(
            {
                onConfirm()
                onDismiss()
            }.felt(Touch.Off),
        ) { Text(stringResource(R.string.unsubscribe), color = MaterialTheme.colorScheme.error) }
    },
    dismissButton = { TextButton(onDismiss.felt()) { Text(stringResource(R.string.cancel)) } },
    text = { Text(stringResource(R.string.unsubscribe_question, channelName), style = MaterialTheme.typography.titleMedium) },
    shape = smoothShape(32.dp),
    textContentColor = MaterialTheme.colorScheme.onSurface,
)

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
    val haptic by rememberUpdatedState(LocalHapticFeedback.current)
    if (isEnabled) LaunchedEffect(problems) {
        // Another tap doesn't have to wait for the previous message to go.
        problems.collectLatest {
            // Apart from the press itself.
            delay(REFUSAL_DELAY_MS)
            haptic.play(Touch.Refused)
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

private const val REFUSAL_DELAY_MS = 120L
