package io.github.smarttubemobile.data

import android.app.Application
import android.os.Looper
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class YouTubeRepositoryLiveTest {
    private val repository by lazy {
        val core = YouTubeServiceManager.instance()
        YouTubeRepository(core.contentService, core.mediaItemService)
    }

    @Before
    fun setUp() {
        assumeLiveTests()
        GlobalPreferences.instance(RuntimeEnvironment.getApplication())
    }

    @Test
    fun searchGoesOnToNextPage() {
        val first = await { repository.search("big buck bunny").toList() }.flatten().first { it.next != null }
        val second = await { first.next!!() }!!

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

    @Test
    fun descriptionAndSegmentsAreGiven() {
        // Big Buck Bunny has its end credits marked.
        assertTrue(await { repository.description(BIG_BUCK_BUNNY) }.orEmpty().isNotEmpty())
        assertTrue(await { repository.skipSegments(BIG_BUCK_BUNNY) }.any { it.category == SkipCategory.Outro })
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun <T> await(block: suspend () -> T): T {
        val result = CoroutineScope(Dispatchers.IO).async { block() }
        // The core delivers some results on the main thread, which is this one: keep it going.
        val deadline = System.currentTimeMillis() + 60_000
        while (!result.isCompleted && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
        assertTrue("No answer in a minute", result.isCompleted)
        return result.getCompleted()
    }

    private companion object {
        const val BIG_BUCK_BUNNY = "aqz-KE-bpKQ"
    }
}
