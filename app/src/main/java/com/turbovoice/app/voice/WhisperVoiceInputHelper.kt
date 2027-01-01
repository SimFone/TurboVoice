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
// Live engine (owner, 2026-12-31): by default the voice streams to DeepInfra's realtime model
// (LiveSession), which types only the words said; this Whisper path is the backup when the
// live engine fails, the "Whisper only" setting, other languages and MDM-set servers. The
// microphone (noise filter or plain) is a setting.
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
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "TurboVoiceHelper"
// Messages for onError that the callers also tell apart.
internal const val WEAK_SIGNAL = "Weak signal. Try again"
internal const val NO_INTERNET = "No internet"
internal const val DIDNT_CATCH = "Didn't catch that"
internal const val TOO_SHORT = "Recording too short"

/* Where the audio goes (the built-in service, or the server address an MDM set) comes from
 * VoiceServer: the built-in endpoint takes the multipart field `audio` with the model in the
 * address; an OpenAI-style server takes `file` plus a `model` field. */

/**
 * Push-to-talk voice input: hold a key to record, release to send the clip to the hosted
 * Whisper API and get text back. Whisper outputs proper punctuation and capitalization on its
 * own, so no extra post-processing is needed for that.
 */
class WhisperVoiceInputHelper(
    private val context: Context,
    /** For callers waiting on every request (SpeechService): a too-short recording is always
     *  reported, even while an earlier clip is still being sent. */
    private val alwaysAnswers: Boolean = false,
) {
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

    /** How long recording goes on after the key comes up. */
    private val TAIL_MS = 250L

    /** The live session while the key is held (live engine), else null. */
    private var live: LiveSession? = null

    val isRecording: Boolean get() = recorder != null || live != null

    /** The language to listen for when another app names one ("en"); null = the phone's. */
    var language: String? = null

    private fun spokenLanguage(): String = language ?: Locale.getDefault().language

    /** The loudest sound since the last call, 0 to 32767; 0 when not recording. */
    fun level(): Int = live?.takeLevel() ?: try {
        recorder?.maxAmplitude ?: 0
    } catch (e: RuntimeException) {
        0
    }

    /** Clips being turned into text. */
    private val uploads = AtomicInteger(0)

    /** Whether this press goes to the live engine: the setting allows it, the phone is in
     *  English (the live model is English-only) and no other server is set by the MDM. */
    private fun usesLive(setup: VoiceSetup): Boolean =
        VoiceSettings.usesLive(context) && setup.key.isNotBlank() &&
            spokenLanguage() == "en" && VoiceServer.base(setup).isEmpty()

    /** The microphones to try, the chosen one first (VoiceSettings.micSource). */
    private fun micSources(): List<Int> {
        val chosen = VoiceSettings.micSource(context)
        return listOf(chosen, MediaRecorder.AudioSource.MIC).distinct()
    }

    /** Call on key-down. Returns false if recording couldn't start. [onPartial] gets the words
     *  so far while the live engine listens (on the main thread). */
    fun startRecording(onPartial: (String) -> Unit = {}): Boolean {
        flushPendingStop()
        val setup = VoiceSettings.current(context)
        if (usesLive(setup)) {
            val myGeneration = generation
            for (source in micSources()) {
                val session = LiveSession(client, setup.key, source) { words ->
                    mainHandler.post { if (myGeneration == generation && live != null) onPartial(words) }
                }
                if (session.start()) {
                    live = session
                    return true
                }
            }
            Log.w(TAG, "live engine couldn't record; using Whisper")
        }
        val file = File(context.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
        outputFile = file
        // VOICE_COMMUNICATION is the call path, where the phone filters background
        // noise and echo (owner: DeepInfra "doesn't filter background noise"); the setting can
        // choose the plain MIC. Plain MIC if the phone won't record from the chosen one.
        for (source in micSources()) {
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
        val session = live
        if (session != null) {
            live = null
            finishLive(session, onResult, onError)
            return
        }
        val mr = recorder
        val file = outputFile
        recorder = null
        outputFile = null
        if (mr == null || file == null) {
            onError("Recording didn't start")
            return
        }
        // Keep recording a moment after the key comes up, so a word finished right at the
        // release isn't clipped (owner, 2026-12-31: "it lets a little off of the end").
        val stop = Runnable {
            pendingStop = null
            finishRecording(mr, file, onResult, onError)
        }
        pendingStop = PendingStop(stop, mr, file)
        mainHandler.postDelayed(stop, TAIL_MS)
    }

    /** A Whisper recording still running for [TAIL_MS] after the key came up. */
    private class PendingStop(val runnable: Runnable, val recorder: MediaRecorder, val file: File)

    private var pendingStop: PendingStop? = null

    /** Runs a pending stop now (a new press came during the tail). */
    private fun flushPendingStop() {
        val pending = pendingStop ?: return
        mainHandler.removeCallbacks(pending.runnable)
        pending.runnable.run()
    }

    private fun finishRecording(mr: MediaRecorder, file: File, onResult: (String) -> Unit, onError: (String) -> Unit) {
        try {
            mr.stop()
        } catch (e: Exception) {
            // Throws if almost no audio was captured (very quick tap) —
            // treat that as "nothing said" rather than a real error.
            Log.w(TAG, "stop() threw (likely too-short recording)", e)
            mr.release()
            file.delete()
            // An earlier clip is still being typed: keep its "Transcribing…" rather than covering it.
            if (alwaysAnswers || uploads.get() == 0) onError(TOO_SHORT)
            return
        }
        mr.release()
        Log.i(TAG, "recording stopped, uploading ${file.length()} bytes")

        val setup = VoiceSettings.current(context)
        if (setup.key.isBlank()) {
            onError("No voice key")
            file.delete()
            return
        }

        uploads.incrementAndGet()
        val myGeneration = generation
        Thread { sendToWhisper(file, trim = true, myGeneration, onResult, onError) }.start()
    }

    /** Live engine, on release: wait for the final words off the main thread. If the live
     *  engine failed, the recorded audio goes to Whisper as a WAV file. */
    private fun finishLive(session: LiveSession, onResult: (String) -> Unit, onError: (String) -> Unit) {
        val myGeneration = generation
        fun deliver(block: () -> Unit) {
            mainHandler.post { if (myGeneration == generation) block() }
        }
        uploads.incrementAndGet()
        Thread {
            when (val outcome = session.finish()) {
                is LiveSession.Outcome.Text -> {
                    uploads.decrementAndGet()
                    deliver { onResult(outcome.text) }
                }
                LiveSession.Outcome.Silent -> {
                    uploads.decrementAndGet()
                    deliver { onError(DIDNT_CATCH) }
                }
                is LiveSession.Outcome.Failed -> {
                    Log.w(TAG, "live engine failed (${outcome.reason}); sending the clip to Whisper")
                    val wav = File(context.cacheDir, "voice_${System.currentTimeMillis()}.wav")
                    try {
                        wav.outputStream().use {
                            it.write(LiveProtocol.wavHeader(outcome.pcm.size))
                            it.write(outcome.pcm)
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "couldn't write the clip", e)
                        wav.delete()
                        uploads.decrementAndGet()
                        deliver { onError("Voice error") }
                        return@Thread
                    }
                    sendToWhisper(wav, trim = false, myGeneration, onResult, onError)
                }
            }
        }.start()
    }

    /** Sends [file] to Whisper and delivers the text. Runs on a background thread; ends one
     *  of [uploads]. [trim]: cut silence off the ends first (AAC clips only). */
    private fun sendToWhisper(file: File, trim: Boolean, myGeneration: Int, onResult: (String) -> Unit, onError: (String) -> Unit) {
        // Give up on a poor connection rather than wait for ever. The timer runs here, apart from
        // the upload, because a stuck address lookup can't be interrupted.
        // AAC clips are 64 kbps; the live engine's WAV clips are 16 kHz 16-bit.
        val bytesPerMs = if (trim) 8 else 32
        val timeoutMs = WhisperRequest.timeoutMs(file.length() / bytesPerMs)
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
        val setup = VoiceSettings.current(context)
        val apiKey = setup.key
        val target = VoiceServer.transcription(setup)
        val phoneLanguage = spokenLanguage()
        run {
            // Try trimming silence off both ends before upload — smaller
            // file, faster round-trip. Falls back to the original
            // recording if trimming doesn't work out for any reason;
            // this should never be the thing that breaks voice-to-text.
            val trimmedFile = File(context.cacheDir, "voice_trimmed_${System.currentTimeMillis()}.m4a")
            val trimmed = if (trim) AudioTrimmer.trimSilence(file, trimmedFile) else AudioTrimmer.Result.UNTRIMMED
            if (trimmed == AudioTrimmer.Result.SILENT) {
                // Nothing loud enough to be speech: Whisper would only make something up.
                Log.i(TAG, "silent clip, not sent")
                file.delete()
                trimmedFile.delete()
                uploads.decrementAndGet()
                deliver { onError(DIDNT_CATCH) }
                return@run
            }
            val uploadFile = if (trimmed == AudioTrimmer.Result.TRIMMED) {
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
                    return@run
                }
                val answer = JSONObject(result.body)
                val text = cleaned(WhisperRequest.withoutSoundLabels(WhisperRequest.spokenText(answer.optString("text"), segmentsOf(answer))))
                Log.i(TAG, "transcription: ${text.length} chars")
                if (text.isEmpty()) {
                    deliver { onError(DIDNT_CATCH) }
                    return@run
                }
                deliver { onResult(text) }
            } catch (e: InterruptedIOException) { // a timeout: connected, but too slow
                Log.w(TAG, "timed out", e)
                deliver { onError(WEAK_SIGNAL) }
            } catch (e: IOException) {
                Log.e(TAG, "network error", e)
                deliver { onError(NO_INTERNET) }
            } catch (e: Exception) {
                Log.e(TAG, "transcription error", e)
                deliver { onError("Voice error") }
            } finally {
                file.delete()
                trimmedFile.delete()
                uploads.decrementAndGet()
            }
        }
    }

    /** Whisper's text, or "" when it's only noise or a known silence guess. Logs the length
     *  only, never the text. */
    private fun cleaned(text: String): String = when {
        WhisperRequest.isHallucination(text) -> {
            Log.i(TAG, "dropped a noise-only or silence-guess result (${text.length} chars)")
            ""
        }
        else -> text.trim()
    }

    /** The pieces of Whisper's answer with its own scores, for WhisperRequest.spokenText. Logs
     *  how many were kept, never their text. */
    private fun segmentsOf(answer: JSONObject): List<WhisperRequest.Segment> {
        val array = answer.optJSONArray("segments")
        if (array == null || array.length() == 0) {
            Log.i(TAG, "no pieces in the answer")
            return emptyList()
        }
        fun JSONObject.score(name: String): Double? =
            if (has(name) && !isNull(name)) optDouble(name).takeIf { !it.isNaN() } else null
        val segments = (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            WhisperRequest.Segment(o.optString("text"), o.score("no_speech_prob"), o.score("avg_logprob"), o.score("compression_ratio"))
        }
        Log.i(TAG, "kept ${segments.count { !WhisperRequest.isMadeUp(it) }} of ${segments.size} pieces")
        return segments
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
            .addFormDataPart(target.audioField, file.name, file.asRequestBody((if (file.name.endsWith(".wav")) "audio/wav" else "audio/m4a").toMediaTypeOrNull()))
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
        live?.cancel()
        live = null
        pendingStop?.let {
            mainHandler.removeCallbacks(it.runnable)
            try { it.recorder.stop() } catch (e: Exception) {}
            it.recorder.release()
            it.file.delete()
        }
        pendingStop = null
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
