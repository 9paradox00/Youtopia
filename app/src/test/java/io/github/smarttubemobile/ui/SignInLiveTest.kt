package io.github.smarttubemobile.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.smarttubemobile.App
import io.github.smarttubemobile.MainActivity
import io.github.smarttubemobile.R
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Asks the real YouTube for a code, so it only runs on demand, see YouTubeRepositoryLiveTest. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = App::class, qualifiers = "ru-w411dp-h891dp-xhdpi")
class SignInLiveTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun guestGetsCode() {
        assumeTrue(System.getProperty("liveTests") == "true")

        waitForText(R.string.not_signed_in)
        screenshot("home")

        rule.onNodeWithContentDescription(text(R.string.account)).performClick()
        waitForText(R.string.no_account)
        rule.onNode(hasText(text(R.string.no_account)) and isSelected()).assertExists()
        screenshot("account")

        rule.onNodeWithText(text(R.string.add_account)).performClick()
        waitForText(R.string.copy_and_open)
        screenshot("sign_in")

        rule.onNodeWithContentDescription(text(R.string.back)).performClick()
        waitForText(R.string.no_account)
    }

    private fun text(id: Int) = rule.activity.getString(id)

    private fun waitForText(id: Int) = rule.waitUntil(30_000) {
        rule.onAllNodes(hasText(text(id))).fetchSemanticsNodes().isNotEmpty()
    }

    private fun screenshot(name: String) {
        val file = File("build/screenshots/$name.png").apply { parentFile?.mkdirs() }
        // captureToImage() waits for a frame that Robolectric never draws.
        val bitmap = rule.runOnIdle {
            val view = rule.activity.window.decorView
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
