package io.github.smarttubemobile.ui.video

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.math.abs

/** The size of the picture in full screen, changed with two fingers, and which part of it is seen. */
@Stable
class PictureZoom {
    /** 1 is the whole picture. */
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    private var view = Size.Zero
    private var picture = Size.Zero

    val isZoomed: Boolean get() = scale > 1f

    /** Nothing but the picture is left on the screen at this one. */
    val fillingScale: Float
        get() = if (picture.isEmpty()) 1f else maxOf(view.width / picture.width, view.height / picture.height)
    val isFilling: Boolean get() = isZoomed && abs(scale / fillingScale - 1) < 0.001f

    /** @param videoRatio the width of the video divided by its height */
    fun fit(view: Size, videoRatio: Float) {
        if (view.isEmpty() || videoRatio <= 0) return
        val new = if (view.width / view.height > videoRatio) {
            Size(view.height * videoRatio, view.height)
        } else {
            Size(view.width, view.width / videoRatio)
        }
        if (view == this.view && new == picture) return
        this.view = view
        picture = new
        reset()
    }

    /** What's between the fingers stays there. */
    fun change(center: Offset, pan: Offset, zoom: Float) {
        val from = scale
        scale = (scale * zoom).coerceIn(1f, MAX_SCALE)
        val point = center - Offset(view.width / 2, view.height / 2)
        offset = limited(offset * (scale / from) + point * (1 - scale / from) + pan)
    }

    /** Sizes close to the whole picture and to the whole screen are taken for them. */
    fun settle() {
        when {
            scale < 1.05f -> scale = 1f
            fillingScale > 1.01f && abs(scale / fillingScale - 1) < 0.08f -> scale = fillingScale
        }
        offset = limited(offset)
    }

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    private fun limited(offset: Offset): Offset {
        val x = ((picture.width * scale - view.width) / 2).coerceAtLeast(0f)
        val y = ((picture.height * scale - view.height) / 2).coerceAtLeast(0f)
        return Offset(offset.x.coerceIn(-x, x), offset.y.coerceIn(-y, y))
    }

    private companion object {
        const val MAX_SCALE = 8f
    }
}
