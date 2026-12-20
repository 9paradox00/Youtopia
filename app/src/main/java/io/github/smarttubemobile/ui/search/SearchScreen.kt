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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.ui.feed.Feed
import io.github.smarttubemobile.ui.feed.FeedMessage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onVideoClick: (Video) -> Unit,
    snackbarHost: @Composable () -> Unit,
    viewModel: SearchViewModel = viewModel(factory = SearchViewModel.Factory),
) {
    val results by viewModel.results.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    /** What the results are for. */
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    var isEditing by rememberSaveable { mutableStateOf(true) }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    fun edit(value: TextFieldValue) {
        if (value.text != text.text) viewModel.suggest(value.text)
        text = value
    }

    fun submit(newQuery: String) {
        val trimmed = newQuery.trim()
        if (trimmed.isEmpty()) return
        text = TextFieldValue(trimmed, TextRange(trimmed.length))
        query = trimmed
        isEditing = false
        focusManager.clearFocus()
    }

    LaunchedEffect(query) { query?.let(viewModel::search) }
    LaunchedEffect(Unit) {
        if (isEditing) {
            viewModel.suggest(text.text)
            focusRequester.requestFocus()
        }
    }

    // Back from the suggestions leads to the results, if there are any.
    BackHandler(enabled = isEditing && query != null) { submit(query.orEmpty()) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
                title = {
                    TextField(
                        value = text,
                        onValueChange = ::edit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .onFocusChanged {
                                if (it.isFocused && !isEditing) {
                                    isEditing = true
                                    viewModel.suggest(text.text)
                                }
                            },
                        placeholder = { Text(stringResource(R.string.search_hint)) },
                        trailingIcon = {
                            if (text.text.isNotEmpty()) {
                                IconButton(onClick = { edit(TextFieldValue()); focusRequester.requestFocus() }) {
                                    Icon(Icons.Default.Clear, stringResource(R.string.clear))
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { submit(text.text) }),
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                        ),
                    )
                },
            )
        },
        snackbarHost = snackbarHost,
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
                // A new query starts from the top.
                key(query) {
                    Feed(
                        state = results,
                        onVideoClick = onVideoClick,
                        onLoadMore = viewModel::loadMore,
                        onRetry = viewModel::retry,
                    ) {
                        FeedMessage(stringResource(R.string.nothing_found))
                    }
                }
            }
        }
    }
}
