package io.github.smarttubemobile.data

import android.app.Application
import android.os.Looper
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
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
    @Test
    fun searchReturnsVideos() {
        assumeTrue(System.getProperty("liveTests") == "true")
        GlobalPreferences.instance(RuntimeEnvironment.getApplication())

        val search = CoroutineScope(Dispatchers.IO).async { YouTubeRepository().search("big buck bunny") }
        // The core delivers results on the main thread, which is this one: keep it going.
        val deadline = System.currentTimeMillis() + 60_000
        while (!search.isCompleted && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }

        assertTrue("No answer in a minute", search.isCompleted)
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        val videos = search.getCompleted().flatMap { it.mediaItems.orEmpty() }
        videos.take(5).forEach { println("${it.videoId} | ${it.title} | ${it.secondTitle}") }
        assertTrue("No videos", videos.any { it.videoId != null })
    }
}
