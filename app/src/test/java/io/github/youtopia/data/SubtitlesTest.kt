package io.github.youtopia.data

import io.github.youtopia.data.Subtitles.Kind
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

    private fun track(language: String, kind: Subtitles.Kind, url: String = "$language/$kind") =
        SubtitleTrack(url, Subtitles(language, language, kind))

    @Test
    fun originalSoundTellsTheLanguage() {
        assertEquals("ru", originalAudioLanguage(listOf("en.10", "ru.4", "de.3")))
        assertEquals(null, originalAudioLanguage(listOf("en.10", "de")))
        assertEquals(null, originalAudioLanguage(emptyList()))
    }

    @Test
    fun ownSubtitlesInTheVideosLanguageAreOriginal() {
        val tracks = listOf(
            track("en", Subtitles.Kind.Author),
            track("ru", Subtitles.Kind.Author),
            track("ru-RU", Subtitles.Kind.Author),
            track("ru", Subtitles.Kind.Automatic),
            track("de", Subtitles.Kind.Dub),
            track("fr", Subtitles.Kind.Translated),
        )
        val original = tracks.markOriginal("ru-RU").filter { it.subtitles.isOriginal }.map { it.url }
        assertEquals(listOf("ru-RU/Author", "ru/Automatic"), original)
    }

    @Test
    fun withoutOriginalSoundWhatYouTubeHeardTellsTheLanguage() {
        val tracks = listOf(track("de", Subtitles.Kind.Dub), track("en", Subtitles.Kind.Author), track("en", Subtitles.Kind.Automatic))
        assertEquals(listOf("en/Author", "en/Automatic"), tracks.markOriginal(null).filter { it.subtitles.isOriginal }.map { it.url })
        assertEquals(emptyList<SubtitleTrack>(), listOf(track("en", Subtitles.Kind.Author)).markOriginal(null).filter { it.subtitles.isOriginal })
    }

    @Test
    fun translationsDoNotRepeatTheVideosOwn() {
        val tracks = listOf(
            track("en", Subtitles.Kind.Automatic, url = "a"),
            track("de", Subtitles.Kind.Dub, url = "b"),
            track("en", Subtitles.Kind.Translated, url = "a"),
            track("de", Subtitles.Kind.Translated, url = "a&tlang=de"),
            track("fr", Subtitles.Kind.Translated, url = "a&tlang=fr"),
        )
        assertEquals(listOf("a", "b", "a&tlang=fr"), tracks.withoutRepeats().map { it.url })
    }
}
