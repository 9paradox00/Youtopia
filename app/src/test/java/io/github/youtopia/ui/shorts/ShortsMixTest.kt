package io.github.youtopia.ui.shorts

import io.github.youtopia.data.FeedGroup
import io.github.youtopia.data.Video
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ShortsMixTest {
    private var now = 0L
    private var loads = 0
    private var ids = "abc"
    private var isOffline = false
    private var wait: CompletableDeferred<Unit>? = null
    private val mix = ShortsMix(CoroutineScope(Dispatchers.Unconfined), { now }) {
        flow {
            loads++
            wait?.await()
            if (isOffline) throw IOException()
            emit(listOf(FeedGroup(null, ids.map { Video(id = "$it", title = "", isShorts = true) }, next = null)))
        }
    }

    private fun next() = mix.next()?.id

    @Test
    fun goesOnAfterTheLastSeenAndThenLoadsOthers() {
        assertEquals("a", next())
        mix.onSeen("b")
        assertEquals("c", next())
        assertEquals(1, loads)
        mix.onSeen("c")
        ids = "xyz"
        assertEquals("x", next())
        assertEquals(2, loads)
    }

    @Test
    fun isLoadedAnewAfterAWhileAndForAnotherAccount() {
        next()
        mix.onSeen("a")
        now = 2 * 60 * 60 * 1000L
        ids = "ab"
        assertEquals("a", next())
        mix.forget()
        next()
        assertEquals(3, loads)
    }

    @Test
    fun isntAskedForTwiceWhileItsComing() {
        wait = CompletableDeferred()
        assertNull(next())
        assertNull(next())
        wait?.complete(Unit)
        assertEquals("a", next())
        assertEquals(1, loads)
    }

    @Test
    fun isReadyAtOnceIfPrepared() {
        mix.prepare()
        mix.prepare()
        assertEquals("a", next())
        assertEquals(1, loads)
    }

    @Test
    fun isAskedForAgainAfterAFailure() {
        isOffline = true
        assertNull(next())
        isOffline = false
        assertEquals("a", next())
    }

    @Test
    fun whatComesNextIsToldInAdvance() = runTest {
        mix.prepare()
        assertEquals(listOf("a", "b", "c"), mix.upcoming.first().map { it.id })
        mix.onSeen("a")
        assertEquals(listOf("b", "c"), mix.upcoming.first().map { it.id })
    }
}
