package io.github.youtopia.ui.video

import android.graphics.Bitmap
import android.os.Build
import android.view.SurfaceControl
import android.view.View
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntSize
import androidx.core.view.OneShotPreDrawListener
import androidx.lifecycle.compose.LifecycleStartEffect
import java.util.function.Consumer

/**
 * Whether the buttons of the small window are shown. They're the system's, and it doesn't tell the app about them, but
 * they come in a layer of their own that covers the whole window and is gone together with them. So a transparent strip
 * across the window is watched: it's covered while there are buttons.
 *
 * Always false before Android 14, which doesn't tell what is covered.
 */
@Composable
fun rememberArePictureInPictureButtonsShown(): State<Boolean> {
    val areShown = remember { mutableStateOf(false) }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        val view = LocalView.current
        val size = LocalWindowInfo.current.containerSize
        // The surface of the window, which the strip lies in, lives while the app is started.
        LifecycleStartEffect(view, size) {
            val strip = WatchedStrip(view, size) { isSeen -> areShown.value = !isSeen }
            onStopOrDispose { strip.remove() }
        }
    }
    return areShown
}

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private class WatchedStrip(private val view: View, private val window: IntSize, private val onSeenChange: Consumer<Boolean>) {
    private val surface = SurfaceControl.Builder().setName("Watched strip").build()
    private var waiting: OneShotPreDrawListener? = null

    init {
        attach()
    }

    // WindowManager.registerTrustedPresentationListener, meant to take its place, leaves out what the system itself shows.
    @Suppress("DEPRECATION")
    private fun attach() {
        val transaction = view.rootSurfaceControl?.buildReparentTransaction(surface)
        if (transaction == null) {
            // The window has no surface yet, it gets one before it's drawn.
            waiting = OneShotPreDrawListener.add(view, ::attach)
            view.invalidate()
            return
        }
        val pixel = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.HARDWARE, false)
        pixel.hardwareBuffer.use { buffer ->
            transaction
                .setBuffer(surface, buffer)
                .setLayer(surface, 1)
                // As wide as the window: a part of it is still seen when the window is put away behind the edge of the screen.
                .setScale(surface, window.width.toFloat(), 1f)
                .setPosition(surface, 0f, window.height / 2f)
                .setVisibility(surface, true)
                .setTrustedPresentationCallback(
                    surface,
                    SurfaceControl.TrustedPresentationThresholds(MIN_SEEN, MIN_SEEN, 1),
                    view.context.mainExecutor,
                    onSeenChange,
                )
                .apply()
        }
    }

    @Suppress("DEPRECATION")
    fun remove() {
        waiting?.removeListener()
        SurfaceControl.Transaction().clearTrustedPresentationCallback(surface).reparent(surface, null).apply()
        surface.release()
    }
}

/** Something that covers only a part of the window isn't its buttons. */
private const val MIN_SEEN = 0.1f
