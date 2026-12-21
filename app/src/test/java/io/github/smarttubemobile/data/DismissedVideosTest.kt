package io.github.smarttubemobile.data

import android.app.Application
import com.liskovsoft.mediaserviceinterfaces.oauth.Account
import java.io.IOException
import java.lang.reflect.Proxy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DismissedVideosTest {
    private val accounts = MutableStateFlow<AccountState?>(account(1))
    private val told = mutableListOf<String?>()
    private var isOffline = false
    private var failures = 0

    private fun account(id: Int) = AccountState(
        listOf(
            UserAccount(
                id, "name", null, null, true,
                Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Account::class.java)) { _, _, _ -> null } as Account,
            ),
        ),
    )

    private fun video(id: String, dismissal: Dismissal? = Dismissal("token $id")) =
        Video(id, title = id, thumbnailUrl = null, dismissal = dismissal)

    private fun test(block: suspend TestScope.(DismissedVideos) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val dismissed = DismissedVideos(
            accounts, backgroundScope,
            tell = {
                if (isOffline) throw IOException()
                told += it.token
            },
            onFailed = { failures++ },
        )
        block(dismissed)
    }

    @Test
    fun `is hidden at once and told later`() = test {
        it.dismiss(video("a"))
        assertEquals(setOf("a"), it.hidden.value)
        advanceTimeBy(DismissedVideos.UNDO_MS)
        assertEquals(emptyList<String>(), told)
        advanceTimeBy(1_000)
        assertEquals(listOf("token a"), told)
        assertEquals(setOf("a"), it.told.value)
        assertEquals(setOf("a"), it.hidden.value)
    }

    @Test
    fun `comes back without a word to YouTube`() = test {
        it.dismiss(video("a"))
        it.dismiss(video("b"))
        advanceTimeBy(DismissedVideos.UNDO_MS)
        it.undo("a")
        advanceTimeBy(10_000)
        assertEquals(setOf("b"), it.hidden.value)
        assertEquals(listOf("token b"), told)
        // Too late.
        it.undo("b")
        assertEquals(setOf("b"), it.hidden.value)
    }

    @Test
    fun `comes back when YouTube can't be told`() = test {
        isOffline = true
        it.dismiss(video("a"))
        advanceTimeBy(10_000)
        assertEquals(emptySet<String>(), it.hidden.value)
        assertEquals(emptySet<String>(), it.told.value)
        assertEquals(1, failures)
        isOffline = false
        it.dismiss(video("a"))
        advanceTimeBy(10_000)
        assertEquals(listOf("token a"), told)
    }

    @Test
    fun `another account hasn't dismissed anything`() = test {
        it.dismiss(video("a"))
        accounts.value = account(2)
        assertEquals(emptySet<String>(), it.hidden.value)
        advanceTimeBy(10_000)
        assertEquals(emptyList<String>(), told)
    }

    @Test
    fun `one that can't be dismissed stays`() = test {
        it.dismiss(video("a", dismissal = null))
        advanceTimeBy(10_000)
        assertEquals(emptySet<String>(), it.hidden.value)
        assertEquals(emptyList<String>(), told)
    }
}
