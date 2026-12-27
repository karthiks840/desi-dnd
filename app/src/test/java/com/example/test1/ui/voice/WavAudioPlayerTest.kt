package com.example.test1.ui.voice

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * WAV parsing for [WavAudioPlayer]: the reader must pull the sample rate
 * from the `fmt ` chunk (tag +12) and never the byte-rate field that
 * follows it — reading byte-rate built the AudioTrack at 2x the real
 * rate, playing every narration clip fast and an octave up.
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
}
