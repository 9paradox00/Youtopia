package io.github.youtopia.playback

import io.github.youtopia.data.Mark
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayingLikeTest {
    private val video = MutableStateFlow<String?>("a")
    private val marks = MutableStateFlow(emptyMap<Mark, Boolean>())
    private val hasAccount = MutableStateFlow(true)
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val shown = mutableListOf<Boolean?>()
    private val like = PlayingLike(video, marks, hasAccount) { id, isLiked -> marks.value += Mark.VideoLike(id) to isLiked }

    init {
        scope.launch { like.isLiked.collect(shown::add) }
    }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun isTurnedOnAndOff() {
        like.toggle()
        like.toggle()
        assertEquals(listOf(false, true, false), shown)
    }

    @Test
    fun whatWasLikedBeforeIsTakenBack() {
        like.onLoaded("a", true)
        like.toggle()
        assertEquals(mapOf<Mark, Boolean>(Mark.VideoLike("a") to false), marks.value)
        assertEquals(listOf(false, true, false), shown)
    }

    @Test
    fun isForOneVideo() {
        like.onLoaded("a", true)
        video.value = "b"
        assertEquals(listOf(false, true, false), shown)
        // Of the one before, late.
        like.onLoaded("a", false)
        like.toggle()
        assertEquals(mapOf<Mark, Boolean>(Mark.VideoLike("b") to true), marks.value)
    }

    @Test
    fun isNotThereWithoutAnAccount() {
        hasAccount.value = false
        like.toggle()
        assertEquals(listOf(false, null), shown)
        assertEquals(emptyMap<Mark, Boolean>(), marks.value)
    }
}
