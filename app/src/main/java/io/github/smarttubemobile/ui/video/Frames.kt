package io.github.smarttubemobile.ui.video

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.bitmapConfig
import coil3.size.Size as CoilSize
import coil3.toBitmap
import io.github.smarttubemobile.data.Storyboard
import io.github.smarttubemobile.ui.common.rememberDeviceFling
import io.github.smarttubemobile.ui.glass.smoothShape
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch

/**
 * The frames of a [storyboard]. While someone looks for a place, [load] gets all the sheets of a video of up to a couple
 * of hours, the nearest first, since the finger goes over them faster than they come.
 */
@Stable
class Frames(val storyboard: Storyboard, durationMs: Long) {
    private val last = ((durationMs - 1).coerceAtLeast(0) / storyboard.frameMs).toInt()
    val ratio: Float get() = storyboard.frameWidth.toFloat() / storyboard.frameHeight

    private val sheets = mutableStateMapOf<Int, ImageBitmap>()
    /** Being loaded, or failed to. */
    private val asked = mutableSetOf<Int>()

    /** The sheet that's looked at. */
    private var current by mutableIntStateOf(0)

    fun frameAt(positionMs: Long): Int = (positionMs / storyboard.frameMs).toInt().coerceIn(0, last)

    fun lookAt(positionMs: Long) {
        current = frameAt(positionMs) / storyboard.framesOnSheet
    }

    suspend fun load(context: Context): Nothing = coroutineScope {
        repeat(LOADED_AT_ONCE) {
            launch {
                while (true) {
                    val sheet = snapshotFlow { current }.mapNotNull { nearestTo(it) }.first()
                    asked += sheet
                    val image = SingletonImageLoader.get(context).execute(request(context, sheet)).image ?: continue
                    sheets[sheet] = image.toBitmap().asImageBitmap()
                    if (sheets.size > SHEETS_KEPT) sheets.keys.maxBy { abs(it - current) }.let { sheets -= it; asked -= it }
                }
            }
        }
        awaitCancellation()
    }

    private fun nearestTo(sheet: Int): Int? = (0..last / storyboard.framesOnSheet)
        .filter { it !in asked && abs(it - sheet) < SHEETS_KEPT / 2 }
        .minByOrNull { abs(it - sheet) }

    private fun request(context: Context, sheet: Int) = ImageRequest.Builder(context)
        .data(storyboard.sheetUrl(sheet))
        .size(CoilSize.ORIGINAL)
        // They're kept here, and take half the memory.
        .memoryCachePolicy(CachePolicy.DISABLED)
        .bitmapConfig(Bitmap.Config.RGB_565)
        .build()

    /** Draws nothing until it's loaded. */
    fun DrawScope.drawFrame(frame: Int, left: Float, size: Size) {
        val sheet = sheets[frame / storyboard.framesOnSheet] ?: return
        val onSheet = frame % storyboard.framesOnSheet
        val source = IntOffset(onSheet % storyboard.columns * storyboard.frameWidth, onSheet / storyboard.columns * storyboard.frameHeight)
        // The last sheet is only as high as it needs to be.
        if (source.x + storyboard.frameWidth > sheet.width || source.y + storyboard.frameHeight > sheet.height) return
        val x = left.roundToInt()
        drawImage(
            image = sheet,
            srcOffset = source,
            srcSize = IntSize(storyboard.frameWidth, storyboard.frameHeight),
            dstOffset = IntOffset(x, 0),
            dstSize = IntSize((left + size.width).roundToInt() - x, size.height.roundToInt()),
            filterQuality = FilterQuality.Medium,
        )
    }

    private companion object {
        const val LOADED_AT_ONCE = 4
        const val SHEETS_KEPT = 32
    }
}

/** The frame at [positionMs], as large as [modifier] lets it be. */
@Composable
fun FramePreview(frames: Frames, positionMs: Long, modifier: Modifier = Modifier) {
    val shape = smoothShape(12.dp)
    Box(modifier.aspectRatio(frames.ratio).clip(shape).background(Color.DarkGray).border(1.5.dp, Color.White, shape)) {
        Canvas(Modifier.fillMaxSize()) { with(frames) { drawFrame(frameAt(positionMs), 0f, size) } }
    }
}

/**
 * All the frames in a row, with [positionMs] at the line in the middle. Moves under the finger and glides on after it.
 *
 * @param onScroll by how much, returns false if there's nowhere further to go
 */
@Composable
fun FrameRow(
    frames: Frames,
    positionMs: Long,
    msPerPx: Float,
    onScroll: (byMs: Float) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val state = rememberScrollableState { if (onScroll(-it * msPerPx)) it else 0f }
    Canvas(
        modifier
            .clip(smoothShape(12.dp))
            .background(Color.Black.copy(alpha = 0.5f))
            .scrollable(state, Orientation.Horizontal, flingBehavior = rememberDeviceFling()),
    ) {
        val frameMs = frames.storyboard.frameMs
        val frameSize = Size(frameMs / msPerPx, size.height)
        val halfMs = (center.x * msPerPx).toLong()
        for (frame in frames.frameAt(positionMs - halfMs)..frames.frameAt(positionMs + halfMs)) {
            with(frames) { drawFrame(frame, center.x + (frame * frameMs - positionMs) / msPerPx, frameSize) }
        }
        val line = 2.dp.toPx()
        drawRect(Color.Red, Offset(center.x - line / 2, 0f), Size(line, size.height))
    }
}
