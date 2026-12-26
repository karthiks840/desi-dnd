package com.example.test1.data.repository

import androidx.room.withTransaction
import com.example.test1.data.local.AppDatabase
import com.example.test1.data.local.entity.GenerationJob
import com.example.test1.data.local.entity.NodeExit
import com.example.test1.data.local.entity.Obstacle
import com.example.test1.data.local.entity.Pathway
import com.example.test1.data.local.entity.Story
import com.example.test1.data.local.entity.StoryNode
import com.example.test1.data.local.entity.Treasure
import com.example.test1.game.generation.GenerationStore
import com.example.test1.model.GenStatus

/**
 * Room-backed [GenerationStore]. Thin pass-through to the DAOs; the only
 * behaviour added here is [transaction], which wraps each generation job's
 * writes in a single database transaction (Room KTX `withTransaction`).
 */
class RoomGenerationStore(
    private val database: AppDatabase,
) : GenerationStore {

    override suspend fun getStory(storyId: Long): Story? =
        database.storyDao().getById(storyId)

    override suspend fun insertStory(story: Story): Long =
        database.storyDao().insert(story)

    override suspend fun updateSpineReady(storyId: Long, startNodeId: Long, genStatus: GenStatus) =
        database.storyDao().updateSpineReady(storyId, startNodeId, genStatus)

    override suspend fun getNode(nodeId: Long): StoryNode? =
        database.storyNodeDao().getById(nodeId)

    override suspend fun insertNode(node: StoryNode): Long =
        database.storyNodeDao().insert(node)

    override suspend fun insertObstacle(obstacle: Obstacle): Long =
        database.obstacleDao().insert(obstacle)

    override suspend fun insertExit(exit: NodeExit): Long =
        database.nodeExitDao().insert(exit)

    override suspend fun insertPathway(pathway: Pathway): Long =
        database.pathwayDao().insert(pathway)

    override suspend fun insertTreasure(treasure: Treasure): Long =
        database.treasureDao().insert(treasure)

    override suspend fun countExits(storyId: Long): Int =
        database.nodeExitDao().countExits(storyId)

    override suspend fun countHazardousExits(storyId: Long): Int =
        database.nodeExitDao().countHazardousExits(storyId)

    override suspend fun countPathways(storyId: Long): Int =
        database.pathwayDao().countPathways(storyId)

    override suspend fun countHazardousPathways(storyId: Long): Int =
        database.pathwayDao().countHazardousPathways(storyId)

    override suspend fun insertJob(job: GenerationJob): Long =
        database.generationJobDao().insert(job)

    override suspend fun getPendingJobs(): List<GenerationJob> =
        database.generationJobDao().getJobsByStatus(GenStatus.PENDING)

    override suspend fun updateJobStatus(jobId: Long, status: GenStatus, updatedAt: Long) =
        database.generationJobDao().updateStatus(jobId, status, updatedAt)

    override suspend fun markJobFailed(
        jobId: Long,
        status: GenStatus,
        errorMessage: String?,
        updatedAt: Long,
    ) = database.generationJobDao().markFailed(jobId, status, errorMessage, updatedAt)

    override suspend fun <T> transaction(block: suspend () -> T): T =
        database.withTransaction(block)
}