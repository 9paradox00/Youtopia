package io.github.smarttubemobile.ui

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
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

        rule.waitForText(R.string.not_signed_in)
        rule.screenshot("home")

        rule.onNodeWithContentDescription(rule.text(R.string.account)).performClick()
        rule.waitForText(R.string.no_account)
        rule.onNode(hasText(rule.text(R.string.no_account)) and isSelected()).assertExists()
        rule.screenshot("account")

        rule.onNodeWithText(rule.text(R.string.add_account)).performClick()
        rule.waitForText(R.string.copy_and_open)
        rule.screenshot("sign_in")

        rule.onNodeWithContentDescription(rule.text(R.string.back)).performClick()
        rule.waitForText(R.string.no_account)
    }
}
