// TurboVoice: one live voice session (owner's choice, 2026-12-31). While the trigger key is
// held, 16 kHz mono PCM16 from AudioRecord streams over a WebSocket to DeepInfra's realtime
// transcription (OpenAI Realtime protocol); partial words go to the overlay, and on release
// the final transcript is pasted. Every chunk is also kept, so the clip can go to Whisper if
// the live engine fails. Logs event types, timings and lengths: never text, audio or the key.
package com.turbovoice.app.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.util.Base64
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.ByteArrayOutputStream

private const val TAG = "TurboVoiceLive"

class LiveSession(
    private val client: OkHttpClient,
    private val apiKey: String,
    private val micSource: Int,
    /** New partial text (all words so far), called on a background thread. */
    private val onPartial: (String) -> Unit,
) {
    sealed class Outcome {
        /** The words that were said. */
        class Text(val text: String) : Outcome()

        /** Nothing loud enough to be speech: type nothing, don't ask Whisper. */
        object Silent : Outcome()

        /** The live engine didn't work: [pcm] is the whole recording, for Whisper. */
        class Failed(val reason: String, val pcm: ByteArray) : Outcome()
    }

    private val lock = Object()
    private val pcm = ByteArrayOutputStream()
    private val pending = ArrayList<ByteArray>() // chunks recorded before the socket opened
    private var record: AudioRecord? = null
    private var reader: Thread? = null
    private var socket: WebSocket? = null
    @Volatile private var running = false
    private var opened = false
    private var failure: String? = null
    private val finals = ArrayList<String>()
    private val partial = StringBuilder()
    private var lastEventAt = 0L
    private var finalsSinceCommit = 0
    private var peak = 0.0
    @Volatile private var loudest = 0 // since takeLevel() was last called
    private val startedAt = System.currentTimeMillis()

    /** Starts recording and connecting. False if the microphone couldn't start. */
    @SuppressLint("MissingPermission") // the app screen asks for RECORD_AUDIO
    fun start(): Boolean {
        val minBuf = AudioRecord.getMinBufferSize(
            LiveProtocol.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val ar = try {
            AudioRecord(
                micSource, LiveProtocol.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, LiveProtocol.CHUNK_BYTES * 4)
            )
        } catch (e: Exception) {
            Log.w(TAG, "AudioRecord failed for source $micSource", e)
            return false
        }
        if (ar.state != AudioRecord.STATE_INITIALIZED) {
            Log.w(TAG, "AudioRecord not ready for source $micSource")
            ar.release()
            return false
        }
        try {
            ar.startRecording()
        } catch (e: Exception) {
            Log.w(TAG, "startRecording failed", e)
            ar.release()
            return false
        }
        record = ar
        running = true
        Log.i(TAG, "recording started (source $micSource), connecting")

        val request = Request.Builder()
            .url(LiveProtocol.URL)
            .addHeader("Authorization", "Bearer $apiKey")
            .build()
        socket = client.newWebSocket(request, listener)

        reader = Thread {
            val buf = ByteArray(LiveProtocol.CHUNK_BYTES)
            while (running) {
                val n = ar.read(buf, 0, buf.size)
                if (n <= 0) continue
                val chunk = buf.copyOf(n)
                val level = LiveProtocol.rms(chunk, n)
                loudest = maxOf(loudest, LiveProtocol.peak(chunk, n))
                synchronized(lock) {
                    pcm.write(chunk)
                    if (level > peak) peak = level
                    if (opened && failure == null) send(chunk) else pending += chunk
                }
            }
        }.also { it.start() }
        return true
    }

    /** Stops recording, waits for the final words and returns what happened. Blocking: call it
     *  off the main thread. */
    fun finish(): Outcome {
        // Keep listening a moment after the key comes up, so the last word isn't clipped.
        Thread.sleep(250)
        running = false
        reader?.join(1000)
        try { record?.stop() } catch (e: Exception) {}
        record?.release()
        record = null
        val audio = synchronized(lock) { pcm.toByteArray() }
        val seconds = audio.size / (LiveProtocol.SAMPLE_RATE * 2.0)
        Log.i(TAG, "recording stopped: ${"%.1f".format(seconds)} s, peak ${peak.toInt()}")

        // Wait for the socket if it is still opening (at most 4 s from release).
        val releasedAt = System.currentTimeMillis()
        val deadline = releasedAt + 4000
        while (System.currentTimeMillis() < deadline) {
            val ready = synchronized(lock) { opened || failure != null }
            if (ready) break
            Thread.sleep(50)
        }
        val commitAt: Long
        synchronized(lock) {
            if (opened && failure == null) {
                socket?.send(JSONObject().put("type", "input_audio_buffer.commit").toString())
            }
            commitAt = System.currentTimeMillis()
            lastEventAt = commitAt
            finalsSinceCommit = 0
        }
        // Collect the final transcripts. Done when: a final came after the commit and the
        // server has been quiet for 0.6 s; or there are finals (sent during speech) and it has
        // been quiet for 1.5 s; or 4 s have passed since the commit.
        while (System.currentTimeMillis() - commitAt < 4000) {
            val done = synchronized(lock) {
                val quiet = System.currentTimeMillis() - lastEventAt
                failure != null || !opened ||
                    (finalsSinceCommit > 0 && quiet > 600) ||
                    (finals.isNotEmpty() && quiet > 1500)
            }
            if (done) break
            Thread.sleep(50)
        }
        socket?.close(1000, null)

        synchronized(lock) {
            val text = LiveProtocol.join(finals).ifEmpty { partial.toString().trim() }
            Log.i(
                TAG, "live result: ${text.length} chars, ${finals.size} final piece(s), " +
                    "${System.currentTimeMillis() - releasedAt} ms after release" +
                    (failure?.let { ", failed: $it" } ?: "")
            )
            return when {
                text.isNotEmpty() -> Outcome.Text(text)
                peak < LiveProtocol.SPEECH_LEVEL -> Outcome.Silent
                failure != null -> Outcome.Failed(failure!!, audio)
                !opened -> Outcome.Failed("not connected", audio)
                else -> Outcome.Failed("no transcript", audio)
            }
        }
    }

    /** The loudest sound since the last call, 0 to 32767. */
    fun takeLevel(): Int = loudest.also { loudest = 0 }

    /** Throws the session away (field lost focus, cancelled). */
    fun cancel() {
        running = false
        try { record?.stop() } catch (e: Exception) {}
        record?.release()
        record = null
        socket?.cancel()
    }

    private fun send(chunk: ByteArray) {
        val event = JSONObject()
            .put("type", "input_audio_buffer.append")
            .put("audio", Base64.encodeToString(chunk, Base64.NO_WRAP))
        socket?.send(event.toString())
    }

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            Log.i(TAG, "connected in ${System.currentTimeMillis() - startedAt} ms")
            val format = JSONObject().put("type", "audio/pcm").put("rate", LiveProtocol.SAMPLE_RATE)
            val session = JSONObject()
                .put("type", "transcription")
                .put("audio", JSONObject().put("input", JSONObject().put("format", format)))
            webSocket.send(JSONObject().put("type", "session.update").put("session", session).toString())
            synchronized(lock) {
                opened = true
                for (chunk in pending) send(chunk)
                pending.clear()
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val event = try { JSONObject(text) } catch (e: Exception) { return }
            val type = event.optString("type")
            val kind = LiveProtocol.kind(type)
            var show: String? = null
            synchronized(lock) {
                lastEventAt = System.currentTimeMillis()
                when (kind) {
                    LiveProtocol.Kind.PARTIAL -> {
                        partial.append(event.optString("delta"))
                        show = LiveProtocol.join(finals + partial.toString())
                    }
                    LiveProtocol.Kind.FINAL -> {
                        val piece = event.optString("transcript").ifEmpty { event.optString("text") }
                        finals += piece
                        finalsSinceCommit++
                        partial.setLength(0)
                        show = LiveProtocol.join(finals)
                        Log.i(TAG, "event $type (${piece.length} chars)")
                    }
                    LiveProtocol.Kind.ERROR -> {
                        val code = event.optJSONObject("error")?.optString("code").orEmpty()
                        failure = "error event $type $code".trim()
                        Log.w(TAG, failure!!)
                    }
                    LiveProtocol.Kind.OTHER -> Log.i(TAG, "event $type")
                }
            }
            show?.let(onPartial)
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            synchronized(lock) {
                if (failure == null) failure = "connection ${response?.code ?: ""} ${t.javaClass.simpleName}".trim()
                Log.w(TAG, "live connection failed: $failure")
            }
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            Log.i(TAG, "closed ($code)")
        }
    }
}
