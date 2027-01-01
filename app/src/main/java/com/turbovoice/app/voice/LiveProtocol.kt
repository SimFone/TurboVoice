// TurboVoice: the pure parts of the live (streaming) voice engine, unit-tested without Android.
// DeepInfra's realtime transcription speaks OpenAI's Realtime transcription protocol over a
// WebSocket (owner's choice, 2026-12-31: live model by default, Whisper as the backup).
package com.turbovoice.app.voice

import java.nio.ByteBuffer
import java.nio.ByteOrder

object LiveProtocol {
    /** DeepInfra's streaming English model (NVIDIA cache-aware streaming ASR). */
    const val MODEL = "nvidia/Nemo3-ASR-Streaming"
    const val URL = "wss://api.deepinfra.com/v1/realtime?model=$MODEL"

    const val SAMPLE_RATE = 16000

    /** 100 ms of 16 kHz mono PCM16. */
    const val CHUNK_BYTES = SAMPLE_RATE / 10 * 2

    /** RMS level (PCM16 scale) above which a chunk counts as speech: the same line the
     *  silence trimmer uses (AudioTrimmer). A clip that never reaches it is silence. */
    const val SPEECH_LEVEL = 800.0

    enum class Kind { PARTIAL, FINAL, ERROR, OTHER }

    /** What an event type means to us. Matched loosely, so both the OpenAI names
     *  (`conversation.item.input_audio_transcription.delta` / `.completed`) and close variants
     *  (`transcription.delta`, `transcript.done`…) work. */
    fun kind(type: String): Kind {
        val t = type.lowercase()
        return when {
            t == "error" || t.endsWith(".error") || t.endsWith(".failed") -> Kind.ERROR
            !t.contains("transcri") -> Kind.OTHER
            t.endsWith(".delta") || t.endsWith(".partial") -> Kind.PARTIAL
            t.endsWith(".completed") || t.endsWith(".done") || t.endsWith(".final") -> Kind.FINAL
            else -> Kind.OTHER
        }
    }

    /** Final pieces joined into one text: trimmed, one space between pieces, blanks dropped. */
    fun join(finals: List<String>): String =
        finals.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

    /** The last [max] characters of [text] for the one-line overlay, cut at a word start. */
    fun tail(text: String, max: Int = 40): String {
        val t = text.trim()
        if (t.length <= max) return t
        val cut = t.substring(t.length - max)
        val space = cut.indexOf(' ')
        return "…" + if (space in 0 until cut.length - 1) cut.substring(space + 1) else cut
    }

    /** RMS of a little-endian PCM16 chunk ([length] bytes of [bytes]). */
    fun rms(bytes: ByteArray, length: Int): Double {
        val n = length / 2
        if (n == 0) return 0.0
        var sum = 0.0
        val buf = ByteBuffer.wrap(bytes, 0, n * 2).order(ByteOrder.LITTLE_ENDIAN)
        repeat(n) {
            val s = buf.short.toDouble()
            sum += s * s
        }
        return Math.sqrt(sum / n)
    }

    /** The loudest sample of a little-endian PCM16 chunk, 0 to 32767. */
    fun peak(bytes: ByteArray, length: Int): Int {
        val buf = ByteBuffer.wrap(bytes, 0, length / 2 * 2).order(ByteOrder.LITTLE_ENDIAN)
        var top = 0
        repeat(length / 2) { top = maxOf(top, Math.abs(buf.short.toInt())) }
        return top.coerceAtMost(32767)
    }

    /** A 44-byte WAV header for [dataBytes] of mono PCM16 at [rate], so the recorded audio can
     *  go to Whisper when the live engine fails. */
    fun wavHeader(dataBytes: Int, rate: Int = SAMPLE_RATE): ByteArray {
        val b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray(Charsets.US_ASCII)); b.putInt(36 + dataBytes)
        b.put("WAVE".toByteArray(Charsets.US_ASCII))
        b.put("fmt ".toByteArray(Charsets.US_ASCII)); b.putInt(16)
        b.putShort(1) // PCM
        b.putShort(1) // mono
        b.putInt(rate); b.putInt(rate * 2) // byte rate
        b.putShort(2) // block align
        b.putShort(16) // bits per sample
        b.put("data".toByteArray(Charsets.US_ASCII)); b.putInt(dataBytes)
        return b.array()
    }
}
