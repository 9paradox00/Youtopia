package io.github.youtopia.data

import android.app.Application
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlaylistRequestsTest {
    @Before
    fun setUp() {
        GlobalPreferences.instance(RuntimeEnvironment.getApplication())
    }

    @Test
    fun answerHasTheIdOrTheReason() {
        assertEquals("PL1", PlaylistRequests.id("""{"playlistId":"PL1"}"""))
        assertEquals("No channel", refusal("""{"error":{"code":400,"message":"No channel"}}"""))
        assertEquals(null, refusal("""{"responseContext":{}}"""))
        assertEquals(null, refusal("<html>"))
    }

    @Test
    fun youTubesOwnPlaylistsAreNotLocal() {
        assertFalse(PlaylistRequests.isLocal("WL"))
        assertFalse(PlaylistRequests.isLocal("PLUl4u3cNGP61MdtwGTqZA0MreSaDybji8"))
    }

    private fun refusal(answer: String) = assertThrows(PlaylistRefused::class.java) { PlaylistRequests.id(answer) }.reason
}
