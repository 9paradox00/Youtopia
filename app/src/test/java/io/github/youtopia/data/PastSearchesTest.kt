package io.github.youtopia.data

import android.app.Application
import com.liskovsoft.mediaserviceinterfaces.ContentService
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PastSearchesTest {
    private val youTube = YouTubeRepository(stub<ContentService>(), stub(), stub(), stub())

    @Before
    fun prepare() {
        GlobalPreferences.instance(RuntimeEnvironment.getApplication())
        PastSearches.clear()
    }

    /** What the core does with each search. It's internal there. */
    private fun search(vararg queries: String) {
        val save = Class.forName("com.liskovsoft.youtubeapi.search.SearchTagStorage").getMethod("saveTag", String::class.java)
        queries.forEach { save.invoke(null, it) }
    }

    @Test
    fun theLastSearchComesFirstAndOnlyOnce() = runTest {
        search("cats", "dogs", "cats")
        assertEquals(listOf("cats", "dogs"), youTube.pastSearches())
    }

    @Test
    fun aSearchIsForgotten() = runTest {
        // The way they are searched for, see YouTubeRepository.search.
        search("a, b", "back\\\\slash", "dogs")
        assertEquals(listOf("dogs", "back\\slash", "a, b"), youTube.pastSearches())
        youTube.forgetSearch("back\\slash")
        assertEquals(listOf("dogs", "a, b"), youTube.pastSearches())
        youTube.forgetSearches()
        assertEquals(emptyList<String>(), youTube.pastSearches())
    }
}
