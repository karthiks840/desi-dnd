package com.example.test1.ui.voice

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Plays the WAV bytes that `SarvamApiClient.synthesize` (bulbul:v4-flash)
 * returns after a committed turn. One shot at a time: starting a new clip
 * stops the previous one so rapid turns never overlap.
 *
 * Every clip carries a caller-assigned [clipId], and the player publishes
 * its progress through [clip] so the UI can highlight the narration
 * word-by-word while it is spoken. Bulbul returns no word timestamps, so
 * the UI derives per-word timing from the total duration (see
 * NarrationTimeline); the player only reports the real playhead position.
 */
class WavAudioPlayer(
    /**
     * Optional audio-focus manager. Null in unit tests (focus calls are
     * skipped); the app passes the application [AudioManager] so narration
     * ducks any background audio while it speaks instead of mixing with it.
     */
    private val audioManager: AudioManager? = null,
) {

    /** One playing clip: which one it is, how long it runs, how far along. */
    data class NarrationClip(
        val clipId: Long,
        val totalMs: Int,
        val positionMs: Int = 0,
    )

    private val _clip = MutableStateFlow<NarrationClip?>(null)

    /** Null when nothing is playing; the live clip (with position) otherwise. */
    val clip: StateFlow<NarrationClip?> = _clip.asStateFlow()

    @Volatile
    private var track: AudioTrack? = null

    /** Bumped on every start/stop so a superseded playback thread exits quietly. */
    @Volatile
    private var generation = 0

    /** The focus request currently held, released in [stop] or on clip end. */
    private var focusRequest: AudioFocusRequest? = null

    fun play(clipId: Long, wavBytes: ByteArray) {
        if (wavBytes.isEmpty()) return
        stop()
        val pcm = parsePcm(wavBytes) ?: run {
            Log.w(TAG, "Unparseable WAV payload; skipping playback")
            return
        }
        requestAudioFocus()
        // 16-bit mono PCM: one frame is two bytes.
        val totalMs = (pcm.data.size.toLong() * 1000L / (pcm.sampleRate * 2L))
            .toInt()
            .coerceAtLeast(1)
        val mine = ++generation
        _clip.value = NarrationClip(clipId, totalMs)
        thread(name = "tts-play", isDaemon = true) {
            val audioTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(pcm.sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build(),
                )
                .setBufferSizeInBytes(pcm.data.size)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track = audioTrack
            try {
                audioTrack.play()
                audioTrack.write(pcm.data, 0, pcm.data.size)
                // Poll the real playhead while the audio drains; the UI
                // turns positionMs into the highlighted word.
                while (mine == generation &&
                    audioTrack.playState == AudioTrack.PLAYSTATE_PLAYING
                ) {
                    val playedMs = (audioTrack.playbackHeadPosition.toLong() * 1000L /
                        pcm.sampleRate).toInt()
                    _clip.value = NarrationClip(
                        clipId = clipId,
                        totalMs = totalMs,
                        positionMs = playedMs.coerceIn(0, totalMs),
                    )
                    Thread.sleep(PROGRESS_POLL_MS)
                }
                if (mine == generation) audioTrack.stop()
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "AudioTrack rejected TTS PCM", e)
            } catch (e: IllegalStateException) {
                // A newer clip already superseded this track — quiet by design.
                Log.w(TAG, "TTS playback superseded mid-clip", e)
            } finally {
                runCatching { audioTrack.release() }
                if (mine == generation) {
                    track = null
                    _clip.value = null
                    abandonAudioFocus()
                }
            }
        }
    }

    fun stop() {
        generation += 1
        runCatching {
            track?.let {
                it.stop()
                it.release()
            }
        }
        track = null
        _clip.value = null
        abandonAudioFocus()
    }

    /** Duck (not steal) focus while narration plays; never throws. */
    private fun requestAudioFocus() {
        val manager = audioManager ?: return
        runCatching {
            val request = AudioFocusRequest.Builder(
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
            )
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setOnAudioFocusChangeListener { }
                .build()
            focusRequest = request
            manager.requestAudioFocus(request)
        }.onFailure { Log.w(TAG, "Audio focus request failed", it) }
    }

    /** Release the focus request if we hold one; null-safe for tests. */
    private fun abandonAudioFocus() {
        val manager = audioManager ?: return
        val request = focusRequest ?: return
        focusRequest = null
        runCatching { manager.abandonAudioFocusRequest(request) }
            .onFailure { Log.w(TAG, "Audio focus abandon failed", it) }
    }

    internal data class Pcm(val data: ByteArray, val sampleRate: Int)

    /**
     * Minimal RIFF/WAVE reader: locate the `fmt ` chunk (sample rate) and the
     * `data` chunk (PCM body). Returns null when the payload is not a WAV —
     * bulbul normally returns plain WAV, but we never let a parse failure
     * break the turn (the narration text is already on screen).
     */
    internal fun parsePcm(wav: ByteArray): Pcm? {
        if (wav.size < 44) return null
        val buffer = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        fun tag(offset: Int): String = String(wav, offset, 4, Charsets.US_ASCII)
        if (tag(0) != "RIFF" || tag(8) != "WAVE") return null

        var sampleRate = 0
        var offset = 12
        var dataStart = -1
        var dataLength = 0
        while (offset + 8 <= wav.size) {
            val chunkTag = tag(offset)
            val chunkSize = buffer.getInt(offset + 4)
            when (chunkTag) {
                // fmt chunk, relative to its tag: +8 format tag, +10 channels,
                // +12 sample rate (4 bytes), +16 byte rate. Read the rate, not
                // the rate-in-bytes — off by 4 here played clips 2x fast.
                "fmt " -> sampleRate = buffer.getInt(offset + 12)
                "data" -> {
                    dataStart = offset + 8
                    dataLength = chunkSize
                }
            }
            if (dataStart in 1 until wav.size) break
            offset += 8 + chunkSize + (chunkSize and 1) // chunks are word-aligned
        }
        if (dataStart < 0 || dataLength <= 0 || sampleRate <= 0) return null
        val end = minOf(dataStart + dataLength, wav.size)
        return Pcm(wav.copyOfRange(dataStart, end), sampleRate)
    }

    private companion object {
        const val TAG = "WavAudioPlayer"

        /** How often the playhead position is republished while a clip plays. */
        const val PROGRESS_POLL_MS = 40L
    }
}