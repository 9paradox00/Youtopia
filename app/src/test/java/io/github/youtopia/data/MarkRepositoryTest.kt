package io.github.youtopia.data

import android.app.Application
import com.liskovsoft.mediaserviceinterfaces.CommentsService
import com.liskovsoft.mediaserviceinterfaces.ContentService
import com.liskovsoft.mediaserviceinterfaces.LiveChatService
import com.liskovsoft.mediaserviceinterfaces.MediaItemService
import com.liskovsoft.mediaserviceinterfaces.oauth.Account
import io.reactivex.Observable
import java.io.IOException
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MarkRepositoryTest {
    private val like = Mark.VideoLike("v")
    private val accounts = MutableStateFlow<AccountState?>(AccountState(listOf(account(1, isSelected = true))))
    private val problems = mutableListOf<MarkProblem>()

    private val youTube = object : MarkService {
        val calls = mutableListOf<String>()
        var isLiked = false
        var takes = true
        var isOffline = false
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun setLiked(videoId: String, isLiked: Boolean) {
            calls += "like $isLiked"
            gate?.await()
            if (isOffline) throw IOException()
            if (takes) this.isLiked = isLiked
        }

        override suspend fun setSubscribed(channelId: String, isSubscribed: Boolean) {}
        override suspend fun toggleCommentLike(key: String) { calls += "toggle $key" }
        override suspend fun marks(videoId: String) = VideoMarks(isLiked, false)

        var playlists: Map<String, Boolean> = mapOf("WL" to false)
        override suspend fun setInPlaylist(playlistId: String, video: Video, isIn: Boolean) {
            calls += "$playlistId $isIn"
            if (takes && playlistId in playlists) playlists = playlists + (playlistId to isIn)
        }
        override suspend fun createPlaylist(title: String, video: Video?) {}
        override suspend fun playlistsFor(videoId: String) = playlists.map { (id, has) -> PlaylistMark(id, id, has) }
    }

    private fun account(id: Int, isSelected: Boolean) = UserAccount(
        id, "name", null, null, isSelected,
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Account::class.java)) { _, _, _ -> null } as Account,
    )

    private fun test(block: suspend TestScope.(MarkRepository) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val marks = MarkRepository(youTube, accounts, backgroundScope)
        backgroundScope.launch { marks.problems.collect(problems::add) }
        block(marks)
    }

    @Test
    fun isShownAtOnceAndStaysOnceTaken() = test { marks ->
        youTube.gate = CompletableDeferred()
        marks.setLiked("v", true)
        assertEquals(true, marks.marks.value[like])
        youTube.gate!!.complete(Unit)
        testScheduler.advanceTimeBy(20_000)
        assertEquals(true, marks.marks.value[like])
        assertEquals(emptyList<MarkProblem>(), problems)
    }

    @Test
    fun isTakenBackIfNotSaved() = test { marks ->
        youTube.takes = false
        marks.setLiked("v", true)
        testScheduler.advanceTimeBy(20_000)
        assertEquals(false, marks.marks.value[like])
        assertEquals(listOf<MarkProblem>(MarkProblem.NotSaved), problems)
    }

    @Test
    fun isTakenBackWithoutConnection() = test { marks ->
        youTube.isOffline = true
        marks.setLiked("v", true)
        assertEquals(false, marks.marks.value[like])
        assertEquals(listOf<MarkProblem>(MarkProblem.NotSaved), problems)
    }

    @Test
    fun quickTapsEndAsTheLastOne() = test { marks ->
        youTube.gate = CompletableDeferred()
        marks.setLiked("v", true)
        marks.setLiked("v", false)
        marks.setLiked("v", true)
        marks.setLiked("v", false)
        youTube.gate!!.complete(Unit)
        testScheduler.advanceTimeBy(20_000)
        assertEquals(listOf("like true", "like false"), youTube.calls)
        assertEquals(false, youTube.isLiked)
        assertEquals(false, marks.marks.value[like])
    }

    @Test
    fun guestIsAskedToSignIn() = test { marks ->
        accounts.value = AccountState(emptyList())
        marks.setLiked("v", true)
        accounts.value = AccountState(listOf(account(1, isSelected = false)))
        marks.setLiked("v", true)
        assertEquals(listOf(MarkProblem.SignInNeeded(false), MarkProblem.SignInNeeded(true)), problems)
        assertEquals(emptyMap<Mark, Boolean>(), marks.marks.value)
        assertEquals(emptyList<String>(), youTube.calls)
    }

    @Test
    fun marksBelongToAnAccount() = test { marks ->
        marks.setLiked("v", true)
        accounts.value = AccountState(listOf(account(2, isSelected = true)))
        testScheduler.advanceTimeBy(20_000)
        assertEquals(emptyMap<Mark, Boolean>(), marks.marks.value)
        assertEquals(emptyList<MarkProblem>(), problems)
    }

    @Test
    fun commentIsToggledOnlyWhenNeeded() = test { marks ->
        val comment = Comment("c", "text", null, null, null, null, null, null, likeKey = "key")
        marks.setLiked(comment, true)
        marks.setLiked(comment, false)
        marks.setLiked(comment.copy(id = "none", likeKey = null), true)
        assertEquals(listOf("toggle key", "toggle key"), youTube.calls)
    }

    @Test
    fun countFollowsTheMark() {
        assertEquals("1", countWithMark(null, wasMarked = false, isMarked = true))
        assertEquals("13", countWithMark("12", wasMarked = false, isMarked = true))
        assertEquals(null, countWithMark("1", wasMarked = true, isMarked = false))
        assertEquals("1.5K", countWithMark("1.5K", wasMarked = false, isMarked = true))
        assertEquals("12", countWithMark("12", wasMarked = true, isMarked = true))
    }

    @Test
    fun videoGetsIntoAPlaylistAndOut() = test { marks ->
        val mark = Mark.InPlaylist("WL", "v")
        marks.setInPlaylist("WL", Video("v", "V"), true)
        testScheduler.advanceTimeBy(20_000)
        assertEquals(true, marks.marks.value[mark])
        marks.setInPlaylist("WL", Video("v", "V"), false)
        testScheduler.advanceTimeBy(20_000)
        assertEquals(false, marks.marks.value[mark])
        assertEquals(listOf("WL true", "WL false"), youTube.calls)
        assertEquals(emptyList<MarkProblem>(), problems)
    }

    @Test
    fun fullPlaylistIsTold() = test { marks ->
        youTube.takes = false
        marks.setInPlaylist("WL", Video("v", "V"), true)
        testScheduler.advanceTimeBy(20_000)
        assertEquals(false, marks.marks.value[Mark.InPlaylist("WL", "v")])
        assertEquals(listOf<MarkProblem>(MarkProblem.NotSaved), problems)
    }

    @Test
    fun playlistNotListedIsTakenOnTrust() = test { marks ->
        marks.setInPlaylist("PL1", Video("v", "V"), true)
        testScheduler.advanceTimeBy(20_000)
        assertEquals(true, marks.marks.value[Mark.InPlaylist("PL1", "v")])
        assertEquals(emptyList<MarkProblem>(), problems)
    }

    @Test
    fun titleCannotBreakTheRequest() {
        assertEquals("a 'b' c/d e", newPlaylistTitle(" a \"b\" c\\d\n\te "))
    }

    @Test
    fun newPlaylistGetsTheTitleGiven() = runTest {
        val titles = mutableListOf<Any?>()
        val repository = YouTubeRepository(
            service<ContentService>(),
            service<MediaItemService> { name, arguments ->
                assertEquals("createPlaylistObserve", name)
                titles += arguments.first()
                Observable.empty<Void>()
            },
            service<CommentsService>(),
            service<LiveChatService>(),
        )
        repository.createPlaylist("Music", video = null)
        repository.createPlaylist("Films", Video("v", "V"))
        assertEquals(listOf<Any?>("Music", "Films"), titles)
    }

    private inline fun <reified T> service(crossinline answer: (String, List<Any?>) -> Any? = { name, _ -> error(name) }): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, arguments ->
            answer(method.name, arguments?.toList().orEmpty())
        } as T
}
