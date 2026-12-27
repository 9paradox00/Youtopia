package io.github.youtopia.data

import android.app.Application
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BlacklistTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val accounts = MutableStateFlow<AccountState?>(accountsOf(1))
    private val told = MutableStateFlow(emptyList<String>())
    private var isOffline = false

    private fun video(id: String, author: String? = "Channel", dismissal: Dismissal? = Dismissal("token $id")) =
        Video(id, title = "Title $id", author = "4K", subtitle = author?.let { "$it • 5 views • 1 day ago" }, dismissal = dismissal)

    private fun blacklist(scope: CoroutineScope) = Blacklist(folder.root.resolve("blacklist.json"), accounts, scope, WAIT_MS) { dismissal, isChannel ->
        if (isOffline) throw IOException()
        told.value += "${dismissal.token}${if (isChannel) " channel" else ""}"
    }

    @Test
    fun `is hidden at once and for good, and told later`() = testWithFiles { scope ->
        val list = blacklist(scope)
        list.hide(video("a"))
        list.hidden.await { video("a") in it }
        assertFalse(video("b") in list.hidden.value)
        assertFalse("may still come back", video("a") in list.settled.value)
        delay(WAIT_MS / 3)
        assertEquals(emptyList<String>(), told.value)
        told.await { it == listOf("token a") }
        list.settled.await { video("a") in it }
        assertEquals("Title a", list.hidden.value.videos.single().title)
    }

    @Test
    fun `the whole channel is hidden`() = testWithFiles { scope ->
        val list = blacklist(scope)
        list.hideChannelOf(video("a"))
        list.hidden.await { video("other") in it }
        assertFalse(video("b", author = "Another") in list.hidden.value)
        assertFalse(video("c", author = null) in list.hidden.value)
        told.await { it == listOf("token a channel") }
        list.removeChannel("Channel")
        list.hidden.await { video("a") !in it }
    }

    @Test
    fun `comes back without a word to YouTube`() = testWithFiles { scope ->
        val list = blacklist(scope)
        list.hide(video("a"))
        list.hideChannelOf(video("b"))
        list.hide(video("c", author = "Another"))
        list.hidden.await { it.videos.size == 2 && it.channels.size == 1 }
        list.undo(video("a"), isChannel = false)
        list.undo(video("b"), isChannel = true)
        list.hidden.await { it.videos.size == 1 && it.channels.isEmpty() }
        told.await { it.isNotEmpty() }
        delay(200)
        assertEquals(listOf("token c"), told.value)
    }

    @Test
    fun `isn't taken for settled while it's being brought back`() = testWithFiles { scope ->
        val list = blacklist(scope)
        val seen = mutableListOf<Hidden>()
        scope.launch { list.settled.collect { synchronized(seen) { seen += it } } }
        repeat(20) {
            list.hide(video("a"))
            list.hideChannelOf(video("b"))
            list.hidden.await { it.videos.size == 1 && it.channels.size == 1 }
            list.undo(video("a"), isChannel = false)
            list.undo(video("b"), isChannel = true)
            list.hidden.await { it.videos.isEmpty() && it.channels.isEmpty() }
        }
        delay(100)
        assertTrue(synchronized(seen) { seen.all { it.videos.isEmpty() && it.channels.isEmpty() } })
    }

    @Test
    fun `stays hidden when YouTube can't be told or there's nothing to tell`() = testWithFiles { scope ->
        isOffline = true
        val list = blacklist(scope)
        list.hide(video("a"))
        list.hide(video("b", dismissal = null))
        delay(WAIT_MS + 300)
        list.settled.await { video("a", author = null) in it && video("b", author = null) in it }
        assertEquals(emptyList<String>(), told.value)
    }

    @Test
    fun `every account has its own, a guest as well`() = testWithFiles { scope ->
        val list = blacklist(scope)
        list.hide(video("a"))
        list.hidden.await { it.videos.size == 1 }
        accounts.value = accountsOf(null)
        list.hidden.await { it.videos.isEmpty() }
        list.hideChannelOf(video("b"))
        list.hidden.await { it.channels.isNotEmpty() }
        assertTrue(list.known().videos.isEmpty())
        accounts.value = accountsOf(1)
        list.hidden.await { it.videos.size == 1 && it.channels.isEmpty() }
        delay(WAIT_MS + 300)
        assertEquals("another one has been selected meanwhile", emptyList<String>(), told.value)
    }

    private companion object {
        const val WAIT_MS = 1_500L
    }
}
