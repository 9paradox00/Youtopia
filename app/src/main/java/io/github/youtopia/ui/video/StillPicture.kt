package io.github.youtopia.ui.video

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.graphics.createBitmap
import androidx.media3.common.Player
import io.github.youtopia.data.QrCode
import io.github.youtopia.data.safeDescription
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import zxingcpp.BarcodeReader

/** The frame a [PictureSurface] shows, without anything that lies over it. To be used on the main thread. */
class StillPicture {
    internal var surface: SurfaceView? = null
    /** Goes before the [surface]: it's over it. */
    internal var texture: TextureView? = null

    /** Null if there's none, or if it may not be seen, as of a protected video. */
    suspend fun take(width: Int, height: Int): Bitmap? {
        val bitmap = createBitmap(width, height)
        val texture = texture
        if (texture != null) return if (texture.isAvailable) texture.getBitmap(bitmap) else null
        val surface = surface?.takeIf { it.holder.surface.isValid } ?: return null
        val result = suspendCancellableCoroutine { continuation ->
            PixelCopy.request(surface, bitmap, { continuation.resume(it) }, Handler(Looper.getMainLooper()))
        }
        return bitmap.takeIf { result == PixelCopy.SUCCESS }
    }
}

/**
 * The QR codes in the [picture] while the video stands still. They're only looked for then, once for each frame it
 * stops at, so that it costs nothing as the video plays.
 */
@Composable
fun rememberQrCodes(player: Player?, state: PlayerUiState?, picture: StillPicture, isEnabled: Boolean): List<QrCode> {
    var codes by remember(player) { mutableStateOf(emptyList<QrCode>()) }
    /** Changes with the frame, as another place of the video is looked for. */
    var frame by remember { mutableIntStateOf(0) }
    val isStill = isEnabled && player != null && state != null && !state.isPlaying && !state.isBuffering && state.videoWidth > 0
    if (isStill) DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                frame++
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player, isStill, frame) {
        if (!isStill) {
            codes = emptyList()
            return@LaunchedEffect
        }
        // Until the frame is there, and the finger has gone on along the seek bar.
        delay(SETTLED_MS)
        val scale = minOf(1f, MAX_SIDE / maxOf(state.videoWidth, state.videoHeight).toFloat())
        val still = picture.take((state.videoWidth * scale).roundToInt().coerceAtLeast(1), (state.videoHeight * scale).roundToInt().coerceAtLeast(1))
        codes = if (still == null) emptyList() else withContext(Dispatchers.Default) { still.qrCodes() }
    }
    return codes
}

private fun Bitmap.qrCodes(): List<QrCode> = try {
    QrReader.read(this).filter { it.error == null }.mapNotNull { QrCode.of(it.text.orEmpty()) }.distinct()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Log.w("QrCodes", "Couldn't look for them: ${e.safeDescription}")
    emptyList()
}

private val QrReader by lazy {
    BarcodeReader(
        BarcodeReader.Options(
            formats = setOf(BarcodeReader.Format.QR_CODE),
            tryHarder = true,
            tryRotate = true,
            tryInvert = true,
            tryDownscale = true,
            tryDenoise = true,
            maxNumberOfSymbols = 4,
        ),
    )
}

private const val SETTLED_MS = 250L
/** Of the frame that's looked through: more takes longer and hardly helps. */
private const val MAX_SIDE = 1920
