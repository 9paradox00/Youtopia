package io.github.smarttubemobile.ui.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.ui.common.BackButton
import io.github.smarttubemobile.ui.common.CenteredMessage
import io.github.smarttubemobile.ui.common.appViewModel
import io.github.smarttubemobile.ui.feed.Feed

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onVideoClick: (Video) -> Unit,
    viewModel: SearchViewModel = appViewModel { app, saved -> SearchViewModel(app.youTube, saved) },
) {
    val results by viewModel.results.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val isEditing by viewModel.isEditing.collectAsStateWithLifecycle()
    val text = rememberTextFieldState()
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    fun submit(value: String) {
        if (value.isBlank()) return
        text.setTextAndPlaceCursorAtEnd(value.trim())
        focusManager.clearFocus()
        viewModel.submit(value)
    }

    LaunchedEffect(text) { snapshotFlow { text.text.toString() }.collect(viewModel::onTextChanged) }
    LaunchedEffect(Unit) { if (isEditing) focusRequester.requestFocus() }
    // Back from the suggestions leads to the results, if there are any.
    BackHandler(enabled = isEditing && query != null) { submit(query.orEmpty()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    SearchField(
                        state = text,
                        onSearch = { submit(text.text.toString()) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .onFocusChanged { if (it.isFocused && !isEditing) viewModel.startEditing() },
                        onClear = { text.clearText(); focusRequester.requestFocus() },
                    )
                },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (isEditing) {
                LazyColumn(Modifier.fillMaxSize().imePadding()) {
                    items(suggestions) { suggestion ->
                        ListItem(
                            headlineContent = { Text(suggestion) },
                            modifier = Modifier.clickable { submit(suggestion) },
                            leadingContent = { Icon(Icons.Default.Search, contentDescription = null) },
                        )
                    }
                }
            } else {
                // Another query starts from the top.
                key(query) {
                    Feed(
                        state = results,
                        onVideoClick = onVideoClick,
                        onLoadMore = viewModel::loadMore,
                        onRetry = viewModel::retry,
                    ) {
                        CenteredMessage(stringResource(R.string.nothing_found))
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(state: TextFieldState, onSearch: () -> Unit, onClear: () -> Unit, modifier: Modifier) {
    TextField(
        state = state,
        modifier = modifier,
        placeholder = { Text(stringResource(R.string.search_hint)) },
        trailingIcon = {
            if (state.text.isNotEmpty()) {
                IconButton(onClick = onClear) { Icon(Icons.Default.Clear, stringResource(R.string.clear)) }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        onKeyboardAction = { onSearch() },
        lineLimits = TextFieldLineLimits.SingleLine,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}
