package io.github.youtopia.ui.tv

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.session.R as Media3R
import io.github.youtopia.R
import io.github.youtopia.tv.TvControl
import io.github.youtopia.ui.common.LeftToRight
import io.github.youtopia.ui.common.SmallCassette
import io.github.youtopia.ui.glass.GlassSurface
import io.github.youtopia.ui.glass.keyGlass
import io.github.youtopia.ui.touch.Touch
import io.github.youtopia.ui.touch.felt

/** A capsule of glass with keys side by side. */
@Composable
private fun Strip(height: Dp, content: @Composable RowScope.() -> Unit) = GlassSurface(Modifier.fillMaxWidth().height(height), CircleShape, keyGlass()) {
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
private fun RowScope.StripKeys(keys: List<RemoteKey>) = keys.forEachIndexed { index, key ->
    if (index > 0) Divider()
    StripKey(key)
}

@Composable
internal fun KeyStrip(keys: List<RemoteKey>, height: Dp) = Strip(height) { StripKeys(keys) }

/** What an ordinary remote control doesn't have, with the way back to the phone in words. */
@Composable
internal fun ExtraStrip(state: TvControl.State, height: Dp, onTakeBack: () -> Unit, onSheet: (RemoteSheet) -> Unit) = Strip(height) {
    val isPlaying = state.playing != null && state.isOn
    val color = LocalContentColor.current.copy(alpha = if (isPlaying) 1f else DISABLED)
    Row(
        Modifier.weight(2f).fillMaxHeight().clickable(isPlaying, role = Role.Button, onClick = onTakeBack.felt(Touch.Press)).padding(start = 16.dp, end = 10.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        Icon(ImageVector.vectorResource(R.drawable.ic_phone), contentDescription = null, Modifier.size(20.dp), tint = color)
        val style = MaterialTheme.typography.labelLarge
        Text(
            stringResource(R.string.tv_take_back), color = color, maxLines = 1, style = style,
            autoSize = TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = style.fontSize),
        )
    }
    Divider()
    StripKeys(extraKeys(state, onSheet))
}

@Composable
internal fun PlayerStrip(state: TvControl.State, control: TvControl, height: Dp) = LeftToRight {
    Strip(height) {
        val (before, after) = playerKeys(state, control)
        StripKeys(before)
        PlayPill(state, control)
        StripKeys(after)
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

/** The one that's needed the most, in the colour of the app. While it isn't known what's on, it's to find that out. */
@Composable
private fun RowScope.PlayPill(state: TvControl.State, control: TvControl) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.weight(1f).fillMaxHeight().padding(vertical = 5.dp).clip(CircleShape)
            .background(if (state.canPlay) colors.primary else colors.onSurface.copy(alpha = 0.08f))
            .clickable(state.canPlay, role = Role.Button, onClick = { if (state.isUnknown) control.ask() else control.playPause() }.felt(Touch.Key)),
        Alignment.Center,
    ) {
        if (state.isAsking) SmallCassette()
        else AnimatedContent(state.showsPause.takeUnless { state.isUnknown }, label = "play") {
            val (icon, text) = when (it) {
                true -> ImageVector.vectorResource(Media3R.drawable.media3_icon_pause) to R.string.pause
                false -> ImageVector.vectorResource(Media3R.drawable.media3_icon_play) to R.string.play
                null -> Icons.Default.Refresh to R.string.tv_ask
            }
            Icon(icon, stringResource(text), Modifier.size(30.dp), tint = if (state.canPlay) colors.onPrimary else colors.onSurface.copy(alpha = DISABLED))
        }
    }
}
