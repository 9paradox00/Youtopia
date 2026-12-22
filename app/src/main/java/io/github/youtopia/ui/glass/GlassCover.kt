package io.github.youtopia.ui.glass

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.registerOnLayoutRectChanged
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.DelegatableNode.RegistrationHandle
import androidx.compose.ui.node.requireLayoutCoordinates

/**
 * Whether glass lies over a picture. The glass only sees a picture the app draws itself, which costs more battery than
 * one the system shows on its own: the picture is drawn by the app only while it's covered.
 */
@Stable
class GlassCover {
    private val glass = HashMap<Any, Rect>()
    private var picture = Rect.Zero

    var isCovered by mutableStateOf(false)
        private set

    /** Whether a finger is on the picture, which often brings glass. */
    var isTouched by mutableStateOf(false)

    /** @param bounds in the window, null when it's gone */
    internal fun placeGlass(key: Any, bounds: Rect?) {
        if (bounds == null || bounds.isEmpty) glass.remove(key) else glass[key] = bounds
        update()
    }

    /** @param bounds in the window */
    fun placePicture(bounds: Rect) {
        picture = bounds
        update()
    }

    private fun update() {
        val covered = !picture.isEmpty && glass.values.any { it.overlaps(picture) }
        if (covered != isCovered) isCovered = covered
    }
}

/** The cover of the picture on this screen, null if there's no picture to tell. */
val LocalGlassCover = staticCompositionLocalOf<GlassCover?> { null }

/** Tells the [cover] where this glass is, as it moves and until it's gone. */
internal fun Modifier.coverWith(cover: GlassCover?): Modifier = if (cover == null) this else this then CoverElement(cover)

private class CoverElement(private val cover: GlassCover) : ModifierNodeElement<CoverNode>() {
    override fun create() = CoverNode(cover)

    override fun update(node: CoverNode) {
        node.change(cover)
    }

    override fun equals(other: Any?) = other is CoverElement && other.cover === cover

    override fun hashCode() = cover.hashCode()
}

private class CoverNode(private var cover: GlassCover) : Modifier.Node() {
    private var handle: RegistrationHandle? = null

    override fun onAttach() {
        // Unlike other callbacks, this one follows the layers too, which is how sheets rise.
        handle = registerOnLayoutRectChanged(throttleMillis = 0, debounceMillis = 0) {
            // Cut by what's around it, such as a list scrolling under the picture.
            cover.placeGlass(this, requireLayoutCoordinates().boundsInWindow())
        }
    }

    override fun onDetach() {
        handle?.unregister()
        handle = null
        cover.placeGlass(this, null)
    }

    fun change(cover: GlassCover) {
        this.cover.placeGlass(this, null)
        this.cover = cover
    }
}
