package com.turbovoice.app

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.RemoteException
import android.os.SystemClock
import android.provider.Settings
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.turbovoice.app.voice.DIDNT_CATCH
import com.turbovoice.app.voice.KeyShare
import com.turbovoice.app.voice.NO_INTERNET
import com.turbovoice.app.voice.SpeechEnd
import com.turbovoice.app.voice.TOO_SHORT
import com.turbovoice.app.voice.VoiceSettings
import com.turbovoice.app.voice.WEAK_SIGNAL
import com.turbovoice.app.voice.WhisperVoiceInputHelper

/**
 * TurboVoice as the phone's speech-to-text service: an app with its own voice button listens
 * through Android's SpeechRecognizer, and the words go back to that app. It needs the microphone
 * permission and a voice key, and no accessibility. Hold-to-talk
 * (TurboVoiceAccessibilityService) is separate and doesn't use this.
 *
 * Any app may use it (the owner's choice, 2027-01-01). Android itself checks that the asking app
 * may use the microphone. The app shows its own "listening" sign, so none is drawn here.
 *
 * Every request must end in exactly one results() or error(): until then the base class turns
 * other requests away as busy.
 */
class SpeechService : RecognitionService() {

    private val handler = Handler(Looper.getMainLooper())
    private val helper by lazy { WhisperVoiceInputHelper(this, alwaysAnswers = true) }

    /** The app being listened to or answered, else null. Main thread only. */
    private var client: RecognitionService.Callback? = null
    private var listening = false
    private var watch: Runnable? = null

    override fun onStartListening(recognizerIntent: Intent, listener: RecognitionService.Callback) {
        dropCurrent()
        if (!VoiceSettings.servesOtherApps(this)) {
            fail(listener, SpeechRecognizer.ERROR_CLIENT)
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "TurboVoice has no microphone permission")
            fail(listener, SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
            return
        }
        if (!VoiceSettings.hasApiKey(this)) {
            KeyShare.syncAsync(this) // another Turbo app may have one; the next request uses it
            Toast.makeText(this, R.string.toast_no_voice_key, Toast.LENGTH_LONG).show()
            fail(listener, SpeechRecognizer.ERROR_CLIENT)
            return
        }
        val request = Request.from(recognizerIntent)
        helper.language = request.language
        val started = helper.startRecording { words ->
            if (client === listener && request.partials && words.isNotBlank()) {
                tell { listener.partialResults(textBundle(words)) }
            }
        }
        if (!started) {
            fail(listener, SpeechRecognizer.ERROR_AUDIO)
            return
        }
        client = listener
        listening = true
        tell { listener.readyForSpeech(Bundle()) }
        watchForTheEnd(listener, SpeechEnd(request.quietMs))
    }

    /** The app says the user is done (for example its button was let go). */
    override fun onStopListening(listener: RecognitionService.Callback) = finish()

    override fun onCancel(listener: RecognitionService.Callback?) = dropCurrent()

    override fun onDestroy() {
        dropCurrent()
        super.onDestroy()
    }

    private fun watchForTheEnd(listener: RecognitionService.Callback, end: SpeechEnd) {
        val startedAt = SystemClock.elapsedRealtime()
        val tick = object : Runnable {
            override fun run() {
                if (client !== listener || !listening) return
                val level = helper.level()
                val before = end.heard
                val over = end.isOver(level, SystemClock.elapsedRealtime() - startedAt)
                if (end.heard && !before) tell { listener.beginningOfSpeech() }
                // Android's scale for this runs from about -2 to 10.
                tell { listener.rmsChanged(StatusStrip.loudnessOf(level) * 12f - 2f) }
                if (over) finish() else handler.postDelayed(this, 100)
            }
        }
        watch = tick
        handler.postDelayed(tick, 100)
    }

    private fun finish() {
        val listener = client ?: return
        if (!listening) return // already being turned into text
        stopWatching()
        tell { listener.endOfSpeech() }
        helper.stopRecordingAndTranscribe(
            onResult = { text ->
                if (client === listener) {
                    client = null
                    tell { listener.results(textBundle(text)) }
                }
            },
            onError = { message ->
                if (client === listener) {
                    client = null
                    Log.w(TAG, "voice error: $message")
                    fail(listener, errorFor(message))
                }
            },
        )
    }

    private fun dropCurrent() {
        stopWatching()
        client = null
        helper.cancel()
    }

    private fun stopWatching() {
        listening = false
        watch?.let { handler.removeCallbacks(it) }
        watch = null
    }

    private fun fail(listener: RecognitionService.Callback, code: Int) = tell { listener.error(code) }

    /** The asking app may be gone; that's no reason to crash. */
    private inline fun tell(call: () -> Unit) {
        try {
            call()
        } catch (e: RemoteException) {
            Log.i(TAG, "the asking app is gone")
        }
    }

    private fun textBundle(text: String) = Bundle().apply {
        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
    }

    private fun errorFor(message: String): Int = when (message) {
        NO_INTERNET -> SpeechRecognizer.ERROR_NETWORK
        WEAK_SIGNAL -> SpeechRecognizer.ERROR_NETWORK_TIMEOUT
        DIDNT_CATCH, TOO_SHORT -> SpeechRecognizer.ERROR_NO_MATCH
        else -> SpeechRecognizer.ERROR_SERVER
    }

    /** What the other app asked for. Its extras can be anything, so nothing here may throw. */
    private class Request(val language: String?, val partials: Boolean, val quietMs: Long) {
        companion object {
            fun from(intent: Intent): Request = try {
                val extras = intent.extras ?: Bundle()
                @Suppress("DEPRECATION")
                val quiet = extras.get(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS) as? Number
                Request(
                    // "en-US", "en_US" or "en"
                    extras.getString(RecognizerIntent.EXTRA_LANGUAGE)
                        ?.substringBefore('-')?.substringBefore('_')?.lowercase()?.takeIf { it.isNotBlank() },
                    extras.getBoolean(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false),
                    quiet?.toLong()?.coerceIn(1_000L, 10_000L) ?: SpeechEnd.QUIET_MS,
                )
            } catch (e: RuntimeException) {
                Log.w(TAG, "couldn't read the request's extras: ${e.javaClass.simpleName}")
                Request(null, false, SpeechEnd.QUIET_MS)
            }
        }
    }

    companion object {
        private const val TAG = "TurboVoiceSpeech"

        /** Whether TurboVoice is the phone's default speech service, or null when the phone
         *  won't say. The setting's name isn't in the public API. */
        fun isDefault(context: Context): Boolean? = try {
            val chosen = Settings.Secure.getString(context.contentResolver, "voice_recognition_service")
            ComponentName.unflattenFromString(chosen.orEmpty())?.packageName == context.packageName
        } catch (e: SecurityException) {
            null
        }
    }
}
