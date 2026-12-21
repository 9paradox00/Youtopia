package io.github.youtopia.data

import android.app.Application
import com.liskovsoft.mediaserviceinterfaces.oauth.Account
import java.io.File
import java.io.IOException
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WatchHistoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val guest = AccountState(emptyList())
    private val first = AccountState(listOf(account(1, true), account(2, false)))
    private val second = AccountState(listOf(account(1, false), account(2, true)))
    private val accounts = MutableStateFlow<AccountState?>(guest)
    private val isTold = MutableStateFlow(true)
    private val told = mutableListOf<Pair<String, Long>>()
    private var telling: suspend () -> Unit = {}
    private var now = 1_000_000L

    private fun account(id: Int, isSelected: Boolean) = UserAccount(
        id, "name", null, null, isSelected,
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Account::class.java)) { _, _, _ -> null } as Account,
    )

    private fun history(scope: CoroutineScope, file: File = folder.root.resolve("positions.json")) =
        WatchHistory(file, accounts, isTold, scope, { now }) { id, position ->
            telling()
            told += id to position
        }

    private fun test(block: suspend (WatchHistory) -> Unit) =
        runBlocking {
            val scope = CoroutineScope(Dispatchers.Unconfined + Job())
            try {
                block(history(scope))
            } finally {
                scope.cancel()
            }
        }

    /** The file is written on a thread of its own. */
    private suspend fun WatchHistory.await(isThere: (Map<String, WatchPosition>) -> Boolean) =
        withTimeout(5_000) { positions.first(isThere) }

    private val video = Video("v", "title")

    @Test
    fun goesOnFromWhereItWasLeft() = test { history ->
        assertNull(history.resumeMs(video))
        history.keep("v", 5 * MINUTE, 20 * MINUTE)
        history.await { "v" in it }
        assertEquals(5 * MINUTE, history.resumeMs(video))
        assertNull(history.resumeMs(video.copy(isLive = true)))
        assertNull(history.resumeMs(video.copy(isShorts = true)))
        assertNull(history.resumeMs(Video("other", "")))
    }

    @Test
    fun accountsHaveTheirOwnPositions() = test { history ->
        history.keep("v", 5 * MINUTE, 20 * MINUTE)
        history.await { "v" in it }
        accounts.value = first
        history.await { it.isEmpty() }
        history.keep("v", 6 * MINUTE, 20 * MINUTE)
        history.await { "v" in it }
        accounts.value = second
        history.await { it.isEmpty() }
        accounts.value = first
        assertEquals(6 * MINUTE, history.await { "v" in it }.getValue("v").positionMs)
        // A removed one leaves nothing behind.
        accounts.value = guest
        history.await { it["v"]?.positionMs == 5 * MINUTE }
        withTimeout(5_000) { while ("\"1\"" in folder.root.resolve("positions.json").readText()) delay(10) }
    }

    @Test
    fun lastWatchedComeFirst() = test { history ->
        for (id in listOf("a", "b", "a")) { now++; history.keep(id, MINUTE, 20 * MINUTE) }
        history.await { it["a"]?.atMs == now }
        assertEquals(listOf("a", "b"), history.lastWatched())
        accounts.value = first
        assertEquals(emptyList<String>(), history.lastWatched())
    }

    @Test
    fun onlyTheLatestAreKept() = test { history ->
        repeat(510) { now++; history.keep("v$it", MINUTE, 20 * MINUTE) }
        val left = history.await { "v509" in it }
        assertEquals(500, left.size)
        assertEquals(false, "v9" in left)
        assertEquals(true, "v10" in left)
    }

    @Test
    fun youTubeIsToldOnlyWithAccountAndLeave() = test { history ->
        history.tellYouTube("v", 1)
        assertEquals(emptyList<Any>(), told)
        accounts.value = first
        isTold.value = false
        history.tellYouTube("v", 2)
        assertEquals(emptyList<Any>(), told)
        isTold.value = true
        history.tellYouTube("v", 3)
        assertEquals(listOf("v" to 3L), told)
    }

    @Test
    fun failureDoesNotStopTheNextOne() = test { history ->
        accounts.value = first
        telling = { throw IOException() }
        history.tellYouTube("v", 1)
        val gate = CompletableDeferred<Unit>()
        telling = { gate.await() }
        history.tellYouTube("v", 2)
        history.tellYouTube("v", 3) // still busy
        gate.complete(Unit)
        history.tellYouTube("v", 4)
        assertEquals(listOf("v" to 2L, "v" to 4L), told)
    }

    @Test
    fun brokenFileIsReplaced() {
        folder.root.resolve("positions.json").writeText("nonsense")
        test { history ->
            history.keep("v", 5 * MINUTE, 20 * MINUTE)
            history.await { "v" in it }
        }
    }

    private companion object {
        const val MINUTE = 60_000L
    }
}
