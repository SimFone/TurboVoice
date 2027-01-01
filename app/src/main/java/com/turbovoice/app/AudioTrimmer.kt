// Reports a clip with no speech at all as SILENT (2026-12-31), so it isn't sent to Whisper.
// Trims only the silence before speech starts (2026-12-31; it used to trim the end too and lost
// quiet trailing words). Earlier: trimmed only the start and end, with 300 ms padding (as TurboType, 2026-12-28:
// cutting the pauses inside a clip lost words, and the joined pieces made Whisper skip parts).
package com.turbovoice.app

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val TAG = "TurboVoiceAudioTrim"

/**
 * Trims leading/trailing silence from a recorded M4A clip before it goes
 * to the voice service — smaller upload, faster transcription round-trip. This is
 * genuinely new, unverified-on-real-hardware media code (decode-analyze
 * with MediaCodec, then extract/remux the original AAC frames for just
 * the speech range via MediaExtractor+MediaMuxer, so no re-encoding or
 * quality loss). Every step is wrapped so that if anything about this
 * goes wrong, it fails safe: trimSilence() returns false and the caller
 * just uses the original, untrimmed recording — voice-to-text should
 * never break because of this.
 */
object AudioTrimmer {

    /** Attempts to write a silence-trimmed copy of [inputFile] to
     *  [outputFile]. Returns true if it actually did (and [outputFile] is
     *  ready to use), false if trimming wasn't possible/worthwhile for
     *  any reason — [inputFile] should be used as-is in that case. */
    /** TurboVoice: what trimSilence found. SILENT: analysed, and nothing loud enough to be
     *  speech, so the clip isn't sent (owner, 2026-12-31: no made-up phrases). */
    enum class Result { TRIMMED, UNTRIMMED, SILENT }

    fun trimSilence(inputFile: File, outputFile: File): Result {
        return try {
            val energyMarks = analyzeEnergy(inputFile)
            if (energyMarks == null) {
                Log.i(TAG, "skipped: couldn't analyze audio")
                return Result.UNTRIMMED
            }
            if (energyMarks.isEmpty()) {
                Log.i(TAG, "skipped: no audio data found")
                return Result.UNTRIMMED
            }

            val sorted = energyMarks.map { it.second }.sorted()
            val min = sorted.first()
            val max = sorted.last()
            val median = sorted[sorted.size / 2]
            Log.i(TAG, "energy stats: min=$min median=$median max=$max (n=${sorted.size})")
            val threshold = 800.0
            val speechPoints = energyMarks.filter { it.second > threshold }.map { it.first }
            if (speechPoints.isEmpty()) {
                Log.i(TAG, "silent: no speech detected (whole clip below threshold)")
                return Result.SILENT
            }

            // Only the silence before the first speech point goes; everything after it is kept
            // to the very end (2026-12-31: judging the end by loudness cut 2.7-3.5 s of quiet
            // trailing speech off every clip).
            val paddingUs = 300_000L // cushion so a quiet first word isn't clipped
            val duration = energyMarks.last().first
            val start = (speechPoints.first() - paddingUs).coerceAtLeast(0)
            val totalKept = duration - start
            if (totalKept > duration - 500_000L) {
                Log.i(TAG, "skipped: not enough silence before speech to bother (duration=${duration}us, kept=${totalKept}us)")
                return Result.UNTRIMMED
            }

            // The copy runs to the end of the file, whatever the analysis saw as the last sample.
            val segments = listOf(start to Long.MAX_VALUE / 4)
            Log.i(TAG, "trimming: duration=${duration}us, cutting ${start}us of silence before speech, keeping the rest to the end")
            if (extractSegments(inputFile, outputFile, segments)) Result.TRIMMED else Result.UNTRIMMED
        } catch (e: Exception) {
            Log.w(TAG, "trimSilence failed, will use original file instead", e)
            Result.UNTRIMMED
        }
    }

    /** Decodes the audio (for analysis only — nothing here is written
     *  anywhere) and returns a list of (timestampUs, rmsEnergy) samples
     *  roughly every output buffer's worth of audio. */
    private fun analyzeEnergy(file: File): List<Pair<Long, Double>>? {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) return null
            extractor.selectTrack(trackIndex)

            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            val marks = mutableListOf<Pair<Long, Double>>()
            var inputDone = false
            var outputDone = false
            var loops = 0
            val maxLoops = 200_000 // hard safety cap — never loop forever on a malformed file

            while (!outputDone && loops < maxLoops) {
                loops++
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val inBuffer = codec.getInputBuffer(inIndex)
                        val sampleSize = if (inBuffer != null) extractor.readSampleData(inBuffer, 0) else -1
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val pts = extractor.sampleTime
                            codec.queueInputBuffer(inIndex, 0, sampleSize, pts, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                if (outIndex >= 0) {
                    if (bufferInfo.size > 0) {
                        val outBuffer = codec.getOutputBuffer(outIndex)
                        if (outBuffer != null) {
                            marks.add(bufferInfo.presentationTimeUs to rmsOf(outBuffer, bufferInfo))
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        outputDone = true
                    }
                }
            }

            codec.stop()
            codec.release()
            return marks
        } catch (e: Exception) {
            Log.w(TAG, "analyzeEnergy failed", e)
            return null
        } finally {
            extractor.release()
        }
    }

    private fun rmsOf(buffer: ByteBuffer, info: MediaCodec.BufferInfo): Double {
        val dup = buffer.duplicate()
        dup.position(info.offset)
        dup.limit(info.offset + info.size)
        dup.order(ByteOrder.LITTLE_ENDIAN)
        val shorts = dup.asShortBuffer()
        val n = shorts.remaining()
        if (n == 0) return 0.0
        var sumSquares = 0.0
        for (i in 0 until n) {
            val s = shorts.get(i).toDouble()
            sumSquares += s * s
        }
        return Math.sqrt(sumSquares / n)
    }

    /** Copies the original (already-encoded) audio samples for each
     *  (start, end) range in [segments] into one continuous output file —
     *  no decode/re-encode, so no quality loss, and the gaps between
     *  segments are simply not written, splicing the kept parts together
     *  with continuous timestamps. */
    private fun extractSegments(inputFile: File, outputFile: File, segments: List<Pair<Long, Long>>): Boolean {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        return try {
            extractor.setDataSource(inputFile.absolutePath)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) return false
            extractor.selectTrack(trackIndex)

            val newMuxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = newMuxer
            val outTrack = newMuxer.addTrack(format)
            newMuxer.start()

            val buffer = ByteBuffer.allocate(1024 * 1024)
            val info = MediaCodec.BufferInfo()
            var wroteAny = false
            var outputTimeOffset = 0L // keeps output timestamps continuous across segments

            for ((segStart, segEnd) in segments) {
                extractor.seekTo(segStart, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                var segmentBaseInputTime: Long? = null

                while (true) {
                    val sampleTime = extractor.sampleTime
                    if (sampleTime < 0 || sampleTime > segEnd) break

                    val sampleSize = extractor.readSampleData(buffer, 0)
                    if (sampleSize < 0) break

                    if (segmentBaseInputTime == null) segmentBaseInputTime = sampleTime

                    info.offset = 0
                    info.size = sampleSize
                    info.presentationTimeUs = outputTimeOffset + (sampleTime - segmentBaseInputTime)
                    info.flags = extractor.sampleFlags

                    newMuxer.writeSampleData(outTrack, buffer, info)
                    wroteAny = true
                    extractor.advance()
                }

                val base = segmentBaseInputTime
                if (base != null) {
                    outputTimeOffset += (segEnd - base)
                }
            }

            newMuxer.stop()
            wroteAny
        } catch (e: Exception) {
            Log.w(TAG, "extractSegments failed", e)
            false
        } finally {
            try { muxer?.release() } catch (e: Exception) { }
            extractor.release()
        }
    }
}
