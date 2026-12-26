package com.example.test1.ui.voice

import android.content.Context
import com.example.test1.data.remote.SarvamConfig
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Disk cache for narration WAV bytes, keyed by a hash of the narrator
 * speaker + delivery tuning + narration text.
 *
 * The speaker is part of the key: swapping the narrator persona must never
 * replay a clip voiced by the previous one. The delivery dials (pace,
 * temperature) are part of the key too: re-tuning how the narration sounds
 * must never replay a clip synthesized under the old tuning.
 *
 * Audio is regenerable (the turn row keeps the text), so it lives in the app
 * cacheDir — never in Room, never persisted across cache clears. Replaying a
 * past narration line ("echoes of the road") then costs zero API calls.
 */
class NarrationAudioCache(context: Context) {

    private val dir = File(context.applicationContext.cacheDir, "narration").apply { mkdirs() }

    /**
     * Stable cache key for [text] voiced by [speaker] at the narrator's
     * current delivery tuning; trimming keeps " Hi " and "Hi" on one clip.
     * The NUL separators keep speaker, dials and text from ever colliding
     * across keys.
     */
    fun key(speaker: String, text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(
            ("$speaker\u0000${SarvamConfig.NARRATION_PACE}\u0000" +
                "${SarvamConfig.NARRATION_TTS_TEMPERATURE}\u0000${text.trim()}")
                .toByteArray(Charsets.UTF_8),
        )
        .joinToString(separator = "") { "%02x".format(it) }

    /** Saves [wav] for [text] voiced by [speaker]; silently skips empty payloads. */
    suspend fun store(speaker: String, text: String, wav: ByteArray) = withContext(Dispatchers.IO) {
        if (wav.isEmpty()) return@withContext
        runCatching {
            file(speaker, text).writeBytes(wav)
            evict()
        }
    }

    /** Returns the cached WAV for [text] voiced by [speaker], or null when absent/unreadable. */
    suspend fun load(speaker: String, text: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            file(speaker, text).takeIf { it.exists() }?.readBytes()
        }.getOrNull()
    }

    private fun file(speaker: String, text: String) = File(dir, "${key(speaker, text)}.wav")

    /** Keeps the newest [MAX_CACHED_CLIPS] clips; older echoes are expendable. */
    private fun evict() {
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        files.drop(MAX_CACHED_CLIPS).forEach { it.delete() }
    }

    private companion object {
        const val MAX_CACHED_CLIPS = 40
    }
}