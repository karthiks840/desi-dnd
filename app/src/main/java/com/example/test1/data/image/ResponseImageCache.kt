package com.example.test1.data.image

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Process-wide registry of DM-response art keys (`"<sessionId>-<turnNumber>"`)
 * that already have a generated painting on disk. The Play Table publishes a
 * key after writing its file; the Scene Banner combines this [StateFlow] into
 * its UI state so the fresh response art fades in the moment it lands —
 * no polling, no manual refresh.
 */
object ReadyResponseArt {

    private val _readyKeys = MutableStateFlow<Set<String>>(emptySet())

    /** Response-art keys whose file exists right now. */
    val readyKeys: StateFlow<Set<String>> = _readyKeys.asStateFlow()

    fun markReady(key: String) {
        _readyKeys.update { it + key }
    }

    /** Unpublish a key — called when the size cap evicts its file. */
    fun markGone(key: String) {
        _readyKeys.update { it - key }
    }

    /** Replace the whole set — used by the startup disk refresh. */
    fun replaceAll(keys: Set<String>) {
        _readyKeys.value = keys
    }
}

/**
 * On-disk cache for the Gemini art generated per DM response:
 * `filesDir/response_images/<sessionId>-<turnNumber>.png`.
 *
 * Rules baked in here (mirroring [StoryImageCache]):
 * - The cache is the single source of truth for "does this response have
 *   art": the Play Table checks [hasCached] BEFORE any network call, so a
 *   re-spoken turn never re-spends quota.
 * - Writes go through a `.tmp` sibling + rename so a crash mid-write can
 *   never leave a half file that later decodes as corrupt art.
 * - [refreshReadyKeys] re-publishes everything already on disk at startup,
 *   so a process restart re-lights the banner without re-checking the API.
 */
class ResponseImageCache private constructor(private val root: File) {

    companion object {
        private const val ROOT_DIR_NAME = "response_images"
        private const val TMP_SUFFIX = ".tmp"

        /** Size cap: oldest paintings beyond this count are evicted on write. */
        private const val MAX_CACHED_FILES = 32

        fun forContext(context: Context): ResponseImageCache =
            ResponseImageCache(File(context.filesDir, ROOT_DIR_NAME))

        /** Canonical cache key for one DM response's art. */
        fun key(sessionId: Long, turnNumber: Int): String = "$sessionId-$turnNumber"
    }

    /** Canonical art file for a response key (may not exist yet). */
    fun fileFor(key: String): File = File(root, "$key.png")

    /** Cheap existence check — the "already generated?" gate. */
    suspend fun hasCached(key: String): Boolean =
        withContext(Dispatchers.IO) { fileFor(key).isFile }

    /** Raw art bytes, or null when the key has no cached art. */
    suspend fun read(key: String): ByteArray? =
        withContext(Dispatchers.IO) {
            val file = fileFor(key)
            if (file.isFile) runCatching { file.readBytes() }.getOrNull() else null
        }

    /**
     * Persist one generated image and publish the key as ready. Atomic
     * enough for garnish: tmp-write then rename; on rename failure fall
     * back to a direct write.
     */
    suspend fun write(key: String, bytes: ByteArray): Unit =
        withContext(Dispatchers.IO) {
            if (!root.isDirectory) root.mkdirs()
            val target = fileFor(key)
            val tmp = File(root, "$key.png$TMP_SUFFIX")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) {
                target.writeBytes(bytes)
                tmp.delete()
            }
            ReadyResponseArt.markReady(key)
            evictOverCap()
        }

    /**
     * Size cap guard: keep at most [MAX_CACHED_FILES] paintings on disk so
     * a long campaign can't grow `filesDir` without bound. Oldest files
     * (by last-modified) go first and are unpublished from [ReadyResponseArt]
     * so the UI forgets art that no longer exists on disk.
     */
    private fun evictOverCap() {
        val files = root.listFiles { file -> file.name.endsWith(".png") }
            .orEmpty()
            .sortedBy { it.lastModified() }
        val excess = files.size - MAX_CACHED_FILES
        if (excess <= 0) return
        files.take(excess).forEach { file ->
            runCatching { file.delete() }
            ReadyResponseArt.markGone(file.name.removeSuffix(".png"))
        }
    }

    /**
     * Startup refresh: scan the cache directory and publish every key that
     * already has a final `.png` on disk into [ReadyResponseArt].
     */
    suspend fun refreshReadyKeys(): Set<String> =
        withContext(Dispatchers.IO) {
            val keys = root.listFiles().orEmpty()
                .filter { file -> file.name.endsWith(".png") }
                .map { file -> file.name.removeSuffix(".png") }
                .toSet()
            ReadyResponseArt.replaceAll(keys)
            keys
        }

    /** File count + total bytes on disk — the diagnostics drawer's readout. */
    suspend fun diskStats(): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val files = root.listFiles { file -> file.name.endsWith(".png") }.orEmpty()
        files.size to files.sumOf { it.length() }
    }
}
