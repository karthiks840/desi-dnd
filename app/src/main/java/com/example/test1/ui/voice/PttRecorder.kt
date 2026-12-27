package com.example.test1.ui.voice

import android.content.Context
import android.media.MediaRecorder
import android.util.Log
import java.io.File

/**
 * Push-to-talk capture contract used by the Play Table player cards.
 *
 * The screen owns the lifecycle (permission check, press/release gestures);
 * the ViewModel only ever sees the finished [ByteArray] handed to
 * `TurnInput.audioBytes`. Keeping this an interface keeps the ViewModel
 * unit-testable without a device.
 */
interface VoiceRecorder {

    /** Begin capturing. Returns false when the recorder could not start. */
    suspend fun start(): Boolean

    /** Stop capturing and return the recorded bytes (empty when nothing valid). */
    suspend fun stopAndReturnAudio(): ByteArray

    /** Abort the current capture, discarding any audio. */
    fun cancel()
}

/**
 * Production recorder: MediaRecorder into a WebM/Opus file — exactly the
 * container `SarvamApiClient.transcribe` sends as `audio.webm` to saaras:v4
 * (WebM output requires API 31+; the app's minSdk is 34). Falls back to
 * MP4/AAC on the rare device that rejects the Opus/WebM combination; the
 * multipart upload still carries whatever the encoder produced.
 *
 * Audio is written to a cache file and read back on release so the recording
 * hop never blocks the UI thread with in-memory buffering.
 *
 * Lifecycle is configure → [MediaRecorder.prepare] → start → stop →
 * release (release is mandatory after stop/cancel, or the native recorder
 * and its mic session linger until the GC finalizer runs). The
 * prepare() hop is mandatory: the native state machine parks the recorder in
 * DATASOURCE_CONFIGURED (state 4) after configuration and start() demands
 * PREPARED (state 8) — skipping it throws
 * "start called in an invalid state: 4" on every device.
 */
class MediaRecorderPttRecorder(context: Context) : VoiceRecorder {

    private val appContext = context.applicationContext

    /** Guards [recorder]/[outFile] adoption and [canceledWhileStarting]. */
    private val lock = Any()
    private var recorder: MediaRecorder? = null
    private var outFile: File? = null

    /**
     * Set by [cancel] when it lands while [start] is still running on the IO
     * dispatcher (e.g. a drag-away during prepare()/start()). Without it the
     * late start() would adopt an orphan recorder: mic hot, file growing,
     * nothing left to stop it.
     */
    private var canceledWhileStarting = false

    override suspend fun start(): Boolean = kotlinx.coroutines.withContext(
        kotlinx.coroutines.Dispatchers.IO,
    ) {
        var file: File? = null
        var mediaRecorder: MediaRecorder? = null
        try {
            synchronized(lock) { canceledWhileStarting = false }
            file = File.createTempFile("ptt_", ".webm", appContext.cacheDir)
            mediaRecorder = buildRecorder(file)
            // Mandatory: without prepare() the recorder is still in state 4
            // (DATASOURCE_CONFIGURED) and start() throws IllegalStateException.
            mediaRecorder.prepare()
            mediaRecorder.start()
            synchronized(lock) {
                if (canceledWhileStarting) {
                    // cancel() won the race — drop the recorder on the floor.
                    Log.d(TAG, "PTT start canceled mid-flight; dropping recorder")
                    runCatching { mediaRecorder.release() }
                    file.delete()
                    return@withContext false
                }
                recorder = mediaRecorder
                outFile = file
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "PTT start failed", e)
            // Never leak the native recorder or the temp file on failure.
            runCatching { mediaRecorder?.release() }
            file?.delete()
            false
        }
    }

    override suspend fun stopAndReturnAudio(): ByteArray = kotlinx.coroutines.withContext(
        kotlinx.coroutines.Dispatchers.IO,
    ) {
        val current: MediaRecorder?
        val file: File?
        synchronized(lock) {
            current = recorder
            file = outFile
            recorder = null
            outFile = null
        }
        if (current == null || file == null) return@withContext ByteArray(0)
        val audio = runCatching {
            runCatching { current.stop() }
            file.readBytes()
        }.getOrElse {
            Log.e(TAG, "PTT stop/read failed", it)
            ByteArray(0)
        }
        // Release the native recorder unconditionally: without this the mic
        // session stays parked until the GC finalizer runs (dozens of
        // presses later on busy tables), holding the recorder + mic.
        runCatching { current.release() }
        file.delete()
        audio
    }

    override fun cancel() {
        val current: MediaRecorder?
        val file: File?
        synchronized(lock) {
            canceledWhileStarting = true
            current = recorder
            file = outFile
            recorder = null
            outFile = null
        }
        runCatching { current?.stop() }
        runCatching { current?.release() }
        runCatching { file?.delete() }
    }

    private fun buildRecorder(file: File): MediaRecorder {
        val recorder = @Suppress("DEPRECATION") MediaRecorder(appContext)
        recorder.setAudioSource(android.media.MediaRecorder.AudioSource.MIC)
        return try {
            recorder.setOutputFormat(android.media.MediaRecorder.OutputFormat.WEBM)
            recorder.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.OPUS)
            recorder
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "WebM/Opus unavailable, falling back to MP4/AAC", e)
            recorder.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC)
            recorder
        }.also {
            it.setAudioEncodingBitRate(BIT_RATE)
            it.setAudioSamplingRate(SAMPLE_RATE)
            it.setOutputFile(file.absolutePath)
            // Hard safety net: MediaRecorder auto-stops at 45 s. The ViewModel
            // runs its own 45 s timer that commits the take, so the UI never
            // hangs in Listening if a player holds the button too long.
            it.setMaxDuration(MAX_DURATION_MS)
        }
    }

    private companion object {
        const val TAG = "PttRecorder"
        const val SAMPLE_RATE = 16_000
        const val BIT_RATE = 32_000

        /** Hard recording ceiling — one spoken turn should never exceed this. */
        const val MAX_DURATION_MS = 45_000
    }
}