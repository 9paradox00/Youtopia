package io.github.youtopia.ui.account

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.youtopia.AppLanguage
import io.github.youtopia.R
import io.github.youtopia.data.Playlist
import io.github.youtopia.data.UserAccount
import io.github.youtopia.playback.UpNext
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
import io.github.youtopia.ui.glass.QuestionSheet
import io.github.youtopia.ui.glass.StatusBarBlur
import io.github.youtopia.ui.glass.canHaveGlass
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
import io.github.youtopia.ui.video.canHavePictureInPicture
import io.github.youtopia.ui.video.skipText


@Composable
fun AccountScreen(
    onBack: () -> Unit,
    onAddAccount: () -> Unit,
    onPlaylistClick: (Playlist) -> Unit,
    onPlaylistsClick: () -> Unit,
    onBlacklistClick: () -> Unit,
    viewModel: AccountViewModel = appViewModel { app, _ -> AccountViewModel(app.accounts, app.settings, app.look) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isLight by viewModel.isLight.collectAsStateWithLifecycle()
    val reduceTransparency by viewModel.reduceTransparency.collectAsStateWithLifecycle()
    val touchFeedback by viewModel.touchFeedback.collectAsStateWithLifecycle()
    val keepHistory by viewModel.keepHistory.collectAsStateWithLifecycle()
    val skipped by viewModel.skipCategories.collectAsStateWithLifecycle()
    val autoplay by viewModel.autoplay.collectAsStateWithLifecycle()
    val shortsAtOnce by viewModel.shortsAtOnce.collectAsStateWithLifecycle()
    val pictureInPicture by viewModel.pictureInPicture.collectAsStateWithLifecycle()
    val pauseOnLeave by viewModel.pauseOnLeave.collectAsStateWithLifecycle()
    val pauseOnScreenOff by viewModel.pauseOnScreenOff.collectAsStateWithLifecycle()
    val homeColumns by viewModel.homeColumns.collectAsStateWithLifecycle()
    var isChoosingSkip by rememberSaveable { mutableStateOf(false) }
    var isChoosingLanguage by remember { mutableStateOf(false) }
    var isRemoving by remember { mutableStateOf(false) }
    var isExplainingLinks by remember { mutableStateOf(false) }
    var isExplainingGestures by rememberSaveable { mutableStateOf(false) }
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
                val liked = stringResource(R.string.liked_videos)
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
                            headlineContent = { Text(liked) },
                            modifier = Modifier.clickable(onClick = { onPlaylistClick(Playlist(Playlist.LIKED, liked)) }.felt()),
                            leadingContent = { Icon(Icons.Outlined.ThumbUp, contentDescription = null) },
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
                    SwitchRow(
                        title = stringResource(R.string.keep_history),
                        hint = stringResource(R.string.keep_history_hint),
                        checked = keepHistory,
                        onChange = viewModel::setKeepHistory,
                    )
                }
            }
            GlassSurface(Modifier.fillMaxWidth()) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.blacklist)) },
                    modifier = Modifier.clickable(onClick = onBlacklistClick.felt()),
                    supportingContent = { Text(stringResource(R.string.blacklist_hint)) },
                    leadingContent = { Icon(ImageVector.vectorResource(R.drawable.ic_not_interested), contentDescription = null) },
                    colors = onGlass(),
                )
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
                        title = stringResource(R.string.autoplay),
                        hint = stringResource(R.string.autoplay_hint, UpNext.COUNTDOWN_MS / 1000),
                        checked = autoplay,
                        onChange = viewModel::setAutoplay,
                    )
                    SwitchRow(
                        title = stringResource(R.string.shorts_at_once),
                        hint = stringResource(R.string.shorts_at_once_hint),
                        checked = shortsAtOnce,
                        onChange = viewModel::setShortsAtOnce,
                    )
                    if (canHavePictureInPicture) SwitchRow(
                        title = stringResource(R.string.picture_in_picture),
                        hint = stringResource(R.string.picture_in_picture_hint),
                        checked = pictureInPicture,
                        onChange = viewModel::setPictureInPicture,
                    )
                    SwitchRow(
                        title = stringResource(R.string.pause_on_leave),
                        hint = stringResource(R.string.pause_on_leave_hint),
                        checked = pauseOnLeave,
                        onChange = viewModel::setPauseOnLeave,
                    )
                    SwitchRow(
                        title = stringResource(R.string.pause_on_screen_off),
                        hint = stringResource(R.string.pause_on_screen_off_hint),
                        checked = pauseOnScreenOff,
                        onChange = viewModel::setPauseOnScreenOff,
                    )
                    LockScreenRow()
                }
            }
            // Older ones ask every time which app is to open a link, and there's nothing to set up.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SectionTitle(stringResource(R.string.links))
                GlassSurface(Modifier.fillMaxWidth()) { LinksRow { isExplainingLinks = true } }
            }
            SectionTitle(stringResource(R.string.appearance))
            GlassSurface(Modifier.fillMaxWidth()) {
                Column {
                    val context = LocalContext.current
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.language)) },
                        modifier = Modifier.clickable(onClick = { isChoosingLanguage = true }.felt()),
                        supportingContent = { Text(remember { AppLanguage.chosen(context) }?.ownName() ?: stringResource(R.string.language_of_phone)) },
                        leadingContent = { Icon(ImageVector.vectorResource(R.drawable.ic_language), contentDescription = null) },
                        colors = onGlass(),
                    )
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
                        title = stringResource(R.string.light_theme),
                        hint = stringResource(R.string.light_theme_hint),
                        checked = isLight,
                        onChange = viewModel::setLight,
                    )
                    if (canHaveGlass) SwitchRow(
                        title = stringResource(R.string.reduce_transparency),
                        hint = stringResource(R.string.reduce_transparency_hint),
                        checked = reduceTransparency,
                        onChange = viewModel::setReduceTransparency,
                    )
                }
            }
            SectionTitle(stringResource(R.string.about))
            GlassSurface(Modifier.fillMaxWidth()) {
                Column {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.gestures)) },
                        modifier = Modifier.clickable(onClick = { isExplainingGestures = true }.felt()),
                        supportingContent = { Text(stringResource(R.string.gestures_hint)) },
                        leadingContent = { Icon(ImageVector.vectorResource(R.drawable.ic_touch), contentDescription = null) },
                        colors = onGlass(),
                    )
                    VersionRow(update, updates::check, onUpdate = { isUpdating = true })
                }
            }
        }
        StatusBarBlur(Modifier.align(Alignment.TopCenter))
        GlassTopBar(
            title = stringResource(R.string.account),
            modifier = Modifier.align(Alignment.TopCenter),
            navigation = { BackButton(onBack) },
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            GlassSheet(isExplainingLinks, onDismiss = { isExplainingLinks = false }) { LinksHelp() }
        }
        GlassSheet(isExplainingGestures, onDismiss = { isExplainingGestures = false }) { GesturesHelp() }
        SkipSheet(isChoosingSkip, skipped, viewModel::setSkip, onDismiss = { isChoosingSkip = false })
        LanguageSheet(isChoosingLanguage, onDismiss = { isChoosingLanguage = false })
        UpdateSheet(isUpdating, update, updates, onDismiss = { isUpdating = false })
        QuestionSheet(
            visible = isRemoving,
            question = stringResource(R.string.remove_account_title, toRemove?.name.orEmpty()),
            confirm = stringResource(R.string.remove),
            onConfirm = { toRemove?.let(viewModel::remove) },
            onDismiss = { isRemoving = false },
            text = stringResource(R.string.remove_account_text),
        )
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

private val HomeCardLabels = listOf(R.string.home_cards_large, R.string.home_cards_medium, R.string.home_cards_small)

/** The glass is the background. */
@Composable
private fun onGlass() = ListItemDefaults.colors(containerColor = Color.Transparent)
