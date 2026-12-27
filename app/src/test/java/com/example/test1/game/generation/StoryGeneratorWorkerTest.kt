package com.example.test1.game.generation

import com.example.test1.data.local.entity.GenerationJob
import com.example.test1.data.local.entity.NodeExit
import com.example.test1.data.local.entity.Obstacle
import com.example.test1.data.local.entity.Pathway
import com.example.test1.data.local.entity.Story
import com.example.test1.data.local.entity.StoryNode
import com.example.test1.data.local.entity.Treasure
import com.example.test1.data.remote.SarvamApiClient
import com.example.test1.data.remote.SarvamConfig
import com.example.test1.data.remote.SarvamHttpClientFactory
import com.example.test1.game.prompts.PromptSource
import com.example.test1.model.DamageFormulas
import com.example.test1.model.GenStatus
import com.example.test1.model.JobType
import com.example.test1.model.NodeTier
import com.example.test1.model.NodeType
import com.example.test1.model.ObstacleType
import com.example.test1.model.OnFailBehaviors
import com.example.test1.model.RuleType
import com.example.test1.model.StatType
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * End-to-end unit tests for [StoryGeneratorWorker]: MockEngine answers the
 * world-generation endpoint, [FakeGenerationStore] replaces Room and
 * [FixedRandomness] pins every hazard decision. Zero network, zero randomness,
 * zero Android runtime.
 */
class StoryGeneratorWorkerTest {

    private companion object {
        const val TEST_KEY = "test-key-123"
        const val STORY_ID = 1L
        const val NOW = 1_700_000_000_000L

        /** Minimal valid spine: 3 MAIN nodes, 2 exits (one per non-last node). */
        val SPINE_JSON = """
            {
              "setting": "The Naimisha forest",
              "backstory": "A lamp went out.",
              "nodes": [
                {
                  "title": "Bank of the Sarayu",
                  "sceneDescription": "Dawn mist over the river.",
                  "nodeType": "OPENING",
                  "exits": [
                    {"label": "Follow the deer trail", "physicalCue": "walk onward",
                     "triggerKeywords": ["trail", "deer"], "toNodeIndex": 1}
                  ]
                },
                {
                  "title": "The Crooked Banyan",
                  "sceneDescription": "A vast banyan blocks the path.",
                  "nodeType": "CHALLENGE",
                  "exits": [
                    {"label": "Circle around the roots", "physicalCue": "step around",
                     "triggerKeywords": ["around"], "toNodeIndex": 2}
                  ]
                },
                {
                  "title": "The Dark Pool",
                  "sceneDescription": "Still water, no reflection.",
                  "nodeType": "FINALE",
                  "exits": []
                }
              ]
            }
        """.trimIndent()

        /** Minimal valid fill: 1 obstacle, 2 SUB nodes, 1 treasure, 2 onward exits. */
        val FILL_JSON = """
            {
              "obstacles": [
                {"name": "Coiled serpent", "description": "A serpent blocks the hollow.",
                 "obstacleType": "GUARDIAN"}
              ],
              "nodes": [
                {
                  "title": "Serpent Guard",
                  "sceneDescription": "Scales glint in the dark.",
                  "nodeType": "CHALLENGE",
                  "treasures": [
                    {"name": "Tulsi Mala", "description": "A sacred garland.",
                     "itemType": "ARTIFACT", "effect": "Calms the mind"}
                  ],
                  "exits": [
                    {"label": "Pass the guardian", "physicalCue": "bow low",
                     "triggerKeywords": ["pass"], "toNodeIndex": -1, "obstacleIndex": 0}
                  ]
                },
                {
                  "title": "Hidden Spring",
                  "sceneDescription": "Clear water bubbles up.",
                  "nodeType": "DISCOVERY",
                  "treasures": [],
                  "exits": [
                    {"label": "Return to the trail", "toNodeIndex": -1}
                  ]
                }
              ]
            }
        """.trimIndent()
    }

    // ------------------------------------------------------------------
    // Fakes
    // ------------------------------------------------------------------

    /** In-memory [GenerationStore]; mirrors the DAO semantics the worker relies on. */
    private class FakeGenerationStore(var story: Story?) : GenerationStore {

        private var nextId = 1L

        val nodes = mutableListOf<StoryNode>()
        val exits = mutableListOf<NodeExit>()
        val pathways = mutableListOf<Pathway>()
        val obstacles = mutableListOf<Obstacle>()
        val treasures = mutableListOf<Treasure>()
        val jobs = mutableListOf<GenerationJob>()

        override suspend fun getStory(storyId: Long): Story? = story?.takeIf { it.id == storyId }

        override suspend fun insertStory(story: Story): Long {
            val id = nextId++
            this.story = story.copy(id = id)
            return id
        }

        override suspend fun updateSpineReady(storyId: Long, startNodeId: Long, genStatus: GenStatus) {
            story = story?.takeIf { it.id == storyId }?.copy(startNodeId = startNodeId, genStatus = genStatus)
        }

        override suspend fun getNode(nodeId: Long): StoryNode? = nodes.firstOrNull { it.id == nodeId }

        override suspend fun insertNode(node: StoryNode): Long =
            node.copy(id = nextId++).also { nodes += it }.id

        override suspend fun insertObstacle(obstacle: Obstacle): Long =
            obstacle.copy(id = nextId++).also { obstacles += it }.id

        override suspend fun insertExit(exit: NodeExit): Long =
            exit.copy(id = nextId++).also { exits += it }.id

        override suspend fun insertPathway(pathway: Pathway): Long =
            pathway.copy(id = nextId++).also { pathways += it }.id

        override suspend fun insertTreasure(treasure: Treasure): Long =
            treasure.copy(id = nextId++).also { treasures += it }.id

        override suspend fun countExits(storyId: Long): Int = exits.count { it.storyId == storyId }

        override suspend fun countHazardousExits(storyId: Long): Int =
            exits.count { it.storyId == storyId && it.ruleType != RuleType.NONE }

        override suspend fun countPathways(storyId: Long): Int = pathways.count { it.storyId == storyId }

        override suspend fun countHazardousPathways(storyId: Long): Int =
            pathways.count { it.storyId == storyId && it.ruleType != RuleType.NONE }

        override suspend fun insertJob(job: GenerationJob): Long =
            job.copy(id = nextId++).also { jobs += it }.id

        override suspend fun getPendingJobs(): List<GenerationJob> =
            jobs.filter { it.status == GenStatus.PENDING }.sortedBy { it.updatedAt }

        override suspend fun updateJobStatus(jobId: Long, status: GenStatus, updatedAt: Long) {
            jobs.replaceAll { job ->
                if (job.id == jobId) job.copy(status = status, updatedAt = updatedAt) else job
            }
        }

        /** Mirrors the DAO: the failure write always increments retry_count. */
        override suspend fun markJobFailed(
            jobId: Long,
            status: GenStatus,
            errorMessage: String?,
            updatedAt: Long,
        ) {
            jobs.replaceAll { job ->
                if (job.id == jobId) {
                    job.copy(
                        status = status,
                        errorMessage = errorMessage,
                        retryCount = job.retryCount + 1,
                        updatedAt = updatedAt,
                    )
                } else {
                    job
                }
            }
        }

        override suspend fun <T> transaction(block: suspend () -> T): T = block()
    }

    /** Pins every random decision: floats 0.0, ints always 0. */
    private object FixedRandomness : Randomness {
        override fun nextFloat(): Float = 0.0f
        override fun nextInt(bound: Int): Int = 0
    }

    /**
     * Prompt source whose user templates carry the real placeholders so the
     * wiring test can prove both the markdown load AND the placeholder
     * substitution land on the wire.
     */
    private val prompts = GenerationPrompts(
        PromptSource { name ->
            when (name) {
                "world-spine-user" -> "SPINE USER {title} / {setting} / {backstory}"
                "world-fill-user" -> "FILL USER {title} / {from} / {to}"
                else -> "MARKER:$name"
            }
        },
    )

    /** MockEngine-backed Sarvam client that serves one configurable chat-completion payload. */
    private class FakeSarvam(val apiKey: String = TEST_KEY) {
        var llmContent: String = ""
        var llmStatus: HttpStatusCode = HttpStatusCode.OK
        var llmCalls: Int = 0
            private set

        /** Raw JSON body of the last world-generation request. */
        var lastRequestBody: String? = null
            private set

        fun client(): SarvamApiClient {
            val engine = MockEngine.create {
                addHandler { request: HttpRequestData ->
                    llmCalls++
                    lastRequestBody = (request.body as? TextContent)?.text
                    respond(
                        content = chatResponse(llmContent),
                        status = llmStatus,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            }
            return SarvamApiClient(SarvamHttpClientFactory.buildWithEngine(engine), apiKey)
        }

        /** Builds the OpenAI-style envelope with the payload properly JSON-escaped. */
        private fun chatResponse(content: String): String = buildJsonObject {
            put(
                "choices",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put(
                                "message",
                                buildJsonObject {
                                    put("role", "assistant")
                                    put("content", content)
                                },
                            )
                        },
                    )
                },
            )
        }.toString()
    }

    private fun story(title: String = "The Lamp of Naimisha") = Story(
        id = STORY_ID,
        title = title,
        setting = "The Naimisha forest",
        backstory = "A lamp went out.",
    )

    // ------------------------------------------------------------------
    // SPINE_KICKOFF
    // ------------------------------------------------------------------

    @Test
    fun `spine kickoff makes the story playable and enqueues one fill job per segment`() = runBlocking {
        val store = FakeGenerationStore(story())
        store.insertJob(GenerationJob(storyId = STORY_ID, jobType = JobType.SPINE_KICKOFF))
        val sarvam = FakeSarvam()
        sarvam.llmContent = SPINE_JSON
        val worker = StoryGeneratorWorker(store, sarvam.client(), prompts, FixedRandomness, clock = { NOW })

        assertTrue(worker.runPendingJob())

        // 3 MAIN nodes, READY, in spine order.
        assertEquals(3, store.nodes.size)
        assertEquals(
            listOf("Bank of the Sarayu", "The Crooked Banyan", "The Dark Pool"),
            store.nodes.map { it.title },
        )
        store.nodes.forEachIndexed { i, node ->
            assertEquals(NodeTier.MAIN, node.nodeTier)
            assertEquals(i, node.sequenceOrder)
            assertEquals(GenStatus.READY, node.genStatus)
            assertNull(node.parentMainNodeId)
        }

        // Every spine exit got exactly one linked pathway.
        assertEquals(2, store.exits.size)
        assertEquals(2, store.pathways.size)
        store.exits.forEach { exit ->
            assertEquals(1, store.pathways.count { it.exitId == exit.id })
        }

        // Story flipped to READY with the first spine node as the start.
        val updated = store.getStory(STORY_ID)
        assertNotNull(updated)
        assertEquals(GenStatus.READY, updated!!.genStatus)
        assertEquals(store.nodes.first().id, updated.startNodeId)

        // One PENDING NODE_FILL job per spine segment, in spine order.
        val fillJobs = store.jobs.filter { it.jobType == JobType.NODE_FILL }
        assertEquals(2, fillJobs.size)
        assertEquals(
            listOf(
                store.nodes[0].id to store.nodes[1].id,
                store.nodes[1].id to store.nodes[2].id,
            ),
            fillJobs.map { it.fromMainNodeId to it.toMainNodeId },
        )
        fillJobs.forEach { assertEquals(GenStatus.PENDING, it.status) }

        // One PENDING scene-art job per spine node, queued behind the fills.
        val imageJobs = store.jobs.filter { it.jobType == JobType.FILL_NODE_IMAGE }
        assertEquals(3, imageJobs.size)
        assertEquals(
            store.nodes.map { it.id },
            imageJobs.map { it.fromMainNodeId },
        )
        imageJobs.forEach { assertEquals(GenStatus.PENDING, it.status) }

        // The kickoff job itself is READY.
        assertEquals(GenStatus.READY, store.jobs.single { it.jobType == JobType.SPINE_KICKOFF }.status)

        // Hazard sparsity for a 2-exit story: exactly 1 of each carries a rule,
        // and every rule field was chosen by Kotlin (FixedRandomness => THRESHOLD/
        // STRENGTH/10/1 attempt/FIXED_1D6/DAMAGE), never by the LLM.
        val hazard = HazardPlan(
            ruleType = RuleType.THRESHOLD,
            statUsed = StatType.STRENGTH,
            targetValue = 10,
            attemptsRequired = 1,
            damageFormula = DamageFormulas.FIXED_1D6,
            onFailBehavior = OnFailBehaviors.DAMAGE,
        )
        assertEquals(RuleType.NONE, store.exits[0].ruleType)
        assertHazard(hazard, store.exits[1])
        assertEquals(RuleType.NONE, store.pathways[0].ruleType)
        assertHazard(hazard, store.pathways[1])

        assertEquals(1, sarvam.llmCalls)
    }

    @Test
    fun `world-gen calls carry the markdown prompt templates with story values filled in`() = runBlocking {
        val store = FakeGenerationStore(story())
        store.insertJob(GenerationJob(storyId = STORY_ID, jobType = JobType.SPINE_KICKOFF))
        val sarvam = FakeSarvam()
        sarvam.llmContent = SPINE_JSON
        val worker = StoryGeneratorWorker(store, sarvam.client(), prompts, FixedRandomness, clock = { NOW })

        // Spine kickoff: both spine templates travel in the request, values substituted.
        assertTrue(worker.runPendingJob())
        var body = requireNotNull(sarvam.lastRequestBody) { "no spine request was made" }
        assertTrue(
            "spine system prompt must come from world-spine-system.md: $body",
            body.contains("MARKER:world-spine-system"),
        )
        assertTrue(
            "spine user prompt must come from world-spine-user.md: $body",
            body.contains("SPINE USER"),
        )
        assertTrue("spine user prompt must carry the story title: $body", body.contains("The Lamp of Naimisha"))
        assertTrue("spine user prompt must carry the setting: $body", body.contains("The Naimisha forest"))
        assertTrue("spine user prompt must carry the backstory: $body", body.contains("A lamp went out."))

        // The queued fill job: both fill templates travel in its request, bridge titles substituted.
        sarvam.llmContent = FILL_JSON
        assertTrue(worker.runPendingJob())
        body = requireNotNull(sarvam.lastRequestBody) { "no fill request was made" }
        assertTrue(
            "fill system prompt must come from world-fill-system.md: $body",
            body.contains("MARKER:world-fill-system"),
        )
        assertTrue(
            "fill user prompt must come from world-fill-user.md: $body",
            body.contains("FILL USER"),
        )
        assertTrue(
            "fill user prompt must bridge the first segment's titles: $body",
            body.contains("Bank of the Sarayu") && body.contains("The Crooked Banyan"),
        )
    }

    private fun assertHazard(expected: HazardPlan, exit: NodeExit) {
        assertEquals(expected.ruleType, exit.ruleType)
        assertEquals(expected.statUsed, exit.statUsed)
        assertEquals(expected.targetValue, exit.targetValue)
        assertEquals(expected.attemptsRequired, exit.attemptsRequired)
        assertEquals(expected.damageFormula, exit.damageFormula)
        assertEquals(expected.onFailBehavior, exit.onFailBehavior)
    }

    private fun assertHazard(expected: HazardPlan, pathway: Pathway) {
        assertEquals(expected.ruleType, pathway.ruleType)
        assertEquals(expected.statUsed, pathway.statUsed)
        assertEquals(expected.targetValue, pathway.targetValue)
        assertEquals(expected.attemptsRequired, pathway.attemptsRequired)
        assertEquals(expected.damageFormula, pathway.damageFormula)
        assertEquals(expected.onFailBehavior, pathway.onFailBehavior)
    }

    // ------------------------------------------------------------------
    // NODE_FILL
    // ------------------------------------------------------------------

    @Test
    fun `node fill fleshes out one segment with kotlin-owned structure`() = runBlocking {
        val store = FakeGenerationStore(story())
        // Seed a finished spine: 3 MAIN nodes + 2 exits + 2 pathways (1 hazardous each,
        // exactly what SPINE_KICKOFF leaves behind for segment 11 -> 12).
        store.nodes += listOf(
            StoryNode(
                id = 10L, storyId = STORY_ID, nodeTier = NodeTier.MAIN, sequenceOrder = 0,
                title = "Bank of the Sarayu", nodeType = NodeType.OPENING, genStatus = GenStatus.READY,
            ),
            StoryNode(
                id = 11L, storyId = STORY_ID, nodeTier = NodeTier.MAIN, sequenceOrder = 1,
                title = "The Crooked Banyan", nodeType = NodeType.CHALLENGE, genStatus = GenStatus.READY,
            ),
            StoryNode(
                id = 12L, storyId = STORY_ID, nodeTier = NodeTier.MAIN, sequenceOrder = 2,
                title = "The Dark Pool", nodeType = NodeType.FINALE, genStatus = GenStatus.READY,
            ),
        )
        store.exits += listOf(
            NodeExit(id = 20L, storyId = STORY_ID, nodeId = 10L, label = "Follow the deer trail"),
            NodeExit(
                id = 21L, storyId = STORY_ID, nodeId = 11L, label = "Circle around the roots",
                ruleType = RuleType.THRESHOLD, statUsed = StatType.STRENGTH, targetValue = 7,
                damageFormula = DamageFormulas.FIXED_1D6, onFailBehavior = OnFailBehaviors.DAMAGE,
            ),
        )
        store.pathways += listOf(
            Pathway(id = 30L, storyId = STORY_ID, fromNodeId = 10L, toNodeId = 11L, exitId = 20L),
            Pathway(
                id = 31L, storyId = STORY_ID, fromNodeId = 11L, toNodeId = 12L, exitId = 21L,
                ruleType = RuleType.THRESHOLD, statUsed = StatType.STRENGTH, targetValue = 7,
                damageFormula = DamageFormulas.FIXED_1D6, onFailBehavior = OnFailBehaviors.DAMAGE,
            ),
        )
        store.insertJob(
            GenerationJob(
                storyId = STORY_ID,
                jobType = JobType.NODE_FILL,
                fromMainNodeId = 11L,
                toMainNodeId = 12L,
            ),
        )

        val sarvam = FakeSarvam()
        sarvam.llmContent = FILL_JSON
        val worker = StoryGeneratorWorker(store, sarvam.client(), prompts, FixedRandomness, clock = { NOW })

        assertTrue(worker.runPendingJob())

        // Obstacles inserted and typed.
        assertEquals(1, store.obstacles.size)
        assertEquals("Coiled serpent", store.obstacles[0].name)
        assertEquals(ObstacleType.GUARDIAN, store.obstacles[0].obstacleType)

        // SUB nodes hang off the segment's origin MAIN node.
        val subNodes = store.nodes.filter { it.nodeTier == NodeTier.SUB }
        assertEquals(2, subNodes.size)
        subNodes.forEach {
            assertEquals(11L, it.parentMainNodeId)
            assertEquals(GenStatus.READY, it.genStatus)
        }
        val subIds = subNodes.map { it.id }.toSet()

        // Treasure effect phrase wrapped into the effect_json convention by Kotlin.
        assertEquals(1, store.treasures.size)
        val treasure = store.treasures[0]
        assertEquals("Tulsi Mala", treasure.name)
        assertTrue(treasure.nodeId in subIds)
        assertEquals("""{"effect":"Calms the mind"}""", treasure.effectJson)

        // Fill exits hang off SUB nodes; the obstacle index resolved to its real id.
        val fillExits = store.exits.filter { it.nodeId in subIds }
        assertEquals(2, fillExits.size)
        val serpentExit = fillExits.single { it.label == "Pass the guardian" }
        assertEquals(store.obstacles[0].id, serpentExit.obstacleId)
        assertNull(fillExits.single { it.label == "Return to the trail" }.obstacleId)

        // toNodeIndex == -1 continues onward to the segment's destination MAIN node.
        val fillPathways = store.pathways.filter { it.fromNodeId in subIds }
        assertEquals(2, fillPathways.size)
        fillPathways.forEach { assertEquals(12L, it.toNodeId) }

        // Sparsity bands already satisfied by the spine -> no new hazards here.
        fillExits.forEach { assertEquals(RuleType.NONE, it.ruleType) }
        fillPathways.forEach { assertEquals(RuleType.NONE, it.ruleType) }

        assertEquals(GenStatus.READY, store.jobs.single().status)
        assertEquals(1, sarvam.llmCalls)
    }

    // ------------------------------------------------------------------
    // Failure handling
    // ------------------------------------------------------------------

    @Test
    fun `malformed output retries up to MAX_ATTEMPTS then fails the job`() = runBlocking {
        val store = FakeGenerationStore(story())
        store.insertJob(GenerationJob(storyId = STORY_ID, jobType = JobType.SPINE_KICKOFF))
        val sarvam = FakeSarvam()
        sarvam.llmContent = "Sorry, I cannot produce JSON for that request."
        val worker = StoryGeneratorWorker(store, sarvam.client(), prompts, FixedRandomness, clock = { NOW })

        // Attempt 1 of 3: retryable failure -> back to PENDING with retry_count = 1.
        assertTrue(worker.runPendingJob())
        assertEquals(GenStatus.PENDING, store.jobs.single().status)
        assertEquals(1, store.jobs.single().retryCount)
        assertNotNull(store.jobs.single().errorMessage)

        // Attempt 2 of 3: still budget left.
        assertTrue(worker.runPendingJob())
        assertEquals(GenStatus.PENDING, store.jobs.single().status)
        assertEquals(2, store.jobs.single().retryCount)

        // Attempt 3 of 3: budget exhausted -> FAILED with the error message.
        assertTrue(worker.runPendingJob())
        val failed = store.jobs.single()
        assertEquals(GenStatus.FAILED, failed.status)
        assertEquals(StoryGeneratorWorker.MAX_ATTEMPTS, failed.retryCount)
        assertTrue(failed.errorMessage!!.contains("no JSON object"))

        // Queue drained; the story never became playable and nothing was persisted.
        assertFalse(worker.runPendingJob())
        assertEquals(3, sarvam.llmCalls)
        assertEquals(GenStatus.PENDING, store.getStory(STORY_ID)!!.genStatus)
        assertTrue(store.nodes.isEmpty())
    }

    @Test
    fun `missing api key fails the job immediately without retries`() = runBlocking {
        val store = FakeGenerationStore(story())
        store.insertJob(GenerationJob(storyId = STORY_ID, jobType = JobType.SPINE_KICKOFF))
        val sarvam = FakeSarvam(apiKey = "")
        val worker = StoryGeneratorWorker(store, sarvam.client(), prompts, FixedRandomness, clock = { NOW })

        assertTrue(worker.runPendingJob())

        val job = store.jobs.single()
        assertEquals(GenStatus.FAILED, job.status)
        // The failure write still increments retry_count (DAO semantics), but the
        // job is FAILED, not re-queued.
        assertEquals(1, job.retryCount)
        assertTrue(job.errorMessage!!.contains("SARVAM_API_KEY"))
        // checkApiKey() short-circuits before any network call.
        assertEquals(0, sarvam.llmCalls)
        assertTrue(store.nodes.isEmpty())
        assertFalse(worker.runPendingJob())
    }

    @Test
    fun `empty queue reports no work`() = runBlocking {
        val store = FakeGenerationStore(null)
        val sarvam = FakeSarvam()
        val worker = StoryGeneratorWorker(store, sarvam.client(), prompts, FixedRandomness, clock = { NOW })

        assertFalse(worker.runPendingJob())
        assertEquals(0, sarvam.llmCalls)
    }
}
