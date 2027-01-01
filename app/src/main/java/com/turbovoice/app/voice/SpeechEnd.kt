package com.turbovoice.app.voice

/**
 * Notices when someone has stopped talking, for apps that start listening and leave it to the
 * speech service to finish. Pure, so it's unit-tested without Android.
 *
 * Levels are the loudest sound since the last one (0 to 32767); times are in milliseconds from
 * the start of the recording.
 */
class SpeechEnd(private val quietMs: Long = QUIET_MS) {
    private var loudest = 0
    private var lastLoudAt = 0L

    /** Whether any speech has been heard yet. */
    var heard = false
        private set

    /** True when the recording should end. */
    fun isOver(level: Int, atMs: Long): Boolean {
        if (level > loudest) loudest = level
        // Once there is speech, "loud" is measured against it, so a noisy room can still go quiet.
        if (level >= maxOf(SPEECH_LEVEL, loudest / 5)) {
            heard = true
            lastLoudAt = atMs
        }
        return when {
            atMs >= LONGEST_MS -> true
            heard -> atMs - lastLoudAt >= quietMs
            else -> atMs >= NOTHING_SAID_MS
        }
    }

    companion object {
        const val SPEECH_LEVEL = 2000
        const val QUIET_MS = 1_800L
        const val NOTHING_SAID_MS = 7_000L
        const val LONGEST_MS = 60_000L
    }
}
