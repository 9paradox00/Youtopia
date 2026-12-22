package io.github.youtopia.ui.glass

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.youtopia.R
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt

/**
 * Asks before something is taken away. The app's own, in place of the system's dialogs.
 *
 * @param confirm what the button that does it says
 * @param text what comes of it, if the question alone doesn't tell
 */
@Composable
fun BoxScope.QuestionSheet(
    visible: Boolean,
    question: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    text: String? = null,
) = GlassSheet(visible, onDismiss) {
    Column(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(question, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        if (text != null) Text(text, style = MaterialTheme.typography.bodyLarge)
        Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onDismiss.felt()) { Text(stringResource(R.string.cancel)) }
            Button(
                onClick = {
                    onConfirm()
                    onDismiss()
                }.felt(Touch.Off),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) { Text(confirm) }
        }
    }
}
