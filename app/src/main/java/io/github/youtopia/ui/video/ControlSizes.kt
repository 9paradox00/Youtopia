package io.github.youtopia.ui.video

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp

/**
 * How large the controls are over a player of some height: small enough over a phone's one not to cover the picture, and
 * easy to hit in full screen or on a tablet. Fingers get 48 dp for the smaller buttons anyway, Compose sees to that.
 */
@Immutable
class ControlSizes(playerHeight: Dp) {
    private val part = ((playerHeight - 250.dp) / 200.dp).coerceIn(0f, 1f)

    val play = lerp(50.dp, 68.dp, part)
    val anotherVideo = lerp(38.dp, 50.dp, part)
    val corner = lerp(48.dp, 52.dp, part)
    val like = lerp(42.dp, 52.dp, part)
    val bar = lerp(36.dp, 44.dp, part)
    val between = lerp(24.dp, 36.dp, part)
    /** Of the picture of the next video, once this one is over. */
    val nextPicture = (playerHeight * 0.26f).coerceIn(48.dp, 104.dp)
    val frameRow = (playerHeight * 0.24f).coerceIn(44.dp, 96.dp)

    /** From the top to below the buttons in the corners. */
    val belowCorners = ControlsPadding * 2 + corner

    /** What there is between them and the button in the middle. */
    val roomBelowCorners = (playerHeight - play) / 2 - ControlsPadding - belowCorners
}
