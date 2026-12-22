package io.github.youtopia.ui.playlists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.youtopia.R
import io.github.youtopia.ui.glass.smoothShape
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt

/** The name of a new playlist, under the heading of a sheet that makes room for the keyboard. */
@Composable
fun ColumnScope.NewPlaylist(onCreate: (String) -> Unit, onCancel: () -> Unit) {
    val text = rememberTextFieldState()
    val focus = remember { FocusRequester() }
    val create = { if (text.text.isNotBlank()) onCreate(text.text.toString().trim()) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    OutlinedTextField(
        state = text,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).focusRequester(focus),
        label = { Text(stringResource(R.string.playlist_title)) },
        inputTransformation = InputTransformation.maxLength(MAX_TITLE),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        onKeyboardAction = { create() },
        lineLimits = TextFieldLineLimits.SingleLine,
        shape = smoothShape(20.dp),
    )
    Row(Modifier.align(Alignment.End).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onCancel.felt()) { Text(stringResource(R.string.cancel)) }
        Button(onClick = create.felt(Touch.Done), enabled = text.text.isNotBlank()) { Text(stringResource(R.string.create)) }
    }
}

private const val MAX_TITLE = 100
