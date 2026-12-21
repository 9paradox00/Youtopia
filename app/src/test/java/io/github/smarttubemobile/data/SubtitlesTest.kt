package io.github.smarttubemobile.data

import io.github.smarttubemobile.data.Subtitles.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitlesTest {
    private val english = Subtitles("en", "English", Kind.Author, isOriginal = true)
    private val heard = Subtitles("en", "English (auto-generated)", Kind.Automatic, isOriginal = true)
    private val brazilian = Subtitles("pt-BR", "Portuguese (Brazil)", Kind.Author)
    private val dub = Subtitles("de", "German (auto-generated)", Kind.Dub)
    private val russian = Subtitles("ru", "Russian", Kind.Translated)
    private val all = listOf(dub, heard, english, brazilian, russian)

    @Test
    fun authorsOnesComeFirstUnlessOthersAreWanted() {
        assertEquals(english, all.choose(listOf("en")))
        assertEquals(heard, all.choose(listOf("en"), preferAutomatic = true))
        // There are no automatic ones in it.
        assertEquals(brazilian, all.choose(listOf("pt-BR"), preferAutomatic = true))
    }

    @Test
    fun languagesAreTriedInOrder() {
        assertEquals(russian, all.choose(listOf("ru-RU", "en")))
        assertEquals(english, all.choose(listOf("fr", "en")))
        assertEquals(dub, all.choose(listOf("de")))
    }

    @Test
    fun anotherRegionWillDoIfThereIsNoRightOne() {
        assertEquals(brazilian, all.choose(listOf("pt-PT")))
        val european = brazilian.copy(language = "pt-PT", kind = Kind.Automatic)
        assertEquals(european, (all + european).choose(listOf("pt-PT")))
        // The same language: its code has changed.
        assertEquals("iw", listOf(english, english.copy(language = "iw")).choose(listOf("he"))?.language)
    }

    @Test
    fun videosOwnLanguageIsTheLastResort() {
        assertEquals(english, all.choose(listOf("fr")))
        assertEquals(heard, (all - english).choose(emptyList()))
        assertNull(emptyList<Subtitles>().choose(listOf("en")))
    }
}
