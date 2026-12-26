package com.example.test1.game.generation

import com.example.test1.data.local.entity.GenerationJob
import com.example.test1.data.local.entity.NodeExit
import com.example.test1.data.local.entity.Obstacle
import com.example.test1.data.local.entity.Pathway
import com.example.test1.data.local.entity.Story
import com.example.test1.data.local.entity.StoryNode
import com.example.test1.data.local.entity.Treasure
import com.example.test1.model.GenStatus
import com.example.test1.model.JobType

/**
 * Storage port used by [StoryGeneratorWorker].
 *
 * The worker never touches Room directly: every read/write goes through this
 * interface so JVM tests can drive the full generation lifecycle against an
 * in-memory fake (no Robolectric, no Android). [com.example.test1.data.repository.RoomGenerationStore]
 * is the production implementation.
 *
 * [transaction] groups a whole job's writes so a crash mid-job can never
 * leave a half-generated segment behind; the fake simply runs the block.
 */
interface GenerationStore {

    // --- story ----------------------------------------------------------------

    suspend fun getStory(storyId: Long): Story?

    suspend fun insertStory(story: Story): Long

    /** Marks the spine playable: sets start_node_id + gen_status in one row write. */
    suspend fun updateSpineReady(storyId: Long, startNodeId: Long, genStatus: GenStatus)

    // --- blueprint rows ---------------------------------------------------------

    suspend fun getNode(nodeId: Long): StoryNode?

    suspend fun insertNode(node: StoryNode): Long

    suspend fun insertObstacle(obstacle: Obstacle): Long

    suspend fun insertExit(exit: NodeExit): Long

    suspend fun insertPathway(pathway: Pathway): Long

    suspend fun insertTreasure(treasure: Treasure): Long

    // --- hazard-sparsity counters ------------------------------------------------

    suspend fun countExits(storyId: Long): Int

    suspend fun countHazardousExits(storyId: Long): Int

    suspend fun countPathways(storyId: Long): Int

    suspend fun countHazardousPathways(storyId: Long): Int

    // --- job queue ----------------------------------------------------------------

    suspend fun insertJob(job: GenerationJob): Long

    suspend fun getPendingJobs(): List<GenerationJob>

    suspend fun updateJobStatus(jobId: Long, status: GenStatus, updatedAt: Long)

    /** Increments retry_count and moves the job to [status] (PENDING retry or FAILED). */
    suspend fun markJobFailed(jobId: Long, status: GenStatus, errorMessage: String?, updatedAt: Long)

    // --- atomicity ------------------------------------------------------------------

    suspend fun <T> transaction(block: suspend () -> T): T
}

/** Convenience for callers that only need to enqueue a job. */
suspend fun GenerationStore.enqueueJob(
    storyId: Long,
    jobType: JobType,
    fromMainNodeId: Long? = null,
    toMainNodeId: Long? = null,
    clock: () -> Long = System::currentTimeMillis,
): Long = insertJob(
    GenerationJob(
        storyId = storyId,
        jobType = jobType,
        fromMainNodeId = fromMainNodeId,
        toMainNodeId = toMainNodeId,
        status = GenStatus.PENDING,
        updatedAt = clock(),
    ),
)