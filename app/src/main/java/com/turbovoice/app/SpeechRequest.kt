package com.turbovoice.app

import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.util.Log
import com.turbovoice.app.voice.SpeechEnd

/** What another app asked for. Its extras can be anything, so reading them never throws. */
class SpeechRequest private constructor(val language: String?, val partials: Boolean, val quietMs: Long) {
    companion object {
        fun from(intent: Intent): SpeechRequest = try {
            val extras = intent.extras ?: Bundle()
            @Suppress("DEPRECATION")
            val quiet = extras.get(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS) as? Number
            SpeechRequest(
                // "en-US", "en_US" or "en"
                extras.getString(RecognizerIntent.EXTRA_LANGUAGE)
                    ?.substringBefore('-')?.substringBefore('_')?.lowercase()?.takeIf { it.isNotBlank() },
                extras.getBoolean(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false),
                quiet?.toLong()?.coerceIn(1_000L, 10_000L) ?: SpeechEnd.QUIET_MS,
            )
        } catch (e: RuntimeException) {
            Log.w("TurboVoiceSpeech", "couldn't read the request's extras: ${e.javaClass.simpleName}")
            SpeechRequest(null, false, SpeechEnd.QUIET_MS)
        }
    }
}
