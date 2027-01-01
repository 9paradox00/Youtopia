package io.github.youtopia.ui.tv

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.youtopia.R
import io.github.youtopia.appContainer
import io.github.youtopia.tv.KnownTv
import io.github.youtopia.ui.common.SmallCassette
import io.github.youtopia.ui.glass.GlassSheet
import io.github.youtopia.ui.glass.panelShape
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt
import io.github.youtopia.ui.touch.play
import io.github.youtopia.ui.video.SheetHeading
import java.io.IOException
import kotlinx.coroutines.launch

/**
 * Which TV to use. It's always asked, also while there's only one: another may not have answered yet, and somebody may be
 * watching this one.
 *
 * @param canManage whether the saved TVs can be renamed and removed as well: those that aren't in reach are shown for that, too
 * @param current the id of the one that's used now
 */
@Composable
fun BoxScope.TvSheet(visible: Boolean, onSelect: (KnownTv) -> Unit, onDismiss: () -> Unit, canManage: Boolean = false, current: String? = null) {
    val app = LocalContext.current.appContainer
    val context = LocalContext.current
    val state by app.tvs.state.collectAsStateWithLifecycle()
    var isLinking by remember { mutableStateOf(false) }
    var renamed by remember { mutableStateOf<KnownTv?>(null) }
    var isAllowed by remember { mutableStateOf(app.homeNetwork.isAllowed) }
    // Not before Android has asked its own question.
    var isShown by remember { mutableStateOf(false) }

    fun look() {
        isShown = true
        app.tvs.look(isEverywhere = true)
    }
    val asking = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        isAllowed = it
        look()
    }
    LaunchedEffect(visible) {
        isShown = false
        isLinking = false
        renamed = null
        if (!visible) return@LaunchedEffect
        isAllowed = app.homeNetwork.isAllowed
        if (!isAllowed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) asking.launch(Manifest.permission.ACCESS_LOCAL_NETWORK) else look()
    }

    GlassSheet(visible && isShown, onDismiss, Modifier.imePadding()) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 16.dp)) {
            if (isLinking) {
                LinkByCode { tv ->
                    isLinking = false
                    onSelect(tv)
                }
                return@Column
            }
            renamed?.let { tv ->
                Renaming(
                    tv,
                    onRemove = {
                        app.tvs.forget(tv)
                        renamed = null
                    }.takeIf { state.saved.any { it.id == tv.id } },
                ) {
                    app.tvs.rename(tv, it)
                    renamed = null
                }
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SheetHeading(stringResource(R.string.tv_choose)) }
                if (state.isLooking) SmallCassette(Modifier.padding(end = 12.dp))
            }
            val absent = if (canManage) state.saved.filter { tv -> state.inReach.none { it.id == tv.id } } else emptyList()
            (state.inReach + absent).forEach { tv ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val app = if (tv.isSmartTube) SMART_TUBE else stringResource(R.string.tv_youtube_ads)
                    TvRow(R.drawable.ic_tv, tv.title, app, Modifier.weight(1f), isCurrent = tv.id == current, isEnabled = tv !in absent) { onSelect(tv) }
                    if (canManage) IconButton({ renamed = tv }.felt()) { Icon(Icons.Default.Edit, stringResource(R.string.tv_rename), Modifier.size(22.dp)) }
                }
            }
            if (state.inReach.isEmpty()) Hint(
                when {
                    state.isLooking -> stringResource(R.string.tv_looking)
                    !isAllowed -> stringResource(R.string.tv_not_allowed)
                    else -> stringResource(R.string.tv_none) + "\n" + stringResource(R.string.tv_none_hint)
                },
            )
            if (!isAllowed) TextButton(
                { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }.felt(),
            ) { Text(stringResource(R.string.tv_open_settings)) }
            TvRow(R.drawable.ic_link, stringResource(R.string.tv_by_code), stringResource(R.string.tv_by_code_hint)) { isLinking = true }
        }
    }
}

const val SMART_TUBE = "SmartTube"

@Composable
internal fun Hint(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

@Composable
internal fun TvRow(icon: Int, title: String, note: String?, modifier: Modifier = Modifier, isCurrent: Boolean = false, isEnabled: Boolean = true, onClick: () -> Unit) = Row(
    modifier.fillMaxWidth().semantics { if (isCurrent) selected = true }.clip(panelShape(16.dp)).clickable(isEnabled, role = Role.Button, onClick = onClick.felt())
        .alpha(if (isEnabled) 1f else DISABLED).heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(14.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(ImageVector.vectorResource(icon), contentDescription = null, Modifier.size(24.dp))
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (note != null) Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
    if (isCurrent) Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
}

/**
 * @param onRemove null if it isn't saved
 * @param onDone is given what to call it, or nothing for the name it has by itself
 */
@Composable
private fun Renaming(tv: KnownTv, onRemove: (() -> Unit)?, onDone: (String) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val text = rememberTextFieldState(tv.title)
    val done = { onDone(text.text.toString()) }
    SheetHeading(stringResource(R.string.tv_rename))
    Field(text, tv.name, KeyboardType.Text, maxLength = 40, isCode = false, done)
    Hint(stringResource(R.string.tv_rename_hint, tv.name))
    Row(Modifier.align(Alignment.End).padding(end = 4.dp), Arrangement.spacedBy(8.dp)) {
        if (onRemove != null) TextButton(onRemove.felt()) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) }
        Button(done.felt()) { Text(stringResource(R.string.save)) }
    }
}

@Composable
private fun LinkByCode(onLinked: (KnownTv) -> Unit) {
    val tvs = LocalContext.current.appContainer.tvs
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val text = rememberTextFieldState()
    var isGoing by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Int?>(null) }
    fun link() {
        if (isGoing || text.text.none(Char::isDigit)) return
        isGoing = true
        scope.launch {
            val tv = try {
                tvs.link(text.text.toString()).also { if (it == null) problem = R.string.tv_code_wrong }
            } catch (_: IOException) {
                problem = R.string.network_error
                null
            }
            isGoing = false
            haptic.play(if (tv == null) Touch.Refused else Touch.Done)
            if (tv != null) onLinked(tv)
        }
    }
    CodeForm(R.string.tv_by_code, stringResource(R.string.tv_by_code_hint), text, KeyboardType.Number, maxLength = 20, isGoing, problem, ::link)
}

/** @param problem what has gone wrong the last time */
@Composable
internal fun CodeForm(
    title: Int,
    hint: String,
    text: TextFieldState,
    keyboard: KeyboardType,
    maxLength: Int,
    isGoing: Boolean,
    problem: Int?,
    onDone: () -> Unit,
) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    SheetHeading(stringResource(title))
    Hint(hint)
    Field(text, stringResource(R.string.tv_code), keyboard, maxLength, isCode = true, onDone)
    if (problem != null) Text(
        stringResource(problem), Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
    )
    Button(onDone.felt(), Modifier.align(Alignment.End).padding(end = 4.dp), enabled = !isGoing && text.text.isNotBlank()) {
        if (isGoing) SmallCassette() else Text(stringResource(R.string.tv_link))
    }
}

@Composable
internal fun Field(text: TextFieldState, hint: String, keyboard: KeyboardType, maxLength: Int, isCode: Boolean, onDone: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val style = if (isCode) typography.headlineSmall.copy(color = colors.onSurface, textAlign = TextAlign.Center) else typography.bodyLarge.copy(color = colors.onSurface)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BasicTextField(
        state = text,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp).focusRequester(focus).semantics { contentDescription = hint },
        inputTransformation = InputTransformation.maxLength(maxLength),
        textStyle = style,
        keyboardOptions = KeyboardOptions(
            capitalization = if (isCode) KeyboardCapitalization.Characters else KeyboardCapitalization.None,
            autoCorrectEnabled = !isCode, keyboardType = keyboard, imeAction = if (isCode) ImeAction.Done else ImeAction.Send,
        ),
        onKeyboardAction = { onDone() },
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(colors.primary),
        decorator = { field ->
            Box(
                Modifier.background(colors.surfaceBright.copy(alpha = 0.35f), panelShape(20.dp)).heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                if (isCode) Alignment.Center else Alignment.CenterStart,
            ) {
                if (text.text.isEmpty()) Text(hint, color = colors.onSurfaceVariant, style = typography.bodyLarge)
                field()
            }
        },
    )
}
