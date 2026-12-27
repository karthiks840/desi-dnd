package com.example.test1

import android.app.Application
import android.util.Log
import com.example.test1.data.image.ResponseImageCache
import com.example.test1.data.image.StoryImageCache
import com.example.test1.data.local.AppDatabase
import com.example.test1.data.local.seed.DemoContentSeeder
import com.example.test1.data.remote.GeminiImageClient
import com.example.test1.data.remote.SarvamApiClient
import com.example.test1.data.repository.RoomGenerationStore
import com.example.test1.game.generation.GenerationPrompts
import com.example.test1.game.generation.StoryGeneratorWorker
import com.example.test1.game.prompts.AssetPromptSource
import com.example.test1.game.prompts.PromptSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext

/**
 * Application entry point. Owns the [AppDatabase] singleton, seeds
 * blueprint content (character classes + fallback demo story) on first run
 * and drives the background world-generation queue: a poll loop that hands
 * PENDING [com.example.test1.model.JobType] jobs to [StoryGeneratorWorker]
 * until the process dies. Harmless while the queue is empty (demo story is
 * fully seeded); the loop only wakes up when the UI creates a story or a
 * remix.
 */
class DharmaDiceApp : Application() {

    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }

    /** Tunable LLM prompt templates bundled under `assets/prompts/`. */
    val promptSource: PromptSource by lazy { AssetPromptSource(assets) }

    /** On-disk cache for Gemini-generated scene art (see [StoryImageCache]). */
    val imageCache: StoryImageCache by lazy { StoryImageCache.forContext(this) }

    /** On-disk cache for per-response banner art (see [ResponseImageCache]). */
    val responseImageCache: ResponseImageCache by lazy { ResponseImageCache.forContext(this) }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        appScope.launch { DemoContentSeeder.seedIfEmpty(database) }
        // Re-publish every art file already on disk so a cold start re-lights
        // the table immediately, without re-checking the API.
        appScope.launch { imageCache.refreshReadyNodeIds() }
        appScope.launch { responseImageCache.refreshReadyKeys() }
        appScope.launch { generationWorkerLoop() }
    }

    /**
     * Polls the generation queue. When a job was processed we immediately
     * look for the next one (fills enqueued by a kickoff should not wait for
     * the next idle tick); when idle we back off to [WORKER_IDLE_POLL_MS].
     *
     * [StoryGeneratorWorker.runPendingJob] already contains per-job failure
     * handling (retry budget, FAILED marking), so the outer catch only
     * guards against truly unexpected errors — it logs and backs off.
     */
    private suspend fun generationWorkerLoop() {
        val worker = StoryGeneratorWorker(
            store = RoomGenerationStore(database),
            api = SarvamApiClient.create(),
            prompts = GenerationPrompts(promptSource),
            imageClient = GeminiImageClient.create(),
            imageCache = imageCache,
        )
        while (coroutineContext.isActive) {
            val processed = try {
                worker.runPendingJob()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "Generation worker tick failed", e)
                false
            }
            delay(if (processed) WORKER_BUSY_POLL_MS else WORKER_IDLE_POLL_MS)
        }
    }

    private companion object {
        const val TAG = "DharmaDiceApp"

        /** Short gap between jobs back-to-back (kickoff → fills). */
        const val WORKER_BUSY_POLL_MS = 250L

        /** Idle poll interval when the queue is empty. */
        const val WORKER_IDLE_POLL_MS = 3_000L
    }
}