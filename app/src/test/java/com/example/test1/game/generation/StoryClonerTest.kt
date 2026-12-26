package com.example.test1.game.generation

import com.example.test1.data.local.entity.NodeExit
import com.example.test1.data.local.entity.Obstacle
import com.example.test1.data.local.entity.Pathway
import com.example.test1.data.local.entity.Story
import com.example.test1.data.local.entity.StoryNode
import com.example.test1.data.local.entity.Treasure
import com.example.test1.model.GenStatus
import com.example.test1.model.NodeTier
import com.example.test1.model.NodeType
import com.example.test1.model.ObstacleType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [StoryCloner]: full deep-copy with FK remaps against a fake
 * [StoryCloner.CloneSink]. Verifies insertion order, id remapping, remix
 * flags, the start-node fix-up and loud failure on dangling references.
 */
class StoryClonerTest {

    private companion object {
        const val NOW = 1_700_000_000_000L
        const val STORY_ID = 1L
        const val NODE_MAIN_A = 10L
        const val NODE_MAIN_B = 11L
        const val NODE_SUB_A = 20L
        const val NODE_SUB_B = 21L
        const val OBSTACLE_ID = 30L
        const val EXIT_A = 100L
        const val EXIT_B = 101L
        const val PATHWAY_A = 1000L
        const val PATHWAY_B = 1001L
        const val TREASURE_ID = 50L
    }

    /** Records every insert in order, handing out fresh ids from 1000 up. */
    private class FakeCloneSink : StoryCloner.CloneSink {
        val operations = mutableListOf<String>()
        val stories = mutableListOf<Story>()
        val obstacles = mutableListOf<Obstacle>()
        val nodes = mutableListOf<StoryNode>()
        val exits = mutableListOf<NodeExit>()
        val pathways = mutableListOf<Pathway>()
        val treasures = mutableListOf<Treasure>()
        val startNodeFixups = mutableListOf<Pair<Long, Long>>()

        private var nextId = 1000L
        private fun freshId(): Long = nextId++

        override suspend fun insertStory(story: Story): Long {
            val id = freshId(); stories += story.copy(id = id); operations += "story"; return id
        }

        override suspend fun insertObstacle(obstacle: Obstacle): Long {
            val id = freshId(); obstacles += obstacle.copy(id = id); operations += "obstacle"; return id
        }

        override suspend fun insertNode(node: StoryNode): Long {
            val id = freshId(); nodes += node.copy(id = id); operations += "node"; return id
        }

        override suspend fun insertExit(exit: NodeExit): Long {
            val id = freshId(); exits += exit.copy(id = id); operations += "exit"; return id
        }

        override suspend fun insertPathway(pathway: Pathway): Long {
            val id = freshId(); pathways += pathway.copy(id = id); operations += "pathway"; return id
        }

        override suspend fun insertTreasure(treasure: Treasure): Long {
            val id = freshId(); treasures += treasure.copy(id = id); operations += "treasure"; return id
        }

        override suspend fun updateStoryStartNode(storyId: Long, startNodeId: Long) {
            startNodeFixups += storyId to startNodeId; operations += "startNode"
        }
    }

    private fun sourceRows(startNodeId: Long? = NODE_MAIN_A) = StoryCloner.SourceRows(
        story = Story(
            id = STORY_ID,
            title = "The Lamp of Naimisha",
            setting = "A forest by the Sarayu",
            backstory = "A lamp went out.",
            startNodeId = startNodeId,
            genStatus = GenStatus.READY,
        ),
        mainNodes = listOf(
            StoryNode(id = NODE_MAIN_A, storyId = STORY_ID, nodeTier = NodeTier.MAIN, sequenceOrder = 0, title = "Riverbank"),
            StoryNode(id = NODE_MAIN_B, storyId = STORY_ID, nodeTier = NodeTier.MAIN, sequenceOrder = 1, title = "Shrine"),
        ),
        subNodes = listOf(
            StoryNode(id = NODE_SUB_A, storyId = STORY_ID, nodeTier = NodeTier.SUB, parentMainNodeId = NODE_MAIN_A, sequenceOrder = 0, title = "Glade"),
            StoryNode(id = NODE_SUB_B, storyId = STORY_ID, nodeTier = NodeTier.SUB, parentMainNodeId = NODE_MAIN_A, sequenceOrder = 1, title = "Hollow"),
        ),
        obstacles = listOf(
            Obstacle(id = OBSTACLE_ID, storyId = STORY_ID, name = "Vine curtain", obstacleType = ObstacleType.PHYSICAL),
        ),
        exits = listOf(
            NodeExit(id = EXIT_A, storyId = STORY_ID, nodeId = NODE_MAIN_A, label = "Trail", obstacleId = OBSTACLE_ID),
            NodeExit(id = EXIT_B, storyId = STORY_ID, nodeId = NODE_SUB_A, label = "Hollow mouth"),
        ),
        pathways = listOf(
            Pathway(id = PATHWAY_A, storyId = STORY_ID, fromNodeId = NODE_MAIN_A, toNodeId = NODE_MAIN_B, exitId = EXIT_A, obstacleId = OBSTACLE_ID),
            Pathway(id = PATHWAY_B, storyId = STORY_ID, fromNodeId = NODE_SUB_A, toNodeId = NODE_SUB_B, exitId = EXIT_B),
        ),
        treasures = listOf(
            Treasure(id = TREASURE_ID, storyId = STORY_ID, nodeId = NODE_MAIN_B, name = "Ember"),
        ),
    )

    // ------------------------------------------------------------------
    // Happy path
    // ------------------------------------------------------------------

    @Test
    fun `clone deep-copies every row with remapped ids and returns the new story id`() = runBlocking {
        val sink = FakeCloneSink()
        val newId = StoryCloner.clone(sourceRows(), "My Remix", NOW, sink)

        assertEquals(1000L, newId) // first inserted id
        assertEquals(1, sink.stories.size)
        assertEquals(1, sink.obstacles.size)
        assertEquals(4, sink.nodes.size) // 2 MAIN + 2 SUB
        assertEquals(2, sink.exits.size)
        assertEquals(2, sink.pathways.size)
        assertEquals(1, sink.treasures.size)
    }

    @Test
    fun `remix story row points at parent and carries remix flags`() = runBlocking {
        val sink = FakeCloneSink()
        StoryCloner.clone(sourceRows(), "  My Remix  ", NOW, sink)

        val story = sink.stories.single()
        assertEquals("My Remix", story.title) // trimmed
        assertEquals(STORY_ID, story.parentStoryId)
        assertEquals(true, story.isCustomRemix)
        assertNull("start node is fixed up after the spine copy", story.startNodeId)
        assertNull("ratings do not carry over", story.rating)
        assertEquals(NOW, story.createdAt)
        assertEquals(GenStatus.READY, story.genStatus) // copied from source
    }

    @Test
    fun `insertion order is fk-respecting in one pass`() = runBlocking {
        val sink = FakeCloneSink()
        StoryCloner.clone(sourceRows(), "Remix", NOW, sink)

        assertEquals(
            listOf("story", "obstacle", "node", "node", "node", "node", "exit", "exit", "pathway", "pathway", "treasure", "startNode"),
            sink.operations,
        )
    }

    @Test
    fun `all foreign keys are remapped to fresh ids`() = runBlocking {
        val sink = FakeCloneSink()
        val newId = StoryCloner.clone(sourceRows(), "Remix", NOW, sink)
        // Ids are handed out in insertion order: story=1000, obstacle=1001,
        // MAIN nodes=1002,1003, SUB nodes=1004,1005, exits=1006,1007,
        // pathways=1008,1009, treasure=1010.
        val mainA = 1002L
        val mainB = 1003L
        val subA = 1004L
        val subB = 1005L
        val exitA = 1006L
        val exitB = 1007L
        val obstacle = 1001L

        // Every row belongs to the new story and keeps its relative structure.
        sink.nodes.forEach { assertEquals(newId, it.storyId) }
        sink.exits.forEach { assertEquals(newId, it.storyId) }
        sink.pathways.forEach { assertEquals(newId, it.storyId) }
        sink.treasures.forEach { assertEquals(newId, it.storyId) }
        sink.obstacles.forEach { assertEquals(newId, it.storyId) }

        // SUB parents point at the copied MAIN node.
        assertEquals(listOf(mainA, mainA), sink.nodes.filter { it.nodeTier == NodeTier.SUB }.map { it.parentMainNodeId })
        // MAIN nodes have no parent.
        assertEquals(listOf(null, null), sink.nodes.filter { it.nodeTier == NodeTier.MAIN }.map { it.parentMainNodeId })

        // Exit FKs.
        assertEquals(mainA, sink.exits[0].nodeId)
        assertEquals(obstacle, sink.exits[0].obstacleId)
        assertEquals(subA, sink.exits[1].nodeId)
        assertNull(sink.exits[1].obstacleId)

        // Pathway FKs.
        assertEquals(mainA, sink.pathways[0].fromNodeId)
        assertEquals(mainB, sink.pathways[0].toNodeId)
        assertEquals(exitA, sink.pathways[0].exitId)
        assertEquals(obstacle, sink.pathways[0].obstacleId)
        assertEquals(subA, sink.pathways[1].fromNodeId)
        assertEquals(subB, sink.pathways[1].toNodeId)
        assertEquals(exitB, sink.pathways[1].exitId)
        assertNull(sink.pathways[1].obstacleId)

        // Treasure FK.
        assertEquals(mainB, sink.treasures.single().nodeId)

        // Start-node fix-up targets the copied first MAIN node.
        assertEquals(listOf(newId to mainA), sink.startNodeFixups)
        assertTrue(newId > 0)
    }

    @Test
    fun `clone without a start node skips the fix-up`() = runBlocking {
        val sink = FakeCloneSink()
        StoryCloner.clone(sourceRows(startNodeId = null), "Remix", NOW, sink)
        assertEquals(emptyList<Pair<Long, Long>>(), sink.startNodeFixups)
    }

    // ------------------------------------------------------------------
    // Corruption handling
    // ------------------------------------------------------------------

    @Test
    fun `dangling exit node reference fails loudly`() = runBlocking {
        val sink = FakeCloneSink()
        val broken = sourceRows().copy(
            exits = listOf(
                NodeExit(id = EXIT_A, storyId = STORY_ID, nodeId = 999L, label = "Dangling"),
            ),
        )
        val error = assertThrows(IllegalStateException::class.java) {
            runBlocking { StoryCloner.clone(broken, "Remix", NOW, sink) }
        }
        assertTrue(error.message!!.contains("NodeExit.nodeId"))
        assertTrue(error.message!!.contains("999"))
    }

    @Test
    fun `dangling sub-node parent reference fails loudly`() = runBlocking {
        val sink = FakeCloneSink()
        val broken = sourceRows().copy(
            subNodes = listOf(
                StoryNode(id = NODE_SUB_A, storyId = STORY_ID, nodeTier = NodeTier.SUB, parentMainNodeId = 777L, title = "Orphan"),
            ),
            exits = emptyList(),
            pathways = emptyList(),
            treasures = emptyList(),
        )
        val error = assertThrows(IllegalStateException::class.java) {
            runBlocking { StoryCloner.clone(broken, "Remix", NOW, sink) }
        }
        assertTrue(error.message!!.contains("StoryNode.parentMainNodeId"))
    }

    @Test
    fun `dangling start node reference fails loudly`() = runBlocking {
        val sink = FakeCloneSink()
        val broken = sourceRows(startNodeId = 555L)
        val error = assertThrows(IllegalStateException::class.java) {
            runBlocking { StoryCloner.clone(broken, "Remix", NOW, sink) }
        }
        assertTrue(error.message!!.contains("Story.startNodeId"))
    }
}