package io.github.smarttubemobile.playback

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.Locale

class VoiceTest {
    private val phone = Locale.getDefault()
    private val original = Voice("en\u2010us (original)")
    private val dub = Voice("ru (dubbed)")
    private val machine = Voice("ru (dubbed-auto)")
    private val german = Voice("de\u2010de (dubbed-auto)")
    private val described = Voice("fr (descriptive)")
    private val all = listOf(german, machine, dub, described, original)

    @Before
    fun setUp() = Locale.setDefault(Locale.forLanguageTag("ru"))

    @After
    fun tearDown() = Locale.setDefault(phone)

    @Test
    fun coresNamesAreUnderstood() {
        assertEquals("en" to Voice.Kind.Original, original.language to original.kind)
        assertEquals("de" to Voice.Kind.DubbedAutomatically, german.language to german.kind)
        assertEquals("Русский", dub.name())
        assertEquals("ru" to null, Voice("ru").let { it.language to it.kind })
    }

    @Test
    fun originalIsPlayedUnlessAnotherIsWanted() {
        assertEquals(original, all.choose(null))
        assertNull(listOf(Voice("en")).choose(null))
        assertNull(emptyList<Voice>().choose(dub))
    }

    @Test
    fun wantedLanguageIsLookedForInOtherVideos() {
        assertEquals(machine, all.choose(machine))
        // One made by people, if there are both.
        assertEquals(dub, all.choose(Voice("ru (original)")))
        assertEquals(machine, (all - dub).choose(dub))
        assertEquals(german, all.choose(Voice("de (dubbed)")))
        assertEquals(original, all.choose(Voice("ja (dubbed)")))
    }

    @Test
    fun descriptionsHaveToBeAskedFor() {
        assertEquals(described, all.choose(described))
        assertEquals(original, all.choose(Voice("fr (dubbed)")))
    }
}
