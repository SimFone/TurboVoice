package com.turbovoice.app.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechEndTest {
    /** Feeds a level every 100 ms and returns when the recording ended. */
    private fun endsAt(end: SpeechEnd, level: (Long) -> Int): Long {
        var t = 0L
        while (!end.isOver(level(t), t)) t += 100
        return t
    }

    @Test fun endsSoonAfterTheLastWord() {
        val end = SpeechEnd()
        assertEquals(3_000L + SpeechEnd.QUIET_MS, endsAt(end) { if (it in 1_000..3_000) 9_000 else 200 })
        assertTrue(end.heard)
    }

    @Test fun aShortPauseDoesNotEndIt() {
        val end = SpeechEnd()
        assertEquals(5_000L + SpeechEnd.QUIET_MS, endsAt(end) { if (it in 0..2_000 || it in 3_000..5_000) 9_000 else 200 })
    }

    @Test fun backgroundNoiseStillCountsAsQuietAfterSpeech() {
        assertEquals(2_000L + SpeechEnd.QUIET_MS, endsAt(SpeechEnd()) { if (it <= 2_000) 20_000 else 3_000 })
    }

    @Test fun givesUpWhenNothingIsSaid() {
        val end = SpeechEnd()
        assertEquals(SpeechEnd.NOTHING_SAID_MS, endsAt(end) { 300 })
        assertFalse(end.heard)
    }

    @Test fun neverRunsOnForEver() {
        assertEquals(SpeechEnd.LONGEST_MS, endsAt(SpeechEnd()) { 9_000 })
    }
}
