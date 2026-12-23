package io.github.youtopia.ui.video

import android.content.Context
import android.graphics.Canvas
import android.graphics.SurfaceTexture
import android.os.Build
import android.view.SurfaceControl
import android.view.SurfaceView
import android.view.TextureView
import android.window.SurfaceSyncGroup
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import io.github.youtopia.ui.glass.glassContent
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Where the player puts its picture. A surface of its own is shown by the system without the app drawing anything,
 * which costs much less battery than a texture the app draws. Rounded corners are no reason for a texture: what's cut
 * off is the hole for the surface in the window. Only a texture can be seen by the glass, though, and moves in step with
 * the rest: it's used while [isDrawn].
 *
 * The texture comes over the surface. Each keeps its last frame until the other has its first, so that the picture
 * doesn't blink as one takes over from the other.
 *
 * @param isDrawn whether the picture is drawn by the app
 * @param isActive whether the player's picture is here. Otherwise the last frame stays, and a texture is kept ready.
 * @param still where to take the frame from, for those who need it
 * @param onAttached called once the player has this place for its picture
 */
@Composable
fun PictureSurface(
    player: Player,
    isDrawn: Boolean,
    modifier: Modifier = Modifier,
    isActive: Boolean = true,
    still: StillPicture? = null,
    onAttached: () -> Unit = {},
) {
    var surface by remember { mutableStateOf<PictureSurfaceView?>(null) }
    var texture by remember { mutableStateOf<TextureView?>(null) }
    var hasSurface by remember { mutableStateOf(isActive && !isDrawn) }
    var hasTexture by remember { mutableStateOf(isDrawn) }
    val currentOnAttached by rememberUpdatedState(onAttached)

    Box(modifier) {
        // Not for the glass: it would draw the hole the surface makes in the window, and the surface's old frame in it.
        if (hasSurface) AndroidView(::PictureSurfaceView, Modifier.fillMaxSize(), onReset = {}, update = { surface = it })
        // Made anew each time, since one that has been used would show an old frame before the new one.
        if (hasTexture) AndroidView(
            ::TextureView,
            Modifier.fillMaxSize().glassContent(),
            onRelease = { if (texture === it) texture = null },
            update = { texture = it },
        )
    }

    if (still != null && isActive) {
        SideEffect {
            still.surface = surface
            still.texture = texture.takeIf { hasTexture }
        }
        DisposableEffect(still) {
            onDispose {
                still.surface = null
                still.texture = null
            }
        }
    }

    LaunchedEffect(player, isDrawn, isActive) {
        if (!isActive) {
            if (isDrawn) hasTexture = true
        } else if (isDrawn) {
            hasTexture = true
            val textureView = snapshotFlow { texture }.filterNotNull().first()
            // Given before that, the player would be left without a place for its picture for a while.
            textureView.awaitTexture()
            player.setVideoTextureView(textureView)
            currentOnAttached()
        } else {
            hasSurface = true
            val surfaceView = snapshotFlow { surface }.filterNotNull().first()
            if (hasTexture) {
                // The glass may come back soon: a tap that hides the controls is often followed by another one.
                delay(SURFACE_AFTER_MS)
                while (!surfaceView.holder.surface.isValid) withFrameNanos {}
                player.setVideoSurfaceView(surfaceView)
                player.awaitFirstFrame()
                // Until the system shows it.
                repeat(2) { withFrameNanos {} }
                hasTexture = false
            } else {
                player.setVideoSurfaceView(surfaceView)
            }
            currentOnAttached()
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onSurfaceSizeChanged(width: Int, height: Int) {
                surface?.run { post { if (Build.VERSION.SDK_INT == 34) syncResize() } }
            }
        }
        player.addListener(listener)
        // Those that aren't the player's any more are left alone.
        onDispose {
            player.removeListener(listener)
            surface?.let(player::clearVideoSurfaceView)
            texture?.let(player::clearVideoTextureView)
        }
    }
}

/** A second between the glass going and the surface taking over. */
private const val SURFACE_AFTER_MS = 1_000L

/**
 * On Android 14 alone, a resized surface may show its picture out of step with the app's window. As in Media3's own
 * PlayerSurface, the window waits for the surface: https://github.com/androidx/media/issues/1237
 */
class PictureSurfaceView(context: Context) : SurfaceView(context) {
    private var resizing: SurfaceSyncGroup? = null

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (Build.VERSION.SDK_INT == 34) {
            resizing?.markSyncReady()
            resizing = null
        }
    }

    @RequiresApi(34)
    fun syncResize() {
        val root = rootSurfaceControl ?: return
        val group = SurfaceSyncGroup("youtopia-resize")
        if (!group.add(root) {}) return
        resizing = group
        invalidate()
        root.applyTransactionOnDraw(SurfaceControl.Transaction())
    }
}

private suspend fun TextureView.awaitTexture() {
    if (isAvailable) return
    suspendCancellableCoroutine { continuation ->
        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                surfaceTextureListener = null
                continuation.resume(Unit)
            }

            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {}

            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture) = true

            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {}
        }
        continuation.invokeOnCancellation { surfaceTextureListener = null }
    }
}

/** Until the player has shown a frame in the place it was given last. */
private suspend fun Player.awaitFirstFrame() = suspendCancellableCoroutine { continuation ->
    val listener = object : Player.Listener {
        override fun onRenderedFirstFrame() {
            removeListener(this)
            continuation.resume(Unit)
        }
    }
    addListener(listener)
    continuation.invokeOnCancellation { removeListener(listener) }
}
