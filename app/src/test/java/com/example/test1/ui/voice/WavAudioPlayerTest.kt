package com.example.test1.ui.voice

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WAV parsing and the mouth envelope for [WavAudioPlayer]: the reader
 * must pull the sample rate from the `fmt ` chunk (tag +12) and never
 * the byte-rate field that follows it — reading byte-rate built the
 * AudioTrack at 2x the real rate, playing every narration clip fast and
 * an octave up. The envelope rides the clip so the Sutradhar's face can
 * lip-sync to the real audio.
 */
class WavAudioPlayerTest {

    private val player = WavAudioPlayer()

    /** Minimal RIFF/WAVE: 16-byte PCM fmt chunk + the given payload. */
    private fun wav(sampleRate: Int, byteRate: Int, pcm: ByteArray): ByteArray {
        val buf = ByteBuffer
            .allocate(12 + 8 + 16 + 8 + pcm.size)
            .order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray())
        buf.putInt(0) // RIFF size — unused by the reader
        buf.put("WAVE".toByteArray())
        buf.put("fmt ".toByteArray())
        buf.putInt(16) // fmt chunk size
        buf.putShort(1) // format tag: PCM
        buf.putShort(1) // channels: mono
        buf.putInt(sampleRate)
        buf.putInt(byteRate)
        buf.putShort(2) // block align
        buf.putShort(16) // bits per sample
        buf.put("data".toByteArray())
        buf.putInt(pcm.size)
        buf.put(pcm)
        return buf.array()
    }

    @Test
    fun `sample rate comes from fmt chunk not the byte-rate field`() {
        // byteRate is deliberately 2x sampleRate (the 16-bit mono relation):
        // the old off-by-4 read would surface byteRate here and fail.
        val pcm = player.parsePcm(wav(sampleRate = 22_050, byteRate = 44_100, pcm = byteArrayOf(1, 2, 3, 4)))
        assertNotNull(pcm)
        assertEquals(22_050, pcm!!.sampleRate)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), pcm.data)
    }

    @Test
    fun `rejects non-WAV payload`() {
        assertNull(player.parsePcm("this is definitely not a wav file".toByteArray()))
    }

    @Test
    fun `rejects truncated payload`() {
        assertNull(player.parsePcm(ByteArray(10)))
    }

    // ------------------------------------------------- mouth envelope

    /** 16-bit little-endian PCM bytes for the given signed samples. */
    private fun pcm16(vararg samples: Int): ByteArray {
        val buf = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { buf.putShort(it.toShort()) }
        return buf.array()
    }

    @Test
    fun `silence yields a zero envelope`() {
        val data = pcm16(*IntArray(200) { 0 })
        val envelope = player.buildMouthEnvelope(data, sampleRate = 1000)
        assertEquals((200 - 50) / 10 + 1, envelope.size)
        envelope.forEach { assertEquals(0f, it, 1e-6f) }
    }

    @Test
    fun `full-scale constant saturates the envelope`() {
        val data = pcm16(*IntArray(2000) { -32768 })
        val envelope = player.buildMouthEnvelope(data, sampleRate = 1000)
        envelope.forEach { assertEquals(1f, it, 1e-4f) }
    }

    @Test
    fun `half-scale constant reads half`() {
        val data = pcm16(*IntArray(200) { 16384 })
        val envelope = player.buildMouthEnvelope(data, sampleRate = 1000)
        envelope.forEach { assertEquals(0.5f, it, 1e-4f) }
    }

    @Test
    fun `slot count follows window and stride`() {
        // 100 samples at 1 kHz: 50-sample window, 10-sample stride -> 6 slots.
        val envelope = player.buildMouthEnvelope(pcm16(*IntArray(100) { 0 }), sampleRate = 1000)
        assertEquals(6, envelope.size)
    }

    @Test
    fun `payload shorter than the window yields one slot`() {
        val envelope = player.buildMouthEnvelope(pcm16(1, 2, 3), sampleRate = 1000)
        assertEquals(1, envelope.size)
    }

    @Test
    fun `empty payload or zero rate yields no envelope`() {
        assertEquals(0, player.buildMouthEnvelope(ByteArray(0), 1000).size)
        assertEquals(0, player.buildMouthEnvelope(pcm16(1, 2), 0).size)
    }

    @Test
    fun `envelope rises as speech enters the window`() {
        // 60 silent samples then 40 full-scale ones.
        val samples = IntArray(100) { if (it < 60) 0 else -32768 }
        val envelope = player.buildMouthEnvelope(pcm16(*samples), sampleRate = 1000)
        assertEquals(0f, envelope[0], 1e-6f)
        assertEquals(0f, envelope[1], 1e-6f)
        // Slots 2..5 catch 10, 20, 30, 40 of the 50 loud samples:
        // RMS = sqrt(k/50) — strictly rising, topping out at sqrt(0.8).
        assertTrue(envelope[2] < envelope[3])
        assertTrue(envelope[3] < envelope[4])
        assertTrue(envelope[4] < envelope[5])
        assertEquals(sqrt(0.8).toFloat(), envelope[5], 1e-3f)
    }

    @Test
    fun `mouthAt returns the slot value and zero out of range`() {
        val samples = IntArray(100) { if (it < 60) 0 else -32768 }
        val envelope = player.buildMouthEnvelope(pcm16(*samples), sampleRate = 1000)
        val clip = WavAudioPlayer.NarrationClip(clipId = 1, totalMs = 100, mouthEnvelope = envelope)
        assertEquals(envelope[2], clip.mouthAt(25), 1e-6f) // 25ms -> slot 2
        assertEquals(envelope[5], clip.mouthAt(55), 1e-6f) // 55ms -> slot 5
        assertEquals(0f, clip.mouthAt(60), 1e-6f)          // past the last slot
        val silent = WavAudioPlayer.NarrationClip(clipId = 2, totalMs = 0)
        assertEquals(0f, silent.mouthAt(0), 1e-6f)
    }
}
