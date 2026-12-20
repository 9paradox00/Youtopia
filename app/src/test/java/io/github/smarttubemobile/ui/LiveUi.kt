package io.github.smarttubemobile.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.test.ext.junit.rules.ActivityScenarioRule
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import io.github.smarttubemobile.MainActivity
import java.io.File

typealias AppRule = AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>

fun AppRule.text(id: Int) = activity.getString(id)

fun AppRule.waitFor(matcher: SemanticsMatcher) = waitUntil(30_000) {
    onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
}

fun AppRule.waitForText(id: Int) = waitFor(hasText(text(id)))

/**
 * Leaves the thumbnails empty. Decoding many of them at once every so often takes the whole JVM down somewhere in
 * Robolectric's native code ("JniConstants: Class not found").
 */
@OptIn(DelicateCoilApi::class)
fun disableImages() = SingletonImageLoader.setUnsafe { context -> ImageLoader(context) }

/** Goes to app/build/screenshots. */
fun AppRule.screenshot(name: String) {
    val file = File("build/screenshots/$name.png").apply { parentFile?.mkdirs() }
    // captureToImage() waits for a frame that Robolectric never draws.
    val bitmap = runOnIdle {
        val view = activity.window.decorView
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    }
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
}
