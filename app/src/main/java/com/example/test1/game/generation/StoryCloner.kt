package com.example.test1.game.generation

import com.example.test1.data.local.entity.NodeExit
import com.example.test1.data.local.entity.Obstacle
import com.example.test1.data.local.entity.Pathway
import com.example.test1.data.local.entity.Story
import com.example.test1.data.local.entity.StoryNode
import com.example.test1.data.local.entity.Treasure

/**
 * Pure deep-copy logic for [StoryRepository.cloneStory]: blueprint stories are
 * immutable during play, so a "custom remix" is a full copy of every row the
 * story owns, rewritten with fresh ids and FK remaps through a single
 * in-memory `Map<oldId, newId>` populated in insertion order.
 *
 * Insertion order is FK-respecting in one pass:
 *
 *   story -> obstacles -> MAIN nodes -> SUB nodes -> exits -> pathways ->
 *   treasures -> story.startNodeId fix-up
 *
 * Every remap goes through [requireMapped], so a corrupted source blueprint
 * (an FK pointing at a row that is not part of the story) fails loudly
 * instead of cloning a dangling reference.
 *
 * The repository supplies a [CloneSink] backed by DAO inserts inside one
 * transaction; tests supply a fake sink and assert the whole plan.
 */
object StoryCloner {

    /** All blueprint rows owned by the source story, loaded by the repository. */
    data class SourceRows(
        val story: Story,
        val mainNodes: List<StoryNode>,
        val subNodes: List<StoryNode>,
        val obstacles: List<Obstacle>,
        val exits: List<NodeExit>,
        val pathways: List<Pathway>,
        val treasures: List<Treasure>,
    )

    /** Insertion port; implemented by the repository (DAOs) and by tests (fake). */
    interface CloneSink {
        suspend fun insertStory(story: Story): Long
        suspend fun insertObstacle(obstacle: Obstacle): Long
        suspend fun insertNode(node: StoryNode): Long
        suspend fun insertExit(exit: NodeExit): Long
        suspend fun insertPathway(pathway: Pathway): Long
        suspend fun insertTreasure(treasure: Treasure): Long
        suspend fun updateStoryStartNode(storyId: Long, startNodeId: Long)
    }

    /**
     * Deep-copies [rows] into a new remix story titled [newTitle] and returns
     * the new story id. The caller is responsible for running this inside a
     * single transaction.
     */
    suspend fun clone(
        rows: SourceRows,
        newTitle: String,
        now: Long,
        sink: CloneSink,
    ): Long {
        val source = rows.story
        val idMap = mutableMapOf<Long, Long>()

        // 1. The story row itself: parent points at the original, remix flag
        //    set, start node unknown until the spine is copied.
        val newStoryId = sink.insertStory(
            source.copy(
                id = 0L,
                parentStoryId = source.id,
                title = newTitle.trim(),
                startNodeId = null,
                isCustomRemix = true,
                rating = null,
                createdAt = now,
            ),
        )
        idMap[source.id] = newStoryId

        // 2. Obstacles (exits reference them).
        rows.obstacles.forEach { obstacle ->
            idMap[obstacle.id] = sink.insertObstacle(remapObstacle(obstacle, newStoryId))
        }

        // 3. MAIN nodes (SUB nodes reference them as parents).
        rows.mainNodes.forEach { node ->
            idMap[node.id] = sink.insertNode(remapNode(node, newStoryId))
        }

        // 4. SUB nodes (exits reference them).
        rows.subNodes.forEach { node ->
            idMap[node.id] = sink.insertNode(
                remapNode(node, newStoryId).copy(
                    parentMainNodeId = node.parentMainNodeId?.let { requireMapped(it, idMap, "StoryNode.parentMainNodeId") },
                ),
            )
        }

        // 5. Exits (pathways reference them).
        rows.exits.forEach { exit ->
            idMap[exit.id] = sink.insertExit(
                remapExit(exit, newStoryId).copy(
                    nodeId = requireMapped(exit.nodeId, idMap, "NodeExit.nodeId"),
                    obstacleId = exit.obstacleId?.let { requireMapped(it, idMap, "NodeExit.obstacleId") },
                ),
            )
        }

        // 6. Pathways (reference nodes + exits + obstacles).
        rows.pathways.forEach { pathway ->
            sink.insertPathway(
                remapPathway(pathway, newStoryId).copy(
                    fromNodeId = requireMapped(pathway.fromNodeId, idMap, "Pathway.fromNodeId"),
                    toNodeId = requireMapped(pathway.toNodeId, idMap, "Pathway.toNodeId"),
                    exitId = pathway.exitId?.let { requireMapped(it, idMap, "Pathway.exitId") },
                    obstacleId = pathway.obstacleId?.let { requireMapped(it, idMap, "Pathway.obstacleId") },
                ),
            )
        }

        // 7. Treasures (reference nodes).
        rows.treasures.forEach { treasure ->
            sink.insertTreasure(
                remapTreasure(treasure, newStoryId).copy(
                    nodeId = requireMapped(treasure.nodeId, idMap, "Treasure.nodeId"),
                ),
            )
        }

        // 8. Fix-up: the new story's start node is the copied first MAIN node.
        source.startNodeId?.let { originalStart ->
            sink.updateStoryStartNode(newStoryId, requireMapped(originalStart, idMap, "Story.startNodeId"))
        }

        return newStoryId
    }

    // -----------------------------------------------------------------------
    // Row remaps (id/story rewritten; FK columns filled in by [clone])
    // -----------------------------------------------------------------------

    fun remapObstacle(obstacle: Obstacle, newStoryId: Long): Obstacle =
        obstacle.copy(id = 0L, storyId = newStoryId)

    fun remapNode(node: StoryNode, newStoryId: Long): StoryNode =
        node.copy(id = 0L, storyId = newStoryId, parentMainNodeId = null)

    fun remapExit(exit: NodeExit, newStoryId: Long): NodeExit =
        exit.copy(id = 0L, storyId = newStoryId, nodeId = 0L, obstacleId = null)

    fun remapPathway(pathway: Pathway, newStoryId: Long): Pathway =
        pathway.copy(id = 0L, storyId = newStoryId, fromNodeId = 0L, toNodeId = 0L, exitId = null, obstacleId = null)

    fun remapTreasure(treasure: Treasure, newStoryId: Long): Treasure =
        treasure.copy(id = 0L, storyId = newStoryId, nodeId = 0L)

    private fun requireMapped(oldId: Long, idMap: Map<Long, Long>, field: String): Long =
        idMap[oldId] ?: throw IllegalStateException(
            "Clone failed: $field points at id $oldId which is not part of the source story",
        )
}