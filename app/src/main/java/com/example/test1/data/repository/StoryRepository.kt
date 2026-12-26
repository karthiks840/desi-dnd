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
import com.example.test1.game.generation.StoryCloner
import com.example.test1.model.GenStatus
import com.example.test1.model.JobType
import com.example.test1.model.NodeTier

/**
 * Entry points for the blueprint layer:
 *
 *  - [createStory] — new story row + a PENDING [JobType.SPINE_KICKOFF] job
 *    (idempotent: never enqueues a second active kickoff for the same story).
 *  - [cloneStory] — deep-copies a finished blueprint into a custom remix
 *    ([Story.isCustomRemix] = 1, `parent_story_id` pointing at the original).
 *
 * Blueprint rows are immutable during play; the only sanctioned mutators are
 * the generation worker (new stories) and the cloner (remixes).
 */
class StoryRepository(
    private val database: AppDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    /** Creates a story and queues its spine kickoff. Returns the new story id. */
    suspend fun createStory(
        title: String,
        setting: String = "",
        backstory: String = "",
    ): Long = database.withTransaction {
        val now = clock()
        val storyId = database.storyDao().insert(
            Story(
                title = title.trim(),
                setting = setting.trim(),
                backstory = backstory.trim(),
                genStatus = GenStatus.PENDING,
                createdAt = now,
            ),
        )
        if (database.generationJobDao().getActiveJob(storyId, JobType.SPINE_KICKOFF) == null) {
            database.generationJobDao().insert(
                GenerationJob(
                    storyId = storyId,
                    jobType = JobType.SPINE_KICKOFF,
                    status = GenStatus.PENDING,
                    updatedAt = now,
                ),
            )
        }
        storyId
    }

    /**
     * Deep-copies [storyId] into a custom remix titled [newTitle].
     *
     * Runs as a single transaction: either every row of the copy lands (with
     * FKs remapped through [StoryCloner]) or nothing does. Returns null when
     * the source story does not exist.
     */
    suspend fun cloneStory(
        storyId: Long,
        newTitle: String,
    ): Long? = database.withTransaction {
        val source = database.storyDao().getById(storyId) ?: return@withTransaction null
        val nodeDao = database.storyNodeDao()
        val rows = StoryCloner.SourceRows(
            story = source,
            mainNodes = nodeDao.getNodes(storyId, NodeTier.MAIN),
            subNodes = nodeDao.getNodes(storyId, NodeTier.SUB),
            obstacles = database.obstacleDao().getAllForStory(storyId),
            exits = database.nodeExitDao().getAllForStory(storyId),
            pathways = database.pathwayDao().getAllForStory(storyId),
            treasures = database.treasureDao().getAllForStory(storyId),
        )
        StoryCloner.clone(rows, newTitle.trim(), clock(), daoSink())
    }

    /** [StoryCloner.CloneSink] backed by plain DAO inserts (order is the cloner's). */
    private fun daoSink(): StoryCloner.CloneSink = object : StoryCloner.CloneSink {
        override suspend fun insertStory(story: Story): Long =
            database.storyDao().insert(story)

        override suspend fun insertObstacle(obstacle: Obstacle): Long =
            database.obstacleDao().insert(obstacle)

        override suspend fun insertNode(node: StoryNode): Long =
            database.storyNodeDao().insert(node)

        override suspend fun insertExit(exit: NodeExit): Long =
            database.nodeExitDao().insert(exit)

        override suspend fun insertPathway(pathway: Pathway): Long =
            database.pathwayDao().insert(pathway)

        override suspend fun insertTreasure(treasure: Treasure): Long =
            database.treasureDao().insert(treasure)

        override suspend fun updateStoryStartNode(storyId: Long, startNodeId: Long) {
            database.storyDao().updateStartNodeId(storyId, startNodeId)
        }
    }
}