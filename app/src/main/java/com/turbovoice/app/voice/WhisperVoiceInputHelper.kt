// From TurboType (github.com/Ben-Showalter/TurboType), branch claude/fireworks-voice,
// app/src/main/java/com/turbotype/app/voice/WhisperVoiceInputHelper.kt (itself from TurboText's
// GroqVoiceInputHelper). Modified for TurboVoice:
//  - package name and log tag;
//  - no vibration here: TurboVoice's accessibility service buzzes when recording starts and when
//    the text lands (vibrateShort), as it did with Groq;
//  - AudioTrimmer is TurboVoice's own (com.turbovoice.app);
//  - "No voice key" is also the service's cue to offer the setup screen.
// Brought in line with TurboType's tuning (2026-12-29): VOICE_COMMUNICATION at 64 kbps, the
// phone's language, temperature 0 and the English prompt (WhisperRequest), a bare resend on
// 400/422, silence guesses dropped, the connection opened while Mic is held, timing logs
// (never the text), and no "Recording too short" over an upload still in flight.
package com.turbovoice.app.voice

import com.turbovoice.app.AudioTrimmer


import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Connection
import okhttp3.EventListener
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val TAG = "TurboVoiceHelper"
private const val WEAK_SIGNAL = "Weak signal. Try again"

/* Where the audio goes (the built-in service, or the server address an MDM set) comes from
 * VoiceServer: the built-in endpoint takes the multipart field `audio` with the model in the
 * address; an OpenAI-style server takes `file` plus a `model` field. */

/**
 * Push-to-talk voice input: hold a key to record, release to send the clip to the hosted
 * Whisper API and get text back. Whisper outputs proper punctuation and capitalization on its
 * own, so no extra post-processing is needed for that.
 */
class WhisperVoiceInputHelper(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /** bumped by cancel(), so an upload already under way is ignored. */
    @Volatile private var generation = 0

    val isRecording: Boolean get() = recorder != null

    /** Clips sent and not yet answered. Changed on the main thread only. */
    private var uploads = 0

    /** Call on key-down. Returns false if recording couldn't start. Always the phone's mic. */
    fun startRecording(): Boolean {
        val file = File(context.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
        outputFile = file
        // VOICE_COMMUNICATION is the call path, where the phone filters background
        // noise and echo (owner: DeepInfra "doesn't filter background noise"). Plain MIC if the
        // phone won't record from it.
        for (source in listOf(MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.MIC)) {
            val mr = newRecorder()
            try {
                mr.setAudioSource(source)
                mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                mr.setAudioChannels(1)
                mr.setAudioSamplingRate(16000)
                mr.setAudioEncodingBitRate(64000)
                mr.setOutputFile(file.absolutePath)
                mr.prepare()
                mr.start()
                recorder = mr
                Log.i(TAG, "recording started (source $source) -> ${file.name}")
                warmUp()
                return true
            } catch (e: Exception) {
                Log.w(TAG, "recording from source $source failed", e)
                try { mr.release() } catch (ignored: Exception) {}
            }
        }
        recorder = null
        file.delete()
        return false
    }

    /** while the user speaks, open the encrypted connection to the voice service
     *  (DNS, TCP, TLS), so the clip goes out on it at once on release. A HEAD to the server's
     *  root: no key, no audio. Skipped when a connection is already open or there's no key. */
    private fun warmUp() {
        try {
            val setup = VoiceSettings.current(context)
            if (setup.key.isBlank() || client.connectionPool.idleConnectionCount() > 0) return
            val root = VoiceServer.transcription(setup).url.toHttpUrlOrNull()
                ?.newBuilder()?.encodedPath("/")?.query(null)?.build() ?: return
            val started = System.currentTimeMillis()
            client.newCall(Request.Builder().url(root).head().build()).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    Log.i(TAG, "warm-up failed after ${System.currentTimeMillis() - started} ms: ${e.javaClass.simpleName}")
                }

                override fun onResponse(call: Call, response: Response) {
                    response.close()
                    Log.i(TAG, "connection ready in ${System.currentTimeMillis() - started} ms")
                }
            })
        } catch (e: Exception) {
            // Never let warming up get in the way of recording.
        }
    }

    /** times the phases of one upload, for the log. */
    private class Timing : EventListener() {
        private val start = System.currentTimeMillis()
        private var connectStart = -1L
        var connectMs = -1L
        var sentAt = -1L
        var headersAt = -1L
        var reused = true

        override fun connectStart(call: Call, inetSocketAddress: java.net.InetSocketAddress, proxy: java.net.Proxy) {
            reused = false
            connectStart = System.currentTimeMillis()
        }

        override fun connectionAcquired(call: Call, connection: Connection) {
            if (connectStart >= 0) connectMs = System.currentTimeMillis() - connectStart
        }

        override fun requestBodyEnd(call: Call, byteCount: Long) {
            sentAt = System.currentTimeMillis()
        }

        override fun responseHeadersStart(call: Call) {
            headersAt = System.currentTimeMillis()
        }

        fun summary(): String {
            val connect = if (reused) "reused connection" else "new connection $connectMs ms"
            val send = if (sentAt >= 0) "sent by ${sentAt - start} ms" else "send time unknown"
            val wait = if (sentAt >= 0 && headersAt >= 0) "service ${headersAt - sentAt} ms" else "service time unknown"
            return "$connect, $send, $wait"
        }
    }

    private fun newRecorder(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

    /** Call on key-up. Stops recording and uploads the clip in the background; onResult/onError
     *  are invoked on the main thread, unless cancel() was called in the meantime. */
    fun stopRecordingAndTranscribe(onResult: (String) -> Unit, onError: (String) -> Unit) {
        val mr = recorder
        val file = outputFile
        recorder = null
        outputFile = null
        if (mr == null || file == null) {
            onError("Recording didn't start")
            return
        }
        try {
            mr.stop()
        } catch (e: Exception) {
            // Throws if almost no audio was captured (very quick tap) —
            // treat that as "nothing said" rather than a real error.
            Log.w(TAG, "stop() threw (likely too-short recording)", e)
            mr.release()
            file.delete()
            // An earlier clip is still being typed: keep its "Transcribing…" rather than covering it.
            if (uploads == 0) onError("Recording too short")
            return
        }
        mr.release()
        Log.i(TAG, "recording stopped, uploading ${file.length()} bytes")

        val setup = VoiceSettings.current(context)
        val apiKey = setup.key
        val target = VoiceServer.transcription(setup)
        if (apiKey.isBlank()) {
            onError("No voice key")
            file.delete()
            return
        }

        val myGeneration = generation
        // Give up on a poor connection rather than wait for ever. The timer runs here, apart from
        // the upload, because a stuck address lookup can't be interrupted.
        val timeoutMs = WhisperRequest.timeoutMs(file.length())
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        var answered = false // main thread only
        val giveUp = Runnable {
            if (!answered && myGeneration == generation) {
                answered = true
                Log.w(TAG, "gave up after $timeoutMs ms")
                onError(WEAK_SIGNAL)
            }
        }
        mainHandler.postDelayed(giveUp, timeoutMs)
        fun deliver(block: () -> Unit) {
            mainHandler.post {
                mainHandler.removeCallbacks(giveUp)
                if (!answered && myGeneration == generation) {
                    answered = true
                    block()
                }
            }
        }

        val phoneLanguage = Locale.getDefault().language

        uploads++
        Thread {
            // Try trimming silence off both ends before upload — smaller
            // file, faster round-trip. Falls back to the original
            // recording if trimming doesn't work out for any reason;
            // this should never be the thing that breaks voice-to-text.
            val trimmedFile = File(context.cacheDir, "voice_trimmed_${System.currentTimeMillis()}.m4a")
            val uploadFile = if (AudioTrimmer.trimSilence(file, trimmedFile)) {
                Log.i(TAG, "trimmed ${file.length()} bytes -> ${trimmedFile.length()} bytes")
                trimmedFile
            } else {
                trimmedFile.delete()
                file
            }

            try {
                val started = System.currentTimeMillis()
                var result = upload(uploadFile, target, apiKey, WhisperRequest.formFields(phoneLanguage), deadline)
                if (result.code == 400 || result.code == 422) {
                    // The service refused the tuning fields: send the clip as before, so voice
                    // typing never breaks because of them.
                    Log.w(TAG, "voice service refused the extra fields (${result.code}); retrying without them")
                    result = upload(uploadFile, target, apiKey, emptyList(), deadline)
                }
                Log.i(TAG, "voice service answered ${result.code} in ${System.currentTimeMillis() - started} ms (${uploadFile.length()} bytes)")
                if (result.code !in 200..299) {
                    // A refused key: maybe another Turbo app has a newer one.
                    if (result.code == 401 || result.code == 403) KeyShare.syncAsync(context, force = true)
                    val message = when (result.code) {
                        401, 403 -> "Voice key not accepted"
                        402 -> "Voice credit used up"
                        429 -> "Voice limit reached, try later"
                        else -> "Voice service error ${result.code}"
                    }
                    deliver { onError(message) }
                    return@Thread
                }
                val text = cleaned(JSONObject(result.body).optString("text").trim(), phoneLanguage)
                Log.i(TAG, "transcription: ${text.length} chars")
                if (text.isEmpty()) {
                    deliver { onError("Didn't catch that") }
                    return@Thread
                }
                deliver { onResult(text) }
            } catch (e: InterruptedIOException) { // a timeout: connected, but too slow
                Log.w(TAG, "timed out", e)
                deliver { onError(WEAK_SIGNAL) }
            } catch (e: IOException) {
                Log.e(TAG, "network error", e)
                deliver { onError("No internet") }
            } catch (e: Exception) {
                Log.e(TAG, "transcription error", e)
                deliver { onError("Voice error") }
            } finally {
                file.delete()
                trimmedFile.delete()
                mainHandler.post { uploads-- }
            }
        }.start()
    }

    /** Whisper's text, or "" when it's only noise or a read-back of the prompt. Logs the
     *  length only, never the text. */
    private fun cleaned(text: String, phoneLanguage: String): String = when {
        WhisperRequest.isHallucination(text) -> {
            Log.i(TAG, "dropped a noise-only or silence-guess result (${text.length} chars)")
            ""
        }
        WhisperRequest.isPromptEcho(text, phoneLanguage) -> {
            Log.i(TAG, "dropped a result that only repeated the prompt")
            ""
        }
        else -> text
    }

    private class Answer(val code: Int, val body: String)

    /** One POST of [file] to [target] with the extra form [fields]. The key is never logged.
     *  An OpenAI-style server (set by the MDM) calls the prompt field `prompt`, not
     *  `initial_prompt`; it's renamed here. */
    private fun upload(
        file: File,
        target: VoiceServer.Transcription,
        apiKey: String,
        fields: List<Pair<String, String>>,
        deadline: Long,
    ): Answer {
        val builder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(target.audioField, file.name, file.asRequestBody("audio/m4a".toMediaTypeOrNull()))
        target.model?.let { builder.addFormDataPart("model", it) }
        for ((name, value) in fields) {
            val field = if (name == "initial_prompt" && target.audioField == "file") "prompt" else name
            builder.addFormDataPart(field, value)
        }
        val request = Request.Builder()
            .url(target.url)
            .addHeader("Authorization", "Bearer $apiKey")
            .post(builder.build())
            .build()
        val timing = Timing()
        val msLeft = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(1L)
        client.newBuilder().eventListener(timing).callTimeout(msLeft, TimeUnit.MILLISECONDS).build().newCall(request).execute().use { response ->
            val body = response.body?.string() ?: ""
            // DeepInfra's own endpoint reports how long the model ran; the rest is queue and network.
            val runtime = try {
                JSONObject(body).optJSONObject("inference_status")?.optLong("runtime_ms", -1L) ?: -1L
            } catch (e: Exception) {
                -1L
            }
            Log.i(TAG, "timing: ${timing.summary()}" + if (runtime >= 0) ", model ran $runtime ms" else "")
            return Answer(response.code, body)
        }
    }

    /** Discards an in-progress recording, or ignores an upload already under way. */
    fun cancel() {
        generation++
        try {
            recorder?.stop()
        } catch (e: Exception) {
            // fine — we're discarding it anyway
        }
        recorder?.release()
        recorder = null
        outputFile?.delete()
        outputFile = null
    }
}
