package io.github.youtopia.ui.search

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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.youtopia.R
import io.github.youtopia.data.Channel
import io.github.youtopia.data.Video
import io.github.youtopia.ui.common.BackButton
import io.github.youtopia.ui.common.CenteredMessage
import io.github.youtopia.ui.common.MaxTextWidth
import io.github.youtopia.ui.common.appViewModel
import io.github.youtopia.ui.common.rememberDeviceFling
import io.github.youtopia.ui.common.windowRoom
import io.github.youtopia.ui.feed.Feed
import io.github.youtopia.ui.glass.GlassBar
import io.github.youtopia.ui.glass.GlassBarHeight
import io.github.youtopia.ui.glass.GlassScreen
import io.github.youtopia.ui.glass.GlassSurface
import io.github.youtopia.ui.glass.QuestionSheet
import io.github.youtopia.ui.glass.StatusBarBlur
import io.github.youtopia.ui.glass.denseGlass
import io.github.youtopia.ui.glass.glassBarsPadding
import io.github.youtopia.ui.glass.glassContent
import io.github.youtopia.ui.glass.rememberHidingBarState
import io.github.youtopia.ui.playlists.VideoMenus
import io.github.youtopia.ui.touch.felt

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
    val past by viewModel.past.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val isEditing by viewModel.isEditing.collectAsStateWithLifecycle()
    val text = rememberTextFieldState()
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var isForgetting by remember { mutableStateOf(false) }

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
                if (text.text.isBlank()) {
                    Suggestions(
                        past,
                        onClick = ::submit,
                        Modifier.glassContent(),
                        padding,
                        onForget = viewModel::forget,
                        onForgetAll = {
                            // The question would be under the keyboard.
                            focusManager.clearFocus()
                            isForgetting = true
                        },
                    )
                } else {
                    Suggestions(suggestions, onClick = ::submit, Modifier.glassContent(), padding)
                }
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
        QuestionSheet(
            visible = isForgetting,
            question = stringResource(R.string.clear_searches_title),
            confirm = stringResource(R.string.clear),
            onConfirm = viewModel::forgetAll,
            onDismiss = { isForgetting = false },
            text = stringResource(R.string.clear_searches_text),
        )
    }
}

/**
 * What YouTube suggests to search for, on a single piece of glass, or what was searched for before.
 *
 * @param onForget null if they aren't the user's own
 */
@Composable
private fun Suggestions(
    suggestions: List<String>,
    onClick: (String) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues,
    onForget: ((String) -> Unit)? = null,
    onForgetAll: () -> Unit = {},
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
                if (onForget != null) Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.past_searches),
                        Modifier.weight(1f).semantics { heading() },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    TextButton(onForgetAll.felt()) { Text(stringResource(R.string.clear)) }
                }
                suggestions.forEach { suggestion ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = { onClick(suggestion) }.felt())
                            .heightIn(min = 48.dp)
                            .padding(start = 20.dp, end = if (onForget == null) 20.dp else 8.dp)
                            .padding(vertical = if (onForget == null) 8.dp else 0.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (onForget == null) Icons.Default.Search else ImageVector.vectorResource(R.drawable.ic_history),
                            contentDescription = null,
                            Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(suggestion, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        if (onForget != null) IconButton({ onForget(suggestion) }.felt()) {
                            Icon(
                                Icons.Default.Clear,
                                stringResource(R.string.forget_search, suggestion),
                                Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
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
