package io.github.smarttubemobile.ui.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.Channel
import io.github.smarttubemobile.data.Video
import io.github.smarttubemobile.ui.common.BackButton
import io.github.smarttubemobile.ui.common.CenteredMessage
import io.github.smarttubemobile.ui.common.MaxTextWidth
import io.github.smarttubemobile.ui.common.appViewModel
import io.github.smarttubemobile.ui.common.rememberDeviceFling
import io.github.smarttubemobile.ui.common.windowRoom
import io.github.smarttubemobile.ui.feed.Feed
import io.github.smarttubemobile.ui.glass.GlassBar
import io.github.smarttubemobile.ui.glass.GlassBarHeight
import io.github.smarttubemobile.ui.glass.GlassScreen
import io.github.smarttubemobile.ui.glass.GlassSurface
import io.github.smarttubemobile.ui.glass.StatusBarBlur
import io.github.smarttubemobile.ui.glass.denseGlass
import io.github.smarttubemobile.ui.glass.glassBarsPadding
import io.github.smarttubemobile.ui.glass.glassContent
import io.github.smarttubemobile.ui.glass.rememberHidingBarState
import io.github.smarttubemobile.ui.playlists.VideoMenus
import io.github.smarttubemobile.ui.touch.felt

/** @param channel the only one to search in, null for all of YouTube */
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onVideoClick: (Video) -> Unit,
    onSignIn: (hasAccounts: Boolean) -> Unit,
    channel: Channel? = null,
    viewModel: SearchViewModel = appViewModel { app, saved -> SearchViewModel(app.youTube, saved, channel) },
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

    val bar = rememberHidingBarState()
    val padding = glassBarsPadding()
    // The field has to be in sight to type into it.
    LaunchedEffect(isEditing, query) { bar.show() }

    GlassScreen {
        VideoMenus(onSignIn) {
            // Without suggestions the results needn't make room for them.
            if (isEditing && (channel == null || query == null)) {
                Suggestions(suggestions, onClick = ::submit, Modifier.glassContent(), padding)
            } else {
                // Another query starts from the top.
                key(query) {
                    Feed(
                        state = results,
                        onVideoClick = onVideoClick,
                        onLoadMore = viewModel::loadMore,
                        onRetry = viewModel::retry,
                        modifier = Modifier.nestedScroll(bar.nestedScrollConnection).glassContent(),
                        contentPadding = padding,
                    ) {
                        CenteredMessage(stringResource(R.string.nothing_found))
                    }
                }
            }
            StatusBarBlur(Modifier.align(Alignment.TopCenter))
            GlassBar(Modifier.align(Alignment.TopCenter), bar) {
                BackButton(onBack)
                GlassSurface(
                    modifier = Modifier.weight(1f, fill = false).widthIn(max = MaxTextWidth).height(GlassBarHeight),
                    shape = CircleShape,
                    style = denseGlass(),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    SearchField(
                        state = text,
                        hint = channel?.let { stringResource(R.string.search_channel_hint, it.name) } ?: stringResource(R.string.search_hint),
                        onSearch = { submit(text.text.toString()) },
                        onClear = { text.clearText(); focusRequester.requestFocus() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .onFocusChanged { if (it.isFocused && !isEditing) viewModel.startEditing() },
                    )
                }
            }
        }
    }
}

/** What YouTube suggests to search for, on a single piece of glass. */
@Composable
private fun Suggestions(
    suggestions: List<String>,
    onClick: (String) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues,
) {
    Column(
        modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState(), flingBehavior = rememberDeviceFling())
            .padding(contentPadding)
            // In a wide window right under the field.
            .padding(start = if (windowRoom().isWide) 12.dp + GlassBarHeight + 8.dp else 12.dp, end = 12.dp)
            .wrapContentWidth(Alignment.Start)
            .widthIn(max = MaxTextWidth),
    ) {
        if (suggestions.isEmpty()) return@Column
        GlassSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 8.dp)) {
                suggestions.forEach { suggestion ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = { onClick(suggestion) }.felt())
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Default.Search,
                            contentDescription = null,
                            Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(suggestion, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(state: TextFieldState, hint: String, onSearch: () -> Unit, onClear: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface)
    BasicTextField(
        state = state,
        modifier = modifier,
        textStyle = textStyle,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        onKeyboardAction = { onSearch() },
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(colors.primary),
        decorator = { field ->
            Row(Modifier.height(GlassBarHeight).padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), Alignment.CenterStart) {
                    if (state.text.isEmpty()) {
                        Text(hint, style = textStyle.copy(color = colors.onSurfaceVariant), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    field()
                }
                if (state.text.isEmpty()) {
                    Spacer(Modifier.width(20.dp))
                } else {
                    IconButton(onClick = onClear.felt()) { Icon(Icons.Default.Clear, stringResource(R.string.clear)) }
                }
            }
        },
    )
}
