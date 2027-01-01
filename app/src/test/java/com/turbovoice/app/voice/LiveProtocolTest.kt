package com.turbovoice.app.voice

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class LiveProtocolTest {
    @Test fun eventKinds() {
        assertEquals(LiveProtocol.Kind.PARTIAL, LiveProtocol.kind("conversation.item.input_audio_transcription.delta"))
        assertEquals(LiveProtocol.Kind.FINAL, LiveProtocol.kind("conversation.item.input_audio_transcription.completed"))
        assertEquals(LiveProtocol.Kind.FINAL, LiveProtocol.kind("transcript.done"))
        assertEquals(LiveProtocol.Kind.ERROR, LiveProtocol.kind("error"))
        assertEquals(LiveProtocol.Kind.ERROR, LiveProtocol.kind("conversation.item.input_audio_transcription.failed"))
        assertEquals(LiveProtocol.Kind.OTHER, LiveProtocol.kind("session.created"))
        assertEquals(LiveProtocol.Kind.OTHER, LiveProtocol.kind("input_audio_buffer.committed"))
    }

    @Test fun joinsFinals() {
        assertEquals("hello there how are you", LiveProtocol.join(listOf(" hello there ", "", "how are you")))
    }

    @Test fun tailCutsAtAWord() {
        assertEquals("short", LiveProtocol.tail("short"))
        val t = LiveProtocol.tail("one two three four five six seven eight nine ten eleven", 20)
        assertTrue(t, t.startsWith("…") && t.endsWith("eleven") && t.length <= 21)
    }

    @Test fun rmsOfPcm() {
        val b = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        repeat(4) { b.putShort(1000) }
        assertEquals(1000.0, LiveProtocol.rms(b.array(), 8), 0.001)
        assertEquals(0.0, LiveProtocol.rms(ByteArray(0), 0), 0.0)
    }

    @Test fun wavHeader() {
        val h = LiveProtocol.wavHeader(32000)
        assertEquals(44, h.size)
        assertArrayEquals("RIFF".toByteArray(), h.copyOfRange(0, 4))
        val b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(36 + 32000, b.getInt(4))
        assertEquals(16000, b.getInt(24))
        assertEquals(32000, b.getInt(28))
        assertEquals(32000, b.getInt(40))
    }
}
