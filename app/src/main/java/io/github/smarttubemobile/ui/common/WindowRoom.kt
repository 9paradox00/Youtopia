package io.github.smarttubemobile.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * How much room the app's window gives. It's the window that counts, not the device: a tablet's half in split screen is
 * laid out as a phone. The breakpoints are those of Android's window size classes.
 */
@Immutable
data class WindowRoom(val width: Dp, val height: Dp) {
    /** Enough for the navigation to stand at the side: tablets, unfolded phones, phones held sideways. */
    val isWide get() = width >= 600.dp

    /** A phone held sideways, or a low window in split screen. */
    val isLow get() = height < 480.dp

    /** The shape of a video, without room for anything beside it. */
    val isForVideoAlone get() = height < 600.dp && width > height * 1.5f

    val hasTwoPanes get() = width >= 840.dp && !isLow && width > height * 1.2f
}

@Composable
fun windowRoom(): WindowRoom = LocalWindowInfo.current.containerDpSize.let { WindowRoom(it.width, it.height) }

/** Text and forms wider than this are hard to read. */
val MaxTextWidth = 640.dp
