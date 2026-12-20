package io.github.smarttubemobile.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import io.github.smarttubemobile.App
import io.github.smarttubemobile.MainActivity
import io.github.smarttubemobile.R
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Goes to the real YouTube as a guest, so it only runs on demand, see YouTubeRepositoryLiveTest. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = App::class, qualifiers = "ru-w411dp-h891dp-xhdpi")
class BrowseLiveTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun guestSearches() {
        assumeTrue(System.getProperty("liveTests") == "true")

        rule.waitForText(R.string.not_signed_in)
        rule.onAllNodes(hasText(rule.text(R.string.subscriptions))).onFirst().performClick()
        rule.waitForText(R.string.not_signed_in)

        rule.onNodeWithContentDescription(rule.text(R.string.search)).performClick()
        rule.waitFor(hasSetTextAction())
        rule.onNode(hasSetTextAction()).performTextInput("музыка для")
        rule.waitFor(hasText("музыка для ", substring = true) and !hasSetTextAction())
        rule.screenshot("suggestions")

        rule.onNode(hasSetTextAction()).performImeAction()
        val grid = hasScrollToIndexAction() and hasNoHorizontalScroll
        rule.waitFor(hasText(" • ", substring = true))
        Thread.sleep(3_000) // for the images
        rule.screenshot("results")

        // The grid only tells how many items it has got by refusing to go further.
        rule.waitFor(hasText(" • ", substring = true))
        var index = 0
        repeat(12) {
            index += 5
            rule.waitUntil(30_000) { runCatching { rule.onAllNodes(grid).onFirst().performScrollToIndex(index) }.isSuccess }
            if (index == 35) { Thread.sleep(3_000); rule.screenshot("results_35") }
        }
        assertTrue(index > 40)
        rule.waitForIdle()
        rule.screenshot("results_more")

        rule.onAllNodes(hasText(" • ", substring = true)).onFirst().performClick()
        rule.waitForText(R.string.no_player_yet)
        rule.onNodeWithContentDescription(rule.text(R.string.back)).performClick()
        rule.waitForText(R.string.not_signed_in)
        rule.onNodeWithText(rule.text(R.string.sign_in_action)).assertExists()
    }

    private companion object {
        val hasNoHorizontalScroll = SemanticsMatcher("doesn't scroll horizontally") {
            SemanticsProperties.HorizontalScrollAxisRange !in it.config
        }
    }
}
