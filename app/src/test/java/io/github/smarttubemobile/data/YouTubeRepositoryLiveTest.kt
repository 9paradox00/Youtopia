package io.github.smarttubemobile.data

import android.app.Application
import android.os.Looper
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Goes to the real YouTube, so it only runs on demand: ./gradlew :app:testDebugUnitTest -PliveTests */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class YouTubeRepositoryLiveTest {
    private val repository by lazy { YouTubeRepository() }

    @Before
    fun setUp() {
        assumeTrue(System.getProperty("liveTests") == "true")
        GlobalPreferences.instance(RuntimeEnvironment.getApplication())
    }

    @Test
    fun searchGoesOnToNextPage() {
        val groups = await { repository.search("big buck bunny").toList() }.flatten()
        val first = groups.first { it.loadMore != null }
        val second = await { first.loadMore!!() }!!

        (first.videos.take(3) + second.videos.take(3)).forEach(::println)
        assertTrue(first.videos.isNotEmpty())
        assertTrue((second.videos - first.videos.toSet()).isNotEmpty())
    }

    @Test
    fun suggestionsAreGiven() {
        assertFalse(await { repository.suggestions("big bu") }.isEmpty())
    }

    @Test
    fun guestFeedsAreEmptyRatherThanFailing() {
        assertEquals(0, await { repository.home().toList() }.flatten().sumOf { it.videos.size })
        assertEquals(0, await { repository.subscriptions().toList() }.flatten().sumOf { it.videos.size })
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun <T> await(block: suspend () -> T): T {
        val result = CoroutineScope(Dispatchers.IO).async { block() }
        // The core delivers results on the main thread, which is this one: keep it going.
        val deadline = System.currentTimeMillis() + 60_000
        while (!result.isCompleted && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
        assertTrue("No answer in a minute", result.isCompleted)
        return result.getCompleted()
    }
}
