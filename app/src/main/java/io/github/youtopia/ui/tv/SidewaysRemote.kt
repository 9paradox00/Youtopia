package io.github.youtopia.ui.tv

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.session.R as Media3R
import io.github.youtopia.R
import io.github.youtopia.tv.TvControl
import io.github.youtopia.tv.TvKey
import io.github.youtopia.ui.common.LeftToRight
import io.github.youtopia.ui.common.windowRoom
import io.github.youtopia.ui.glass.GlassButtonSurface
import io.github.youtopia.ui.glass.GlassSurface
import io.github.youtopia.ui.glass.keyGlass
import io.github.youtopia.ui.glass.panelShape
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt

/** Whether the remote control has the layout for a phone turned sideways. It has the name of the TV in it, so there's no bar. */
@Composable
fun isRemoteSideways(): Boolean = windowRoom().run { width > height && isWide }

/** The keys in even rows on the left, the pad at its full height under the right thumb, and the volume between them. */
@Composable
internal fun SidewaysRemote(
    state: TvControl.State, control: TvControl, contentPadding: PaddingValues, onTakeBack: () -> Unit, onSheet: (RemoteSheet) -> Unit,
) {
    val direction = LocalLayoutDirection.current
    val isLow = windowRoom().height < LowHeight
    Row(
        Modifier.fillMaxSize().padding(
            start = contentPadding.calculateStartPadding(direction) + 16.dp,
            // Up to the clock: there's no bar over it.
            top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 6.dp,
            end = contentPadding.calculateEndPadding(direction) + 16.dp,
            bottom = contentPadding.calculateBottomPadding() + 4.dp,
        ),
        Arrangement.spacedBy(14.dp),
    ) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            Column(
                // From edge to edge of the pad beside it, and it scrolls where even that's too low.
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(vertical = Edge),
                if (isLow) Arrangement.SpaceBetween else Arrangement.spacedBy(28.dp, Alignment.CenterVertically),
            ) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    TvName(state, onSheet, Modifier.weight(1f), sidePadding = 4.dp)
                    PowerKey(state, { control.press(TvKey.Power) }, onSheet)
                }
                NowOnTv(state, control)
                PlayerStrip(state, control)
                Tiles(state, control, height = if (isLow) 54.dp else 72.dp, onTakeBack, onSheet)
            }
        }
        UprightVolume(state, control, Modifier.width(48.dp).fillMaxHeight().padding(vertical = Edge))
        Pad(state, control, onSheet, Modifier.weight(0.9f).fillMaxHeight().padding(vertical = Edge))
    }
}

@Composable
private fun PlayerStrip(state: TvControl.State, control: TvControl) = LeftToRight {
    GlassSurface(Modifier.fillMaxWidth().height(56.dp), CircleShape, keyGlass()) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            val (before, after) = playerKeys(state, control)
            before.forEachIndexed { index, key ->
                if (index > 0) Divider()
                StripKey(key)
            }
            PlayPill(state, control)
            after.forEachIndexed { index, key ->
                if (index > 0) Divider()
                StripKey(key)
            }
        }
    }
}

@Composable
private fun Divider() = Box(Modifier.width(1.dp).height(22.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)))

@Composable
private fun RowScope.StripKey(key: RemoteKey) = Box(
    Modifier.weight(1f).fillMaxHeight().clickable(key.isEnabled, role = Role.Button, onClick = key.onClick.felt(Touch.Key)), Alignment.Center,
) {
    val color = LocalContentColor.current.copy(alpha = if (key.isEnabled) 1f else DISABLED)
    Icon(ImageVector.vectorResource(key.icon), stringResource(key.text), Modifier.size(26.dp), tint = color)
}

/** The one that's needed the most, in the colour of the app. */
@Composable
private fun RowScope.PlayPill(state: TvControl.State, control: TvControl) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.weight(1f).fillMaxHeight().padding(vertical = 5.dp).clip(CircleShape)
            .background(if (state.canPlay) colors.primary else colors.onSurface.copy(alpha = 0.08f))
            .clickable(state.canPlay, role = Role.Button, onClick = control::playPause.felt(Touch.Key)),
        Alignment.Center,
    ) {
        AnimatedContent(state.showsPause, label = "play") {
            Icon(
                ImageVector.vectorResource(if (it) Media3R.drawable.media3_icon_pause else Media3R.drawable.media3_icon_play),
                stringResource(if (it) R.string.pause else R.string.play), Modifier.size(30.dp),
                tint = if (state.canPlay) colors.onPrimary else colors.onSurface.copy(alpha = DISABLED),
            )
        }
    }
}

/** All the other keys, of one size and with their names. */
@Composable
private fun Tiles(state: TvControl.State, control: TvControl, height: Dp, onTakeBack: () -> Unit, onSheet: (RemoteSheet) -> Unit) {
    val keys = tvKeys(state, control, onSheet)
    val back = RemoteKey(R.drawable.ic_phone, R.string.tv_take_back, R.string.tv_label_phone, state.playing != null && state.isOn, onTakeBack)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Without the voice the last one takes its place, so that the columns stay even.
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            keys.forEachIndexed { index, key -> Tile(key, height, columns = if (index == keys.lastIndex) COLUMNS - index else 1) }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            (listOf(back) + extraKeys(state, onSheet)).forEach { Tile(it, height) }
        }
    }
}

@Composable
private fun RowScope.Tile(key: RemoteKey, height: Dp, columns: Int = 1) {
    val name = stringResource(key.text)
    GlassButtonSurface(
        key.onClick, Modifier.weight(columns.toFloat()).height(height).semantics { contentDescription = name },
        panelShape(18.dp), keyGlass(), enabled = key.isEnabled, touch = Touch.Key,
    ) {
        val color = LocalContentColor.current.copy(alpha = if (key.isEnabled) 1f else DISABLED)
        Column(Modifier.padding(horizontal = 4.dp).clearAndSetSemantics {}, Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
            Icon(ImageVector.vectorResource(key.icon), contentDescription = null, Modifier.size(22.dp), tint = color)
            val style = MaterialTheme.typography.labelMedium
            Text(
                stringResource(key.label), color = color, maxLines = 1, style = style,
                autoSize = TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = style.fontSize),
            )
        }
    }
}

private const val COLUMNS = 4

/** What scrolls is cut off at its bounds, and the fine line around the glass with it. */
private val Edge = 2.dp
