package com.turbovoice.app.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhisperRequestTest {
    @Test fun phoneLanguageMapsToWhisper() {
        assertEquals("en", WhisperRequest.whisperLanguage("en"))
        assertEquals("es", WhisperRequest.whisperLanguage("ES"))
        assertEquals("en", WhisperRequest.whisperLanguage("en-US"))
        assertEquals("he", WhisperRequest.whisperLanguage("iw"))
        assertEquals("id", WhisperRequest.whisperLanguage("in"))
        assertEquals("no", WhisperRequest.whisperLanguage("nb"))
        assertNull(WhisperRequest.whisperLanguage("xx"))
        assertNull(WhisperRequest.whisperLanguage(""))
        assertNull(WhisperRequest.whisperLanguage(null))
    }

    @Test fun noPromptInAnyLanguage() {
        val en = WhisperRequest.formFields("en").toMap()
        assertEquals("0", en["temperature"])
        assertEquals("en", en["language"])
        assertFalse(en.containsKey("initial_prompt"))
        assertFalse(WhisperRequest.formFields("es").toMap().containsKey("initial_prompt"))
    }

    @Test fun unknownLanguageIsLeftOut() {
        val f = WhisperRequest.formFields("xx").toMap()
        assertFalse(f.containsKey("language"))
        assertEquals("0", f["temperature"])
    }

    private fun seg(t: String, ns: Double? = 0.01, lp: Double? = -0.2, cr: Double? = 1.3) =
        WhisperRequest.Segment(t, ns, lp, cr)

    @Test fun dropsPiecesWhisperMarksAsNotSpeech() {
        val pieces = listOf(seg(" Meet me at the store."), seg(" I'm a kid.", ns = 0.9, lp = -1.4))
        assertEquals("Meet me at the store.", WhisperRequest.spokenText(" Meet me at the store. I'm a kid.", pieces))
        assertEquals("", WhisperRequest.spokenText(" Thanks.", listOf(seg(" Thanks.", ns = 0.8, lp = -1.2))))
    }

    @Test fun dropsRepeatingPieces() {
        val pieces = listOf(seg(" Hello."), seg(" la la la la la la la la", cr = 3.1))
        assertEquals("Hello.", WhisperRequest.spokenText("Hello. la la la la la la la la", pieces))
    }

    @Test fun keepsTextWhenNothingIsDropped() {
        val full = " Okay, see you at five."
        assertEquals("Okay, see you at five.", WhisperRequest.spokenText(full, listOf(seg(" Okay,"), seg(" see you at five."))))
        assertEquals("Okay, see you at five.", WhisperRequest.spokenText(full, emptyList()))
        // Missing scores never drop a piece; a high no-speech score alone isn't enough.
        assertEquals("Okay, see you at five.", WhisperRequest.spokenText(full, listOf(seg(full, ns = null, lp = null, cr = null))))
        assertEquals("Okay, see you at five.", WhisperRequest.spokenText(full, listOf(seg(full, ns = 0.9, lp = -0.3))))
    }

    @Test fun dropsNoiseHallucinations() {
        for (t in listOf(" you ", "You.", "Thanks for watching!", ".", "...", "[Music]", "[BLANK_AUDIO]", "")) {
            assertTrue(t, WhisperRequest.isHallucination(t))
        }
    }

    @Test fun dropsOddSilenceGuesses() {
        for (t in listOf("I'm a kid.", "I'm a kid", "The end.")) {
            assertTrue(t, WhisperRequest.isHallucination(t))
        }
    }

    /** What gets typed, "" for nothing. */
    private fun typed(text: String): String =
        WhisperRequest.withoutSoundLabels(text).let { if (WhisperRequest.isHallucination(it)) "" else it }

    @Test fun neverTypesSoundsAsWords() {
        for (t in listOf("(whistling)", "[Whistling]", "*whistling*", "*crickets*", "*Crickets chirping*", "**crickets**", "*crickets*.", "*a* *b*", "Whistling.", "(whistles) (whistling)", "♪♪", "[Music playing]", "(wind blowing)")) {
            assertEquals(t, "", typed(t))
        }
        assertEquals("I'll be there soon.", typed("(whistling) I'll be there soon."))
        assertEquals("I'll be there soon.", typed("I'll be there soon (whistling)."))
        assertEquals("I'll be there soon.", typed("I'll be *crickets* there soon."))
    }

    @Test fun keepsWordsThatOnlyLookLikeSounds() {
        for (t in listOf("He was whistling in the barn.", "Call (555) 123-4567.", "Bring the music book.", "Bring two (or three) loaves.", "2 * 3 * 4")) {
            assertEquals(t, typed(t))
        }
    }

    @Test fun keepsRealSpeech() {
        for (t in listOf("Thank you.", "Okay.", "OK", "Bye.", "Yes", "Thank you for the ride.", "I'll be there soon.", "I'm a kid at heart.")) {
            assertFalse(t, WhisperRequest.isHallucination(t))
        }
    }

    @Test fun waitsLongerForLongerClipsUpToALimit() {
        assertEquals(15_000L, WhisperRequest.timeoutMs(0))
        assertEquals(20_000L, WhisperRequest.timeoutMs(10_000))
        assertEquals(45_000L, WhisperRequest.timeoutMs(600_000))
    }
}
