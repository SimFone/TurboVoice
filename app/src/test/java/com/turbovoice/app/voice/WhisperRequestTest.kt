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

    @Test fun englishGetsLanguageAndPrompt() {
        val f = WhisperRequest.formFields("en").toMap()
        assertEquals("0", f["temperature"])
        assertEquals("en", f["language"])
        assertEquals(WhisperRequest.ENGLISH_PROMPT, f["initial_prompt"])
    }

    @Test fun otherLanguagesGetNoPrompt() {
        val f = WhisperRequest.formFields("es").toMap()
        assertEquals("es", f["language"])
        assertFalse(f.containsKey("initial_prompt"))
    }

    @Test fun unknownLanguageIsLeftOut() {
        val f = WhisperRequest.formFields("xx").toMap()
        assertFalse(f.containsKey("language"))
        assertFalse(f.containsKey("initial_prompt"))
        assertEquals("0", f["temperature"])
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

    @Test fun keepsRealSpeech() {
        for (t in listOf("Thank you.", "Okay.", "OK", "Bye.", "Yes", "Thank you for the ride.", "I'll be there soon.", "I'm a kid at heart.")) {
            assertFalse(t, WhisperRequest.isHallucination(t))
        }
    }

    @Test fun dropsAReadBackOfThePrompt() {
        assertTrue(WhisperRequest.isPromptEcho(WhisperRequest.ENGLISH_PROMPT, "en"))
        for (t in listOf("Yes, see you.", "Is that okay?", "Hi, I'm texting you.")) {
            assertFalse(t, WhisperRequest.isPromptEcho(t, "en"))
        }
        assertFalse(WhisperRequest.isPromptEcho(WhisperRequest.ENGLISH_PROMPT, "es"))
    }

    @Test fun waitsLongerForLongerClipsUpToALimit() {
        assertEquals(15_000L, WhisperRequest.timeoutMs(0))
        assertEquals(20_000L, WhisperRequest.timeoutMs(80_000)) // 10 seconds of speech
        assertEquals(45_000L, WhisperRequest.timeoutMs(10_000_000))
    }
}
