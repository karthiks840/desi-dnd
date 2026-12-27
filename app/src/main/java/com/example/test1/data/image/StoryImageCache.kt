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
 * Process-wide registry of story-node ids that already have generated scene
 * art on disk. The FILL_NODE_IMAGE worker marks a node ready after writing
 * its file; the Play Table combines this [StateFlow] into its UI state so a
 * fresh painting fades into the Scene Banner and Map the moment it lands —
 * no polling, no manual refresh.
 */
object ReadyImages {

    private val _readyNodeIds = MutableStateFlow<Set<Long>>(emptySet())

    /** Node ids (Room-global, unique) whose art file exists right now. */
    val readyNodeIds: StateFlow<Set<Long>> = _readyNodeIds.asStateFlow()

    fun markReady(nodeId: Long) {
        _readyNodeIds.update { it + nodeId }
    }

    /** Unpublish a node id — called when the size cap evicts its file. */
    fun markGone(nodeId: Long) {
        _readyNodeIds.update { it - nodeId }
    }

    /** Replace the whole set — used by the startup disk refresh. */
    fun replaceAll(nodeIds: Set<Long>) {
        _readyNodeIds.value = nodeIds
    }
}

/**
 * On-disk cache for Gemini-generated scene art:
 * `filesDir/story_images/<storyId>/<nodeId>.png`.
 *
 * Rules baked in here:
 * - The cache is the single source of truth for "does this node have art":
 *   the worker handler checks [hasCached] BEFORE any network call, so
 *   duplicate jobs self-heal into READY and a re-visit never re-spends quota.
 * - Writes go through a `.tmp` sibling + rename so a crash mid-write can
 *   never leave a half file that later decodes as corrupt art.
 * - [refreshReadyNodeIds] re-publishes everything already on disk at startup,
 *   so a process restart re-lights the table without re-checking the API.
 */
class StoryImageCache private constructor(private val root: File) {

    companion object {
        private const val ROOT_DIR_NAME = "story_images"
        private const val TMP_SUFFIX = ".tmp"

        /** Size cap: oldest scene paintings beyond this count are evicted. */
        private const val MAX_CACHED_FILES = 32

        fun forContext(context: Context): StoryImageCache =
            StoryImageCache(File(context.filesDir, ROOT_DIR_NAME))
    }

    private fun storyDir(storyId: Long): File = File(root, storyId.toString())

    /** Canonical art file for a node (may not exist yet). */
    fun fileFor(storyId: Long, nodeId: Long): File =
        File(storyDir(storyId), "$nodeId.png")

    /** Cheap existence check — the worker's "already generated?" gate. */
    suspend fun hasCached(storyId: Long, nodeId: Long): Boolean =
        withContext(Dispatchers.IO) { fileFor(storyId, nodeId).isFile }

    /** Raw art bytes, or null when the node has no cached art. */
    suspend fun read(storyId: Long, nodeId: Long): ByteArray? =
        withContext(Dispatchers.IO) {
            val file = fileFor(storyId, nodeId)
            if (file.isFile) runCatching { file.readBytes() }.getOrNull() else null
        }

    /**
     * Persist one generated image and publish the node as ready. Atomic
     * enough for garnish: tmp-write then rename; on rename failure (same-FS
     * should not happen) fall back to a direct write.
     */
    suspend fun write(storyId: Long, nodeId: Long, bytes: ByteArray): Unit =
        withContext(Dispatchers.IO) {
            val dir = storyDir(storyId)
            if (!dir.isDirectory) dir.mkdirs()
            val target = fileFor(storyId, nodeId)
            val tmp = File(dir, "$nodeId.png$TMP_SUFFIX")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) {
                target.writeBytes(bytes)
                tmp.delete()
            }
            ReadyImages.markReady(nodeId)
            evictOverCap()
        }

    /**
     * Size cap guard across all story folders: keep at most
     * [MAX_CACHED_FILES] scene paintings on disk. Oldest files
     * (by last-modified) go first and are unpublished from [ReadyImages].
     */
    private fun evictOverCap() {
        val files = root.listFiles { file: File -> file.isDirectory }.orEmpty()
            .flatMap { dir ->
                dir.listFiles { file: File -> file.name.endsWith(".png") }.orEmpty().asList()
            }
            .sortedBy { it.lastModified() }
        val excess = files.size - MAX_CACHED_FILES
        if (excess <= 0) return
        files.take(excess).forEach { file ->
            runCatching { file.delete() }
            file.name.removeSuffix(".png").toLongOrNull()?.let(ReadyImages::markGone)
        }
    }

    /**
     * Startup refresh: scan the cache tree and publish every node id that
     * already has a `.png` on disk into [ReadyImages].
     */
    suspend fun refreshReadyNodeIds(): Set<Long> =
        withContext(Dispatchers.IO) {
            val ids = root.listFiles { file: File -> file.isDirectory }
                .orEmpty()
                .flatMap { dir -> dir.listFiles().orEmpty().asList() }
                .mapNotNull { file ->
                    // Only final `.png` names count; a stray `.tmp` never does.
                    if (file.name.endsWith(".png")) {
                        file.name.removeSuffix(".png").toLongOrNull()
                    } else {
                        null
                    }
                }
                .toSet()
            ReadyImages.replaceAll(ids)
            ids
        }

    /** File count + total bytes across all story folders — diagnostics readout. */
    suspend fun diskStats(): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val files = root.listFiles { file: File -> file.isDirectory }.orEmpty()
            .flatMap { dir -> dir.listFiles { file: File -> file.name.endsWith(".png") }.orEmpty().asList() }
        files.size to files.sumOf { it.length() }
    }
}