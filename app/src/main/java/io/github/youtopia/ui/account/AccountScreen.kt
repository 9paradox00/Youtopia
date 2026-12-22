package io.github.youtopia.ui.account

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.youtopia.R
import io.github.youtopia.data.Playlist
import io.github.youtopia.data.UserAccount
import io.github.youtopia.settings.SettingsRepository
import io.github.youtopia.ui.common.Avatar
import io.github.youtopia.ui.common.BackButton
import io.github.youtopia.ui.common.LockScreenRow
import io.github.youtopia.ui.common.MaxTextWidth
import io.github.youtopia.ui.common.SwitchRow
import io.github.youtopia.ui.common.appViewModel
import io.github.youtopia.ui.glass.GlassScreen
import io.github.youtopia.ui.glass.GlassSheet
import io.github.youtopia.ui.glass.GlassSurface
import io.github.youtopia.ui.glass.GlassTopBar
import io.github.youtopia.ui.glass.StatusBarBlur
import io.github.youtopia.ui.glass.glassBarsPadding
import io.github.youtopia.ui.glass.glassContent
import io.github.youtopia.ui.links.LinksHelp
import io.github.youtopia.ui.links.LinksRow
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt
import io.github.youtopia.ui.updates.UpdateSheet
import io.github.youtopia.ui.updates.UpdatesViewModel
import io.github.youtopia.ui.updates.VersionRow
import io.github.youtopia.ui.video.Choice
import io.github.youtopia.ui.video.SkipSheet
import io.github.youtopia.ui.video.skipText


@Composable
fun AccountScreen(
    onBack: () -> Unit,
    onAddAccount: () -> Unit,
    onHistoryClick: () -> Unit,
    onPlaylistClick: (Playlist) -> Unit,
    onPlaylistsClick: () -> Unit,
    viewModel: AccountViewModel = appViewModel { app, _ -> AccountViewModel(app.accounts, app.settings) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val reduceTransparency by viewModel.reduceTransparency.collectAsStateWithLifecycle()
    val touchFeedback by viewModel.touchFeedback.collectAsStateWithLifecycle()
    val keepHistory by viewModel.keepHistory.collectAsStateWithLifecycle()
    val skipped by viewModel.skipCategories.collectAsStateWithLifecycle()
    val pauseOnLeave by viewModel.pauseOnLeave.collectAsStateWithLifecycle()
    val turnsWithPhone by viewModel.turnsWithPhone.collectAsStateWithLifecycle()
    val homeColumns by viewModel.homeColumns.collectAsStateWithLifecycle()
    var isChoosingSkip by rememberSaveable { mutableStateOf(false) }
    var isRemoving by remember { mutableStateOf(false) }
    var isExplainingLinks by remember { mutableStateOf(false) }
    val updates = appViewModel { app, _ -> UpdatesViewModel(app.updates, app.settings) }
    val update by updates.state.collectAsStateWithLifecycle()
    var isUpdating by rememberSaveable { mutableStateOf(false) }
    /** Stays after the sheet is closed, for the sheet to show while it slides away. */
    var toRemove by remember { mutableStateOf<UserAccount?>(null) }

    GlassScreen {
        Column(
            modifier = Modifier
                .glassContent()
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(glassBarsPadding())
                .padding(horizontal = 12.dp)
                .wrapContentWidth()
                .widthIn(max = MaxTextWidth),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val current = state ?: return@Column
            GlassSurface(Modifier.fillMaxWidth()) {
                Column {
                    current.accounts.forEach { account ->
                        key(account.id) {
                            AccountRow(account, { viewModel.select(account) }, { toRemove = account; isRemoving = true })
                        }
                    }
                    GuestRow(current.selected == null) { viewModel.select(null) }
                }
            }
            GlassSurface(Modifier.fillMaxWidth()) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.add_account)) },
                    modifier = Modifier.clickable(onClick = onAddAccount.felt()),
                    leadingContent = { Icon(Icons.Default.Add, contentDescription = null) },
                    colors = onGlass(),
                )
            }
            // A guest has none on YouTube.
            if (current.selected != null) {
                val watchLater = stringResource(R.string.watch_later)
                SectionTitle(stringResource(R.string.playlists))
                GlassSurface(Modifier.fillMaxWidth()) {
                    Column {
                        ListItem(
                            headlineContent = { Text(watchLater) },
                            modifier = Modifier.clickable(onClick = { onPlaylistClick(Playlist(Playlist.WATCH_LATER, watchLater)) }.felt()),
                            leadingContent = { Icon(ImageVector.vectorResource(R.drawable.ic_watch_later), contentDescription = null) },
                            colors = onGlass(),
                        )
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.all_playlists)) },
                            modifier = Modifier.clickable(onClick = onPlaylistsClick.felt()),
                            leadingContent = { Icon(ImageVector.vectorResource(R.drawable.ic_playlist), contentDescription = null) },
                            colors = onGlass(),
                        )
                    }
                }
                SectionTitle(stringResource(R.string.history))
                GlassSurface(Modifier.fillMaxWidth()) {
                    Column {
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.open_history)) },
                            modifier = Modifier.clickable(onClick = onHistoryClick.felt()),
                            leadingContent = { Icon(ImageVector.vectorResource(R.drawable.ic_history), contentDescription = null) },
                            colors = onGlass(),
                        )
                        SwitchRow(
                            title = stringResource(R.string.keep_history),
                            hint = stringResource(R.string.keep_history_hint),
                            checked = keepHistory,
                            onChange = viewModel::setKeepHistory,
                        )
                    }
                }
            }
            SectionTitle(stringResource(R.string.playback))
            GlassSurface(Modifier.fillMaxWidth()) {
                Column {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.skip_title)) },
                        modifier = Modifier.clickable(onClick = { isChoosingSkip = true }.felt()),
                        supportingContent = { Text(skipText(skipped)) },
                        leadingContent = { Icon(ImageVector.vectorResource(R.drawable.ic_fast_forward), contentDescription = null) },
                        colors = onGlass(),
                    )
                    SwitchRow(
                        title = stringResource(R.string.pause_on_leave),
                        hint = stringResource(R.string.pause_on_leave_hint),
                        checked = pauseOnLeave,
                        onChange = viewModel::setPauseOnLeave,
                    )
                    SwitchRow(
                        title = stringResource(R.string.turns_with_phone),
                        hint = stringResource(R.string.turns_with_phone_hint),
                        checked = turnsWithPhone,
                        onChange = viewModel::setTurnsWithPhone,
                    )
                    LockScreenRow()
                }
            }
            SectionTitle(stringResource(R.string.links))
            GlassSurface(Modifier.fillMaxWidth()) { LinksRow { isExplainingLinks = true } }
            SectionTitle(stringResource(R.string.appearance))
            GlassSurface(Modifier.fillMaxWidth()) {
                Column {
                    Choice(
                        title = stringResource(R.string.home_cards),
                        options = (1..SettingsRepository.MAX_HOME_COLUMNS).toList(),
                        selected = homeColumns,
                        label = { stringResource(HomeCardLabels[it - 1]) },
                        onSelect = viewModel::setHomeColumns,
                    )
                    SwitchRow(
                        title = stringResource(R.string.touch_feedback),
                        hint = stringResource(R.string.touch_feedback_hint),
                        checked = touchFeedback,
                        onChange = viewModel::setTouchFeedback,
                    )
                    SwitchRow(
                        title = stringResource(R.string.reduce_transparency),
                        hint = stringResource(R.string.reduce_transparency_hint),
                        checked = reduceTransparency,
                        onChange = viewModel::setReduceTransparency,
                    )
                }
            }
            SectionTitle(stringResource(R.string.about))
            GlassSurface(Modifier.fillMaxWidth()) { VersionRow(update, updates::check, onUpdate = { isUpdating = true }) }
        }
        StatusBarBlur(Modifier.align(Alignment.TopCenter))
        GlassTopBar(
            title = stringResource(R.string.account),
            modifier = Modifier.align(Alignment.TopCenter),
            navigation = { BackButton(onBack) },
        )
        GlassSheet(isExplainingLinks, onDismiss = { isExplainingLinks = false }) { LinksHelp() }
        SkipSheet(isChoosingSkip, skipped, viewModel::setSkip, onDismiss = { isChoosingSkip = false })
        UpdateSheet(isUpdating, update, updates, onDismiss = { isUpdating = false })
        GlassSheet(isRemoving, onDismiss = { isRemoving = false }) {
            toRemove?.let { account ->
                RemoveAccount(
                    account = account,
                    onRemove = {
                        viewModel.remove(account)
                        isRemoving = false
                    },
                    onCancel = { isRemoving = false },
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, Modifier.padding(start = 16.dp, top = 12.dp), style = MaterialTheme.typography.titleLarge)
}

@Composable
private fun AccountRow(account: UserAccount, onSelect: () -> Unit, onRemove: () -> Unit) {
    ListItem(
        headlineContent = { Text(account.name) },
        modifier = Modifier.selectable(account.isSelected, role = Role.RadioButton, onClick = onSelect.felt(Touch.Choice)),
        overlineContent = if (account.isSelected) {
            { Text(stringResource(R.string.current_account), color = MaterialTheme.colorScheme.primary) }
        } else null,
        supportingContent = account.email?.let { { Text(it) } },
        leadingContent = { Avatar(account.avatarUrl, contentDescription = null, size = 48.dp) },
        trailingContent = {
            IconButton(onRemove.felt()) { Icon(Icons.Default.Delete, stringResource(R.string.remove_account)) }
        },
        colors = onGlass(),
    )
}

@Composable
private fun GuestRow(isSelected: Boolean, onSelect: () -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(R.string.no_account)) },
        modifier = Modifier.selectable(isSelected, role = Role.RadioButton, onClick = onSelect.felt(Touch.Choice)),
        supportingContent = { Text(stringResource(R.string.no_account_hint)) },
        leadingContent = { Avatar(url = null, contentDescription = null, size = 48.dp) },
        trailingContent = if (isSelected) {
            { Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
        } else null,
        colors = onGlass(),
    )
}

@Composable
private fun RemoveAccount(account: UserAccount, onRemove: () -> Unit, onCancel: () -> Unit) {
    Column(
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.remove_account_title, account.name), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.remove_account_text), style = MaterialTheme.typography.bodyLarge)
        Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onCancel.felt()) { Text(stringResource(R.string.cancel)) }
            Button(
                onClick = onRemove.felt(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) { Text(stringResource(R.string.remove)) }
        }
    }
}

private val HomeCardLabels = listOf(R.string.home_cards_large, R.string.home_cards_medium, R.string.home_cards_small)

/** The glass is the background. */
@Composable
private fun onGlass() = ListItemDefaults.colors(containerColor = Color.Transparent)
