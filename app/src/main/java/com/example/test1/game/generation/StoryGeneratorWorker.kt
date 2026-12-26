package com.example.test1.game.generation

import android.util.Log
import com.example.test1.data.image.StoryImageCache
import com.example.test1.data.local.entity.GenerationJob
import com.example.test1.data.local.entity.NodeExit
import com.example.test1.data.local.entity.Obstacle
import com.example.test1.data.local.entity.Pathway
import com.example.test1.data.local.entity.Story
import com.example.test1.data.local.entity.StoryNode
import com.example.test1.data.local.entity.Treasure
import com.example.test1.data.remote.GeminiImageClient
import com.example.test1.data.remote.GeminiImageException
import com.example.test1.data.remote.SarvamApiClient
import com.example.test1.data.remote.SarvamException
import com.example.test1.model.GenStatus
import com.example.test1.model.ItemType
import com.example.test1.model.JobType
import com.example.test1.model.NodeTier
import com.example.test1.model.NodeType
import com.example.test1.model.ObstacleType
import com.example.test1.model.RuleType
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.coroutines.cancellation.CancellationException

/**
 * Background world-generation worker.
 *
 * Polls the `generation_jobs` queue for [GenStatus.PENDING] jobs and executes
 * them one at a time:
 *
 *  - [JobType.SPINE_KICKOFF] — asks sarvam-105b for the MAIN spine, inserts
 *    nodes + exits + linked pathways, flips the story to READY via
 *    `updateSpineReady`, then enqueues one [JobType.NODE_FILL] job per spine
 *    segment so the story is playable immediately while fills stream in.
 *  - [JobType.NODE_FILL] — fleshes out one spine segment: SUB nodes,
 *    treasures, obstacles and exit/pathway edges.
 *  - [JobType.FILL_NODE_IMAGE] — optional garnish: paints one node's scene
 *    illustration with Gemini and caches it on disk. Never blocks or fails a
 *    story: every error marks the job FAILED silently (no retry budget) and
 *    the table keeps its gradient/parchment fallback art.
 *
 * Job lifecycle: PENDING -> IN_PROGRESS -> READY, or FAILED. Every failure
 * goes through [markJobFailure], which increments `retry_count` and re-queues
 * the job as PENDING while attempts remain (max [MAX_ATTEMPTS] total), else
 * marks it FAILED with the error message. Permanent key/quota errors fail
 * immediately without burning retries.
 *
 * All game math (which exits carry hazards, stat/target/damage/behaviour) is
 * chosen here by [HazardPlanner]; the LLM only supplies narrative structure.
 */
class StoryGeneratorWorker(
    private val store: GenerationStore,
    private val api: SarvamApiClient,
    private val prompts: GenerationPrompts,
    private val randomness: Randomness = SystemRandomness,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Scene-art pipeline; when null (e.g. unit tests) image jobs no-op. */
    private val imageClient: GeminiImageClient? = null,
    private val imageCache: StoryImageCache? = null,
) {

    companion object {

        /** Total attempts per job before it is marked FAILED (retries <= 3). */
        const val MAX_ATTEMPTS = 3

        internal const val TAG = "StoryGeneratorWorker"
    }

    /**
     * Process at most one PENDING job. Returns true when a job was executed,
     * false when the queue was empty — the poll loop uses this to decide
     * whether to idle or immediately pick up the next job.
     */
    suspend fun runPendingJob(): Boolean {
        val job = store.getPendingJobs().firstOrNull() ?: return false
        store.updateJobStatus(job.id, GenStatus.IN_PROGRESS, clock())
        try {
            when (job.jobType) {
                JobType.SPINE_KICKOFF -> runSpineKickoff(job)
                JobType.NODE_FILL -> runNodeFill(job)
                JobType.FILL_NODE_IMAGE -> runFillNodeImage(job)
            }
            store.updateJobStatus(job.id, GenStatus.READY, clock())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            markJobFailure(job, e)
        }
        return true
    }

    // -----------------------------------------------------------------------
    // SPINE_KICKOFF
    // -----------------------------------------------------------------------

    private suspend fun runSpineKickoff(job: GenerationJob) {
        val story = requireStory(job)
        val raw = api.generateWorld(
            prompts.spineSystemPrompt(),
            prompts.spineUserPrompt(story.title, story.setting, story.backstory),
        )
        val payload = GenerationParser.parseSpine(raw)

        // Hazard sparsity is planned against story-wide counts BEFORE insert;
        // every rule field is Kotlin-owned (see HazardPlanner).
        val exitCount = payload.nodes.sumOf { it.exits.size }
        val exitPlans = HazardPlanner.planExits(
            batchSize = exitCount,
            existingTotal = store.countExits(story.id),
            existingHazardous = store.countHazardousExits(story.id),
            randomness = randomness,
        )
        val pathwayPlans = HazardPlanner.planPathways(
            batchSize = exitCount,
            existingTotal = store.countPathways(story.id),
            existingHazardous = store.countHazardousPathways(story.id),
            randomness = randomness,
        )

        store.transaction {
            val nodeIds = payload.nodes.mapIndexed { order, spec ->
                store.insertNode(
                    StoryNode(
                        storyId = story.id,
                        nodeTier = NodeTier.MAIN,
                        parentMainNodeId = null,
                        sequenceOrder = order,
                        title = spec.title.trim(),
                        sceneDescription = spec.sceneDescription.trim(),
                        nodeType = parseEnum(NodeType.entries, spec.nodeType, "nodeType"),
                        genStatus = GenStatus.READY,
                    ),
                )
            }

            // Every spine exit gets exactly one linked pathway (demo convention).
            var planIndex = 0
            payload.nodes.forEachIndexed { order, spec ->
                spec.exits.forEach { exitSpec ->
                    val targetId = nodeIds[exitSpec.toNodeIndex]
                    val exit = spineExitEntity(story.id, nodeIds[order], exitSpec)
                        .let { base -> exitPlans.getOrNull(planIndex)?.let { base.withHazard(it) } ?: base }
                    val exitId = store.insertExit(exit)
                    val pathway = pathwayEntity(story.id, nodeIds[order], targetId, exitId)
                        .let { base -> pathwayPlans.getOrNull(planIndex)?.let { base.withHazard(it) } ?: base }
                    store.insertPathway(pathway)
                    planIndex++
                }
            }

            store.updateSpineReady(story.id, nodeIds.first(), GenStatus.READY)
            // One fill job per spine segment, in spine order. Same clock for
            // every job enqueued here so the queue stays deterministic.
            for (i in 1 until nodeIds.size) {
                store.enqueueSegmentJob(story.id, nodeIds[i - 1], nodeIds[i], clock)
            }
            // Scene art for every spine node (queue is processed one at a
            // time; the handler checks the on-disk cache first, so a
            // re-kickoff never re-spends image quota).
            nodeIds.forEach { nodeId ->
                store.enqueueJob(
                    storyId = story.id,
                    jobType = JobType.FILL_NODE_IMAGE,
                    fromMainNodeId = nodeId,
                    clock = clock,
                )
            }
        }
    }

    // -----------------------------------------------------------------------
    // NODE_FILL
    // -----------------------------------------------------------------------

    private suspend fun runNodeFill(job: GenerationJob) {
        val story = requireStory(job)
        val fromNode = job.fromMainNodeId?.let { store.getNode(it) }
            ?: throw IllegalStateException("NODE_FILL ${job.id}: from MAIN node ${job.fromMainNodeId} missing")
        val toNode = job.toMainNodeId?.let { store.getNode(it) }
            ?: throw IllegalStateException("NODE_FILL ${job.id}: to MAIN node ${job.toMainNodeId} missing")

        val raw = api.generateWorld(
            prompts.fillSystemPrompt(),
            prompts.fillUserPrompt(story.title, fromNode.title, toNode.title),
        )
        val payload = GenerationParser.parseFill(raw)

        // Plan hazards story-wide before insert (exits batch == pathways batch:
        // every fill exit gets exactly one linked pathway).
        val exitCount = payload.nodes.sumOf { it.exits.size }
        val exitPlans = HazardPlanner.planExits(
            batchSize = exitCount,
            existingTotal = store.countExits(story.id),
            existingHazardous = store.countHazardousExits(story.id),
            randomness = randomness,
        )
        val pathwayPlans = HazardPlanner.planPathways(
            batchSize = exitCount,
            existingTotal = store.countPathways(story.id),
            existingHazardous = store.countHazardousPathways(story.id),
            randomness = randomness,
        )

        store.transaction {
            // 1. Obstacles first so exits can reference them.
            val obstacleIds = payload.obstacles.map { spec ->
                store.insertObstacle(
                    Obstacle(
                        storyId = story.id,
                        name = spec.name.trim(),
                        description = spec.description.trim(),
                        obstacleType = parseEnum(ObstacleType.entries, spec.obstacleType, "obstacleType"),
                    ),
                )
            }

            // 2. SUB nodes hang off the segment's origin MAIN node.
            val subIds = payload.nodes.mapIndexed { order, spec ->
                store.insertNode(
                    StoryNode(
                        storyId = story.id,
                        nodeTier = NodeTier.SUB,
                        parentMainNodeId = job.fromMainNodeId,
                        sequenceOrder = order,
                        title = spec.title.trim(),
                        sceneDescription = spec.sceneDescription.trim(),
                        nodeType = parseEnum(NodeType.entries, spec.nodeType, "nodeType"),
                        genStatus = GenStatus.READY,
                    ),
                )
            }

            // 3. Treasures: the LLM gives a short effect phrase; Kotlin wraps it
            //    into the `effect_json` convention ({"effect":"..."}).
            payload.nodes.forEachIndexed { order, spec ->
                spec.treasures.forEach { treasureSpec ->
                    store.insertTreasure(
                        Treasure(
                            storyId = story.id,
                            nodeId = subIds[order],
                            name = treasureSpec.name.trim(),
                            description = treasureSpec.description.trim(),
                            itemType = parseEnum(ItemType.entries, treasureSpec.itemType, "itemType"),
                            effectJson = wrapEffect(treasureSpec.effect),
                        ),
                    )
                }
            }

            // 4. Exits + linked pathways. toNodeIndex -1 continues onward to the
            //    segment's destination MAIN node; any other index is a sibling.
            var planIndex = 0
            payload.nodes.forEachIndexed { order, spec ->
                spec.exits.forEach { exitSpec ->
                    val targetId = if (exitSpec.toNodeIndex == -1) {
                        toNode.id
                    } else {
                        subIds[exitSpec.toNodeIndex]
                    }
                    val obstacleId = exitSpec.obstacleIndex
                        .takeIf { it >= 0 }
                        ?.let { obstacleIds[it] }

                    val exit = fillExitEntity(story.id, subIds[order], exitSpec, obstacleId)
                        .let { base -> exitPlans.getOrNull(planIndex)?.let { base.withHazard(it) } ?: base }
                    val exitId = store.insertExit(exit)
                    val pathway = pathwayEntity(story.id, subIds[order], targetId, exitId)
                        .let { base -> pathwayPlans.getOrNull(planIndex)?.let { base.withHazard(it) } ?: base }
                    store.insertPathway(pathway)
                    planIndex++
                }
            }
        }
    }

    // -----------------------------------------------------------------------
    // FILL_NODE_IMAGE (optional scene art — never blocks the story)
    // -----------------------------------------------------------------------

    private suspend fun runFillNodeImage(job: GenerationJob) {
        val client = imageClient
        val cache = imageCache
        if (client == null || cache == null) {
            // Pipeline not wired (unit tests, or a build without the app
            // singleton): nothing to do — the table keeps its fallback art.
            throw GeminiImageException.MissingApiKeyException("image pipeline not wired")
        }
        val nodeId = job.fromMainNodeId
            ?: throw IllegalStateException("FILL_NODE_IMAGE ${job.id}: target node id missing")

        // Always check the local file FIRST: duplicate jobs (re-visit, re-kickoff)
        // self-heal into READY without ever touching the network.
        if (cache.hasCached(job.storyId, nodeId)) return

        val node = store.getNode(nodeId)
            ?: throw IllegalStateException("FILL_NODE_IMAGE ${job.id}: node $nodeId missing")
        val prompt = GeminiImageClient.PROMPT_PREFIX +
            "${node.title.trim()} — ${node.sceneDescription.trim()}"

        val bytes = client.generateImage(prompt)
        cache.write(job.storyId, nodeId, bytes)
        Log.i(TAG, "Scene art cached for node $nodeId (story ${job.storyId})")
    }

    // -----------------------------------------------------------------------
    // Failure handling
    // -----------------------------------------------------------------------

    private suspend fun markJobFailure(job: GenerationJob, error: Throwable) {
        val message = error.message ?: error::class.java.simpleName
        if (job.jobType == JobType.FILL_NODE_IMAGE) {
            // Scene art is garnish: one attempt only, logged and dropped —
            // the fallback visual stays and the story never stalls on art.
            Log.w(TAG, "Scene art job ${job.id} (node ${job.fromMainNodeId}) failed: $message")
            store.markJobFailed(job.id, GenStatus.FAILED, message, clock())
            return
        }
        if (!isRetryable(error)) {
            // Missing/invalid key or exhausted quota: never worth retrying.
            store.markJobFailed(job.id, GenStatus.FAILED, message, clock())
            return
        }
        val attemptsUsed = job.retryCount + 1
        val nextStatus = if (attemptsUsed < MAX_ATTEMPTS) GenStatus.PENDING else GenStatus.FAILED
        store.markJobFailed(job.id, nextStatus, message, clock())
    }

    private fun isRetryable(error: Throwable): Boolean = when (error) {
        is SarvamException.MissingApiKeyException,
        is SarvamException.InvalidApiKeyException,
        is SarvamException.InsufficientQuotaException,
        -> false
        // Rate limits, overloads, 5xx, transport hiccups, malformed model output
        // and unexpected local errors all get the retry budget.
        else -> true
    }

    private suspend fun requireStory(job: GenerationJob): Story =
        store.getStory(job.storyId)
            ?: throw IllegalStateException("Job ${job.id} references missing story ${job.storyId}")

    // -----------------------------------------------------------------------
    // Helpers
    // -----------------------------------------------------------------------

    private inline fun <reified T : Enum<T>> parseEnum(
        values: Collection<T>,
        raw: String,
        field: String,
    ): T = values.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
        ?: throw SarvamException.MalformedResponseException(
            "$field \"$raw\" is not one of ${values.joinToString { it.name }}",
        )

    /** Wraps the LLM's short effect phrase into the treasure `effect_json` convention. */
    internal fun wrapEffect(effect: String): String {
        val trimmed = effect.trim()
        if (trimmed.isEmpty()) return "{}"
        return buildJsonObject { put("effect", trimmed) }.toString()
    }
}

// ---------------------------------------------------------------------------
// Entity builders shared by both job types
// ---------------------------------------------------------------------------

/** Plain exit row; hazards (if any) are attached later via [withHazard]. */
internal fun spineExitEntity(
    storyId: Long,
    nodeId: Long,
    spec: SpineExitSpec,
    obstacleId: Long? = null,
): NodeExit = NodeExit(
    storyId = storyId,
    nodeId = nodeId,
    label = spec.label.trim(),
    physicalCue = spec.physicalCue.trim(),
    triggerKeywords = spec.triggerKeywords.map { it.trim() }.filter { it.isNotEmpty() },
    obstacleId = obstacleId,
    ruleType = RuleType.NONE,
)

/** Fill exit row: same shape as a spine exit, obstacle already resolved to an id. */
internal fun fillExitEntity(
    storyId: Long,
    nodeId: Long,
    spec: FillExitSpec,
    obstacleId: Long?,
): NodeExit = NodeExit(
    storyId = storyId,
    nodeId = nodeId,
    label = spec.label.trim(),
    physicalCue = spec.physicalCue.trim(),
    triggerKeywords = spec.triggerKeywords.map { it.trim() }.filter { it.isNotEmpty() },
    obstacleId = obstacleId,
    ruleType = RuleType.NONE,
)

/** Pathway linked to its exit; hazards (if any) are attached later via [withHazard]. */
internal fun pathwayEntity(
    storyId: Long,
    fromNodeId: Long,
    toNodeId: Long,
    exitId: Long,
): Pathway = Pathway(
    storyId = storyId,
    fromNodeId = fromNodeId,
    toNodeId = toNodeId,
    exitId = exitId,
    description = "",
    ruleType = RuleType.NONE,
)

/** Enqueues one NODE_FILL job for a spine segment. */
internal suspend fun GenerationStore.enqueueSegmentJob(
    storyId: Long,
    fromMainNodeId: Long,
    toMainNodeId: Long,
    clock: () -> Long = System::currentTimeMillis,
) = insertJob(
    GenerationJob(
        storyId = storyId,
        jobType = JobType.NODE_FILL,
        fromMainNodeId = fromMainNodeId,
        toMainNodeId = toMainNodeId,
        status = GenStatus.PENDING,
        updatedAt = clock(),
    ),
)