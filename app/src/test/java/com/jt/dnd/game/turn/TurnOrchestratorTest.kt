package com.jt.dnd.game.turn

import com.jt.dnd.data.local.entity.NodeExit
import com.jt.dnd.data.local.entity.Pathway
import com.jt.dnd.data.local.entity.Session
import com.jt.dnd.data.local.entity.SessionInventory
import com.jt.dnd.data.local.entity.SessionPlayerCharacter
import com.jt.dnd.data.local.entity.StoryNode
import com.jt.dnd.data.local.entity.Treasure
import com.jt.dnd.data.local.entity.TurnHistory
import com.jt.dnd.data.remote.SarvamApiClient
import com.jt.dnd.data.remote.SarvamConfig
import com.jt.dnd.data.remote.SarvamException
import com.jt.dnd.data.remote.SarvamHttpClientFactory
import com.jt.dnd.game.engine.DiceRuleEngine
import com.jt.dnd.game.engine.DiceRoller
import com.jt.dnd.game.prompts.PromptSource
import com.jt.dnd.model.DamageFormulas
import com.jt.dnd.model.OnFailBehaviors
import com.jt.dnd.model.RuleType
import com.jt.dnd.model.SessionStatus
import com.jt.dnd.model.StatType
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * End-to-end unit tests for [TurnOrchestrator]: MockEngine answers every
 * Sarvam endpoint, [FakeTurnStore] replaces Room, and check dice arrive as
 * player-supplied values (the player-rolls model) while [FakeDiceRoller]
 * pins only the app-side damage rolls. Zero network, zero randomness, zero
 * Android runtime.
 */
class TurnOrchestratorTest {

    private companion object {
        const val TEST_KEY = "test-key-123"
        const val SESSION = 1L
        const val PLAYER = 7L
        const val NODE_SHRINE = 10L
        const val NODE_GROVE = 20L
        const val NODE_RIVER = 30L
        const val EXIT_101 = 101L
        const val EXIT_201 = 201L
        const val PATHWAY_1001 = 1001L
        const val PATHWAY_1002 = 1002L
        const val TREASURE_55 = 55L
        const val OBSTACLE_9 = 9L
    }

    // ------------------------------------------------------------------
    // Fakes
    // ------------------------------------------------------------------

    /** Hands out queued app-side rolls (damage dice) in order; check dice are player-supplied. */
    private class FakeDiceRoller(vararg rolls: Int) : DiceRoller {
        val requestedSides = mutableListOf<Int>()
        private val queue = ArrayDeque(rolls.toList())

        override fun roll(sides: Int): Int {
            requestedSides += sides
            check(queue.isNotEmpty()) { "Unexpected extra dice roll requested" }
            return queue.removeFirst()
        }
    }

    /** In-memory [TurnStore]; mirrors RoomTurnStore's semantics closely enough to assert them. */
    private class FakeTurnStore : TurnStore {
        val sessions = mutableMapOf<Long, Session>()
        val nodes = mutableMapOf<Long, StoryNode>()
        val exitsByNode = mutableMapOf<Long, MutableList<NodeExit>>()
        val pathwaysByExit = mutableMapOf<Long, Pathway>()
        val treasuresByNode = mutableMapOf<Long, MutableList<Treasure>>()
        /** session → player → live hero row. */
        val characters = mutableMapOf<Long, MutableMap<Long, SessionPlayerCharacter>>()
        val entityStates = mutableMapOf<Triple<Long, String, Long>, com.jt.dnd.data.local.entity.SessionEntityState>()
        val inventory = mutableMapOf<Triple<Long, Long, Long>, SessionInventory>()
        val history = mutableListOf<TurnHistory>()
        val appliedDeltas = mutableListOf<TurnDelta>()

        override suspend fun getSession(sessionId: Long) = sessions[sessionId]
        override suspend fun getNode(nodeId: Long) = nodes[nodeId]
        override suspend fun getExitsForNode(nodeId: Long) = exitsByNode[nodeId].orEmpty()
        override suspend fun getPathwayForExit(exitId: Long) = pathwaysByExit[exitId]
        override suspend fun getTreasuresForNode(nodeId: Long) = treasuresByNode[nodeId].orEmpty()
        override suspend fun getCharacter(sessionId: Long, playerId: Long) = characters[sessionId]?.get(playerId)
        override suspend fun getEntityState(sessionId: Long, entityType: String, entityId: Long) =
            entityStates[Triple(sessionId, entityType, entityId)]

        override suspend fun getOwnedTreasureIds(sessionId: Long, playerId: Long): Set<Long> =
            inventory.keys
                .filter { it.first == sessionId && it.second == playerId }
                .map { it.third }
                .toSet()

        override suspend fun getRecentTurns(sessionId: Long, limit: Int) =
            history.filter { it.sessionId == sessionId }
                .sortedByDescending { it.turnNumber }
                .take(limit)

        override suspend fun applyTurn(delta: TurnDelta): Int {
            appliedDeltas += delta
            delta.newStateHp?.let { hp ->
                val existing = characters.getValue(delta.sessionId).getValue(delta.playerId)
                characters.getValue(delta.sessionId)[delta.playerId] =
                    existing.copy(hp = hp, isAlive = !delta.heroDied)
            }
            delta.entityStateWrites.forEach {
                entityStates[Triple(it.sessionId, it.entityType, it.entityId)] = it
            }
            delta.treasurePickups.forEach { treasureId ->
                inventory.putIfAbsent(
                    Triple(delta.sessionId, delta.playerId, treasureId),
                    SessionInventory(
                        sessionId = delta.sessionId,
                        playerId = delta.playerId,
                        treasureId = treasureId,
                        quantity = 1,
                    ),
                )
            }
            delta.movedToNodeId?.let { nodeId ->
                sessions[delta.sessionId] = sessions.getValue(delta.sessionId).copy(currentNodeId = nodeId)
            }
            val turnNumber = history.count { it.sessionId == delta.sessionId } + 1
            history += TurnHistory(
                sessionId = delta.sessionId,
                turnNumber = turnNumber,
                playerId = delta.playerId,
                nodeId = delta.sceneNodeId,
                playerAction = delta.playerAction,
                matchedExitId = delta.matchedExitId,
                diceRollSummary = delta.diceRollSummary,
                dmNarration = delta.dmNarration,
                stateDeltaJson = delta.stateDeltaJson,
            )
            return turnNumber
        }
    }

    // ------------------------------------------------------------------
    // Wire fixtures (MockEngine)
    // ------------------------------------------------------------------

    private var sttTranscript = "I take the deer trail"
    private var sttStatus = HttpStatusCode.OK
    private var prismProbabilities: Map<String, Double> = mapOf(
        EXIT_101.toString() to 0.9,
        SarvamConfig.CUSTOM_INVESTIGATE_EXIT_ID to 0.05,
        EXIT_201.toString() to 0.05,
    )
    private var narrationText = "You slip through the reeds as the mist closes behind you."
    private var ttsStatus = HttpStatusCode.OK
    private val requestPaths = mutableListOf<String>()

    /** Raw JSON bodies of the last chat-completions / text-to-speech calls. */
    private var lastChatBody: String? = null
    private var lastTtsBody: String? = null

    private val ttsAudioBytes: ByteArray
        get() = "AUDIO".toByteArray()

    private fun prismResponse(): String {
        val probs = prismProbabilities.entries.joinToString(",") { "\"${it.key}\":${it.value}" }
        // Mirrors the live wire shape: top-level `model`/`usage` and the
        // per-answer `type` key must all be tolerated (or read) by the DTOs.
        return """{"model":"sarvam-prism","answers":{"intent":{"type":"choice","choice":null,"confidence":0.5,"probabilities":{$probs}}},"usage":{"input_tokens":100,"output_tokens":0}}"""
    }

    private fun client(): SarvamApiClient {
        val engine = MockEngine.create {
            addHandler { request: HttpRequestData ->
                requestPaths += request.url.encodedPath
                val requestBody = (request.body as? TextContent)?.text
                val (body, status) = when (request.url.encodedPath) {
                    SarvamConfig.PATH_SPEECH_TO_TEXT ->
                        """{"transcript":"$sttTranscript"}""" to sttStatus
                    SarvamConfig.PATH_SYSTEM_ONE -> prismResponse() to HttpStatusCode.OK
                    SarvamConfig.PATH_CHAT_COMPLETIONS -> {
                        lastChatBody = requestBody
                        """{"choices":[{"message":{"role":"assistant","content":"$narrationText"}}]}""" to HttpStatusCode.OK
                    }
                    SarvamConfig.PATH_TEXT_TO_SPEECH -> {
                        lastTtsBody = requestBody
                        """{"audios":["${Base64.getEncoder().encodeToString(ttsAudioBytes)}"]}""" to ttsStatus
                    }
                    else -> "{}" to HttpStatusCode.NotFound
                }
                respond(
                    content = body,
                    status = status,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }
        }
        return SarvamApiClient(SarvamHttpClientFactory.buildWithEngine(engine), TEST_KEY)
    }

    // ------------------------------------------------------------------
    // Blueprint fixtures
    // ------------------------------------------------------------------

    private fun node(id: Long, title: String) = StoryNode(
        id = id,
        storyId = 1L,
        title = title,
        sceneDescription = "A $title scene.",
    )

    private fun hero(hp: Int = 10, strength: Int = 3, wisdom: Int = 4) = SessionPlayerCharacter(
        sessionId = SESSION,
        playerId = PLAYER,
        characterId = 1L,
        heroName = "Arjun",
        hp = hp,
        maxHp = 10,
        strength = strength,
        wisdom = wisdom,
        charisma = 5,
    )

    private fun exit(
        id: Long = EXIT_101,
        nodeId: Long = NODE_SHRINE,
        ruleType: RuleType = RuleType.NONE,
        statUsed: StatType? = null,
        targetValue: Int? = null,
        attemptsRequired: Int = 1,
        damageFormula: String? = null,
        onFailBehavior: String? = null,
        obstacleId: Long? = null,
    ) = NodeExit(
        id = id,
        storyId = 1L,
        nodeId = nodeId,
        label = "Exit $id",
        physicalCue = "go through exit $id",
        triggerKeywords = listOf("exit$id"),
        obstacleId = obstacleId,
        ruleType = ruleType,
        statUsed = statUsed,
        targetValue = targetValue,
        attemptsRequired = attemptsRequired,
        damageFormula = damageFormula,
        onFailBehavior = onFailBehavior,
    )

    private fun pathway(
        id: Long = PATHWAY_1001,
        exitId: Long? = EXIT_101,
        fromNodeId: Long = NODE_SHRINE,
        toNodeId: Long = NODE_GROVE,
        ruleType: RuleType = RuleType.NONE,
        statUsed: StatType? = null,
        targetValue: Int? = null,
        attemptsRequired: Int = 1,
        damageFormula: String? = null,
        onFailBehavior: String? = null,
    ) = Pathway(
        id = id,
        storyId = 1L,
        fromNodeId = fromNodeId,
        toNodeId = toNodeId,
        exitId = exitId,
        description = "Path to node $toNodeId",
        ruleType = ruleType,
        statUsed = statUsed,
        targetValue = targetValue,
        attemptsRequired = attemptsRequired,
        damageFormula = damageFormula,
        onFailBehavior = onFailBehavior,
    )

    private fun treasure(id: Long = TREASURE_55, nodeId: Long = NODE_GROVE) = Treasure(
        id = id,
        storyId = 1L,
        nodeId = nodeId,
        name = "The Naimisha Ember",
    )

    private fun seededStore(
        hero: SessionPlayerCharacter = hero(),
        exitRow: NodeExit = exit(),
        pathwayRow: Pathway? = pathway(),
        withTreasure: Boolean = true,
        status: SessionStatus = SessionStatus.ACTIVE,
        currentNodeId: Long? = NODE_SHRINE,
    ): FakeTurnStore {
        val store = FakeTurnStore()
        store.sessions[SESSION] = Session(
            id = SESSION,
            storyId = 1L,
            sessionName = "Test Table",
            currentNodeId = currentNodeId,
            status = status,
        )
        store.nodes[NODE_SHRINE] = node(NODE_SHRINE, "Shrine")
        store.nodes[NODE_GROVE] = node(NODE_GROVE, "Grove")
        store.exitsByNode[NODE_SHRINE] = mutableListOf(exitRow)
        if (pathwayRow != null) store.pathwaysByExit[exitRow.id] = pathwayRow
        if (withTreasure) store.treasuresByNode[NODE_GROVE] = mutableListOf(treasure())
        store.characters[SESSION] = mutableMapOf(PLAYER to hero)
        return store
    }

    private fun orchestrator(
        store: TurnStore,
        roller: DiceRoller,
        prompts: PromptSource = PromptSource { "MARKER:$it" },
        styleNotes: () -> String = { "" },
    ) = TurnOrchestrator(client(), store, DiceRuleEngine(roller), prompts, styleNotes)

    private fun input() = TurnInput(SESSION, PLAYER, byteArrayOf(1, 2, 3, 4))

    private fun TurnResult.asSpoken(): TurnResult.Spoken {
        assertTrue("expected Spoken but was $this", this is TurnResult.Spoken)
        return this as TurnResult.Spoken
    }

    private fun TurnResult.asAwaitingRoll(): TurnResult.AwaitingRoll {
        assertTrue("expected AwaitingRoll but was $this", this is TurnResult.AwaitingRoll)
        return this as TurnResult.AwaitingRoll
    }

    // ------------------------------------------------------------------
    // Exit turns — movement
    // ------------------------------------------------------------------

    @Test
    fun `threshold success moves the party and commits exactly one audit row`() = runBlocking {
        val store = seededStore(
            exitRow = exit(
                ruleType = RuleType.THRESHOLD,
                statUsed = StatType.STRENGTH,
                targetValue = 8,
                damageFormula = DamageFormulas.FIXED_1D6,
                onFailBehavior = OnFailBehaviors.DAMAGE,
            ),
        )
        val orchestrator = orchestrator(store, FakeDiceRoller())

        // The exit rule has a real target: the turn stops for the player's 2d6.
        val awaiting = orchestrator.runTurn(input()).asAwaitingRoll()
        assertEquals(1L, awaiting.challengeId)
        assertEquals("Arjun", awaiting.heroName)
        assertEquals("strength", awaiting.statLabel)
        assertEquals(3, awaiting.statValue)
        assertEquals(8, awaiting.targetValue)
        assertEquals(RollStage.EXIT, awaiting.stage)
        assertTrue("nothing commits while a roll is pending", store.history.isEmpty())

        // The player rolls 5 + 4 = 9, + STR 3 = 12 ≥ 8 → success, no damage roll.
        val result = orchestrator.resolveRoll(awaiting.challengeId, listOf(5, 4))

        val spoken = result.asSpoken()
        assertEquals(TurnVerdict.MOVED, spoken.verdict)
        assertEquals(NODE_GROVE, spoken.movedToNodeId)
        assertEquals(1, spoken.turnNumber)
        assertEquals(10, spoken.hpAfter)
        assertEquals(narrationText, spoken.narration)
        assertArrayEquals(ttsAudioBytes, spoken.audio)
        assertEquals("2d6=5+4 + strength 3 = 12 vs 8 → success.", spoken.diceRollSummary)

        // Session playhead advanced; one history row with everything attached.
        assertEquals(NODE_GROVE, store.sessions.getValue(SESSION).currentNodeId)
        assertEquals(1, store.history.size)
        val row = store.history.single()
        assertEquals(EXIT_101, row.matchedExitId)
        assertEquals(narrationText, row.dmNarration)
        assertEquals("I take the deer trail", row.playerAction)
        assertTrue(row.stateDeltaJson.contains("\"movedToNodeId\":$NODE_GROVE"))

        // Treasure on the arrived-at node was picked up exactly once.
        assertEquals(setOf(TREASURE_55), store.getOwnedTreasureIds(SESSION, PLAYER))

        // Full Sarvam pipeline ran: STT → prism → narration → TTS.
        assertEquals(
            listOf(
                SarvamConfig.PATH_SPEECH_TO_TEXT,
                SarvamConfig.PATH_SYSTEM_ONE,
                SarvamConfig.PATH_CHAT_COMPLETIONS,
                SarvamConfig.PATH_TEXT_TO_SPEECH,
            ),
            requestPaths,
        )
    }

    @Test
    fun `narration is always voiced by the pinned narrator speaker`() = runBlocking {
        orchestrator(seededStore(), FakeDiceRoller()).runTurn(input())

        val ttsBody = requireNotNull(lastTtsBody) { "no text-to-speech request was made" }
        assertTrue(
            "TTS must pin the narrator persona, got: $ttsBody",
            ttsBody.contains("\"speaker\":\"${SarvamConfig.NARRATOR_SPEAKER}\""),
        )
    }

    @Test
    fun `narration is synthesized at the slow epic pace with expressiveness`() = runBlocking {
        orchestrator(seededStore(), FakeDiceRoller()).runTurn(input())

        val ttsBody = requireNotNull(lastTtsBody) { "no text-to-speech request was made" }
        assertTrue(
            "TTS must slow the read (pace ${SarvamConfig.NARRATION_PACE}), got: $ttsBody",
            ttsBody.contains("\"pace\":${SarvamConfig.NARRATION_PACE}"),
        )
        assertTrue(
            "TTS must carry the expressiveness dial (temperature ${SarvamConfig.NARRATION_TTS_TEMPERATURE}), got: $ttsBody",
            ttsBody.contains("\"temperature\":${SarvamConfig.NARRATION_TTS_TEMPERATURE}"),
        )
    }

    @Test
    fun `moved turn brief is grounded in the destination and its exits`() = runBlocking {
        val store = seededStore(
            exitRow = exit(
                ruleType = RuleType.THRESHOLD,
                statUsed = StatType.STRENGTH,
                targetValue = 8,
            ),
        )
        // The destination node carries its own exits — exactly what the UI
        // shows the table once the playhead advances.
        store.exitsByNode[NODE_GROVE] = mutableListOf(exit(id = EXIT_201, nodeId = NODE_GROVE))

        val orchestrator = orchestrator(store, FakeDiceRoller())
        val awaiting = orchestrator.runTurn(input()).asAwaitingRoll()
        orchestrator.resolveRoll(awaiting.challengeId, listOf(5, 4)) // 12 ≥ 8 → moved

        val brief = requireNotNull(lastChatBody) { "no narration request was made" }
        assertTrue("brief must name the destination: $brief", brief.contains("arrived at: Grove"))
        assertTrue("brief must list the destination exits: $brief", brief.contains("Exit 201"))
        assertTrue("brief must instruct closing-line grounding: $brief", brief.contains("closing line must lead"))
        assertTrue("brief must not fall back to open-ended prose: $brief", !brief.contains("Narrate what happens next."))
    }

    @Test
    fun `held turn brief stays with the current scene`() = runBlocking {
        val store = seededStore(
            exitRow = exit(
                ruleType = RuleType.THRESHOLD,
                statUsed = StatType.STRENGTH,
                targetValue = 8,
            ),
        )

        val orchestrator = orchestrator(store, FakeDiceRoller())
        val awaiting = orchestrator.runTurn(input()).asAwaitingRoll()
        // 1 + 1 = 2, + STR 3 = 5 < 8 → BLOCK → the party is held, playhead stays.
        orchestrator.resolveRoll(awaiting.challengeId, listOf(1, 1))

        val brief = requireNotNull(lastChatBody) { "no narration request was made" }
        assertTrue("held turns narrate the current scene: $brief", brief.contains("Narrate what happens next."))
        assertTrue("held turns must not promise an arrival: $brief", !brief.contains("arrived at"))
    }

    @Test
    fun `narration system prompt is loaded from the markdown template with the language filled in`() = runBlocking {
        val prompts = PromptSource { name ->
            assertEquals("only the narration template is requested on the turn path", "narration-system", name)
            "TUNED NARRATOR PROMPT for {language}"
        }

        orchestrator(seededStore(), FakeDiceRoller(), prompts).runTurn(input())

        val chatBody = requireNotNull(lastChatBody) { "no narration request was made" }
        assertTrue(
            "narration system prompt must come from the markdown template with the session language substituted: $chatBody",
            chatBody.contains("TUNED NARRATOR PROMPT for en-IN"),
        )
    }

    @Test
    fun `active dm style notes are appended after the narration template`() = runBlocking {
        orchestrator(
            store = seededStore(),
            roller = FakeDiceRoller(),
            prompts = PromptSource { "TUNED NARRATOR PROMPT for {language}" },
            styleNotes = { "Speak with a trickster's grin." },
        ).runTurn(input())

        val chatBody = requireNotNull(lastChatBody) { "no narration request was made" }
        assertTrue(
            "the base template must still lead: $chatBody",
            chatBody.contains("TUNED NARRATOR PROMPT for en-IN"),
        )
        assertTrue(
            "the active profile's notes must ride along: $chatBody",
            chatBody.contains("Speak with a trickster's grin."),
        )
        assertTrue(
            "style notes must come after the template so guardrails stay first: $chatBody",
            chatBody.indexOf("Speak with a trickster's grin.") >
                chatBody.indexOf("TUNED NARRATOR PROMPT"),
        )
    }

    @Test
    fun `blank style notes leave the narration prompt untouched`() = runBlocking {
        orchestrator(
            store = seededStore(),
            roller = FakeDiceRoller(),
            prompts = PromptSource { "TUNED NARRATOR PROMPT for {language}" },
            styleNotes = { "   " },
        ).runTurn(input())

        val chatBody = requireNotNull(lastChatBody) { "no narration request was made" }
        assertFalse(
            "a blank profile must not season the prompt: $chatBody",
            chatBody.contains("DM STYLE NOTES"),
        )
    }

    @Test
    fun `block failure holds the party and keeps the playhead`() = runBlocking {
        val store = seededStore(
            exitRow = exit(
                ruleType = RuleType.THRESHOLD,
                statUsed = StatType.STRENGTH,
                targetValue = 8,
                // null behavior → BLOCK
            ),
        )
        val orchestrator = orchestrator(store, FakeDiceRoller())
        val awaiting = orchestrator.runTurn(input()).asAwaitingRoll()
        // 1 + 1 = 2, + STR 3 = 5 < 8 → failure, BLOCK, no damage roll.
        val result = orchestrator.resolveRoll(awaiting.challengeId, listOf(1, 1))

        val spoken = result.asSpoken()
        assertEquals(TurnVerdict.HELD, spoken.verdict)
        assertNull(spoken.movedToNodeId)
        assertEquals(10, spoken.hpAfter)
        assertTrue(spoken.diceRollSummary!!.contains("BLOCK"))

        // Playhead untouched, but the turn is still audited.
        assertEquals(NODE_SHRINE, store.sessions.getValue(SESSION).currentNodeId)
        assertEquals(1, store.history.size)
        assertEquals(EXIT_101, store.history.single().matchedExitId)
        assertTrue("no treasure while nobody moved", store.getOwnedTreasureIds(SESSION, PLAYER).isEmpty())
    }

    @Test
    fun `damage failure proceeds and applies the hp delta`() = runBlocking {
        val store = seededStore(
            exitRow = exit(
                ruleType = RuleType.THRESHOLD,
                statUsed = StatType.STRENGTH,
                targetValue = 8,
                damageFormula = DamageFormulas.FIXED_1D6,
                onFailBehavior = OnFailBehaviors.DAMAGE,
            ),
        )
        val orchestrator = orchestrator(store, FakeDiceRoller(4)) // app-side damage die only
        val awaiting = orchestrator.runTurn(input()).asAwaitingRoll()
        // Player: 2 + 2 = 4, + STR 3 = 7 < 8 → failure with DAMAGE; damage d6 = 4.
        val result = orchestrator.resolveRoll(awaiting.challengeId, listOf(2, 2))

        val spoken = result.asSpoken()
        assertEquals(TurnVerdict.MOVED, spoken.verdict) // DAMAGE still proceeds
        assertEquals(6, spoken.hpAfter)
        assertEquals(6, store.characters.getValue(SESSION).getValue(PLAYER).hp)

        val delta = store.appliedDeltas.single()
        assertEquals(6, delta.newStateHp)
        assertTrue(delta.stateDeltaJson.contains("\"hpDelta\":-4"))
    }

    @Test
    fun `zero hp hero is down and holds position`() = runBlocking {
        val store = seededStore(
            hero = hero(hp = 3),
            exitRow = exit(
                ruleType = RuleType.THRESHOLD,
                statUsed = StatType.STRENGTH,
                targetValue = 8,
                damageFormula = DamageFormulas.FIXED_1D6,
                onFailBehavior = OnFailBehaviors.DAMAGE,
            ),
        )
        val orchestrator = orchestrator(store, FakeDiceRoller(6)) // app-side damage die only
        val awaiting = orchestrator.runTurn(input()).asAwaitingRoll()
        // Player: 1 + 1 = 2, + STR 3 = 5 < 8 → failure; damage roll 6 vs 3 HP → down at 0.
        val result = orchestrator.resolveRoll(awaiting.challengeId, listOf(1, 1))

        val spoken = result.asSpoken()
        assertEquals(TurnVerdict.HELD, spoken.verdict)
        assertNull(spoken.movedToNodeId)
        assertEquals(0, spoken.hpAfter)

        val character = store.characters.getValue(SESSION).getValue(PLAYER)
        assertEquals(0, character.hp)
        assertEquals(false, character.isAlive)
        assertEquals(true, store.appliedDeltas.single().heroDied)
        assertEquals(NODE_SHRINE, store.sessions.getValue(SESSION).currentNodeId)
    }

    @Test
    fun `closest to damage equals the miss distance`() = runBlocking {
        val store = seededStore(
            hero = hero(strength = 5),
            exitRow = exit(
                ruleType = RuleType.CLOSEST_TO,
                statUsed = StatType.STRENGTH,
                targetValue = 10,
                damageFormula = DamageFormulas.DIFF_FROM_TARGET,
                onFailBehavior = OnFailBehaviors.DAMAGE,
            ),
        )
        val orchestrator = orchestrator(store, FakeDiceRoller()) // DIFF_FROM_TARGET computes, never rolls
        val awaiting = orchestrator.runTurn(input()).asAwaitingRoll()
        // Player: 3 + 1 = 4, + STR 5 = 9 → off by 1 → 1 damage, proceeds.
        val result = orchestrator.resolveRoll(awaiting.challengeId, listOf(3, 1))

        val spoken = result.asSpoken()
        assertEquals(TurnVerdict.MOVED, spoken.verdict)
        assertEquals(9, spoken.hpAfter)
        assertTrue(spoken.diceRollSummary!!.contains("off by 1"))
    }

    @Test
    fun `countdown rule tracks progress until attempts required`() = runBlocking {
        val store = seededStore(
            hero = hero(wisdom = 4),
            exitRow = exit(
                ruleType = RuleType.COUNTDOWN_THRESHOLD,
                statUsed = StatType.WISDOM,
                // The 2d6 floor is 2, so the DC must sit above WIS 4 + 2 to be missable.
                targetValue = 9,
                attemptsRequired = 2,
                onFailBehavior = OnFailBehaviors.BLOCK,
            ),
        )
        val orchestrator = orchestrator(store, FakeDiceRoller()) // BLOCK behaviour: no damage dice
        val progressKey = Triple(SESSION, TurnEntityTypes.NODE_EXIT, EXIT_101)

        // Turn 1: 1 + 1 = 2, + WIS 4 = 6 < 9 → fail, progress stays 0.
        val firstAwait = orchestrator.runTurn(input()).asAwaitingRoll()
        val first = orchestrator.resolveRoll(firstAwait.challengeId, listOf(1, 1)).asSpoken()
        assertEquals(TurnVerdict.HELD, first.verdict)
        assertEquals(0, store.entityStates.getValue(progressKey).progressCount)
        assertEquals(TurnEntityStates.OPEN, store.entityStates.getValue(progressKey).state)

        // Turn 2: 3 + 2 = 5, + WIS 4 = 9 ≥ 9 → pass, progress 1/2 → still held.
        val secondAwait = orchestrator.runTurn(input()).asAwaitingRoll()
        val second = orchestrator.resolveRoll(secondAwait.challengeId, listOf(3, 2)).asSpoken()
        assertEquals(TurnVerdict.HELD, second.verdict)
        assertEquals(1, store.entityStates.getValue(progressKey).progressCount)
        assertEquals(NODE_SHRINE, store.sessions.getValue(SESSION).currentNodeId)

        // Turn 3: 3 + 3 = 6, + WIS 4 = 10 ≥ 9 → progress 2/2 → cleared, move.
        val thirdAwait = orchestrator.runTurn(input()).asAwaitingRoll()
        val third = orchestrator.resolveRoll(thirdAwait.challengeId, listOf(3, 3)).asSpoken()
        assertEquals(TurnVerdict.MOVED, third.verdict)
        assertEquals(NODE_GROVE, store.sessions.getValue(SESSION).currentNodeId)
        assertEquals(2, store.entityStates.getValue(progressKey).progressCount)
        assertEquals(TurnEntityStates.CLEARED, store.entityStates.getValue(progressKey).state)

        assertEquals(listOf(1, 2, 3), store.history.map { it.turnNumber })
    }

    @Test
    fun `pathway rule gates even when the exit is free`() = runBlocking {
        val store = seededStore(
            exitRow = exit(ruleType = RuleType.NONE), // free exit…
            pathwayRow = pathway( // …but the pathway is a THRESHOLD gate
                ruleType = RuleType.THRESHOLD,
                statUsed = StatType.STRENGTH,
                targetValue = 9,
                onFailBehavior = OnFailBehaviors.BLOCK,
            ),
        )
        val orchestrator = orchestrator(store, FakeDiceRoller())
        // Exit is free (no roll); the pathway rule queues a PATHWAY-stage challenge.
        val awaiting = orchestrator.runTurn(input()).asAwaitingRoll()
        assertEquals(RollStage.PATHWAY, awaiting.stage)
        assertEquals(9, awaiting.targetValue)

        // Player: 2 + 2 = 4, + STR 3 = 7 < 9 → BLOCK.
        val result = orchestrator.resolveRoll(awaiting.challengeId, listOf(2, 2))

        val spoken = result.asSpoken()
        assertEquals(TurnVerdict.HELD, spoken.verdict)
        assertNull(spoken.movedToNodeId)
        assertTrue(spoken.diceRollSummary!!.contains("failure (BLOCK"))

        // The pathway rule wrote its own entity-state row.
        val pathwayState = store.entityStates[Triple(SESSION, TurnEntityTypes.PATHWAY, PATHWAY_1001)]
        assertEquals(TurnEntityStates.OPEN, pathwayState?.state)
        assertEquals(NODE_SHRINE, store.sessions.getValue(SESSION).currentNodeId)
    }

    @Test
    fun `cleared exit marks its obstacle cleared`() = runBlocking {
        val store = seededStore(
            exitRow = exit(
                ruleType = RuleType.THRESHOLD,
                statUsed = StatType.STRENGTH,
                targetValue = 8,
                obstacleId = OBSTACLE_9,
                onFailBehavior = OnFailBehaviors.DAMAGE,
                damageFormula = DamageFormulas.FIXED_1D6,
            ),
        )
        val orchestrator = orchestrator(store, FakeDiceRoller())
        val awaiting = orchestrator.runTurn(input()).asAwaitingRoll()
        // 4 + 3 = 7, + STR 3 = 10 ≥ 8 → pass, no damage.
        val result = orchestrator.resolveRoll(awaiting.challengeId, listOf(4, 3))

        assertEquals(TurnVerdict.MOVED, result.asSpoken().verdict)
        val obstacleState = store.entityStates[Triple(SESSION, TurnEntityTypes.OBSTACLE, OBSTACLE_9)]
        assertEquals(TurnEntityStates.CLEARED, obstacleState?.state)
    }

    // ------------------------------------------------------------------
    // Player-roll lifecycle — pending challenges, expiry, discard, chaining
    // ------------------------------------------------------------------

    @Test
    fun `resolving an unknown challenge reprompts and writes nothing`() = runBlocking {
        val store = seededStore(
            exitRow = exit(
                ruleType = RuleType.THRESHOLD,
                statUsed = StatType.STRENGTH,
                targetValue = 8,
            ),
        )
        val orchestrator = orchestrator(store, FakeDiceRoller())
        val awaiting = orchestrator.runTurn(input()).asAwaitingRoll()

        // The challenge id is gone (expired, already resolved, or invented).
        val result = orchestrator.resolveRoll(awaiting.challengeId + 999, listOf(3, 3))

        val reprompt = result as TurnResult.Reprompt
        assertTrue("expected an expiry re-prompt, got: ${reprompt.message}", reprompt.message.contains("expired"))
        assertTrue("nothing may commit for an unknown challenge", store.history.isEmpty())
        assertTrue(store.appliedDeltas.isEmpty())
        assertEquals(NODE_SHRINE, store.sessions.getValue(SESSION).currentNodeId)
        assertEquals(
            "only STT + prism may run — no narration for a dead challenge",
            listOf(SarvamConfig.PATH_SPEECH_TO_TEXT, SarvamConfig.PATH_SYSTEM_ONE),
            requestPaths,
        )
    }

    @Test
    fun `discardRoll expires the pending challenge`() = runBlocking {
        val store = seededStore(
            exitRow = exit(
                ruleType = RuleType.THRESHOLD,
                statUsed = StatType.STRENGTH,
                targetValue = 8,
            ),
        )
        val orchestrator = orchestrator(store, FakeDiceRoller())
        val awaiting = orchestrator.runTurn(input()).asAwaitingRoll()

        // The table re-spoke instead of rolling: the pending check is dropped.
        orchestrator.discardRoll(awaiting.challengeId)
        val result = orchestrator.resolveRoll(awaiting.challengeId, listOf(5, 4))

        assertTrue(result is TurnResult.Reprompt)
        assertTrue(store.history.isEmpty())
        assertEquals(NODE_SHRINE, store.sessions.getValue(SESSION).currentNodeId)
    }

    @Test
    fun `a passed exit roll chains into the pathway roll`() = runBlocking {
        val store = seededStore(
            exitRow = exit(
                ruleType = RuleType.THRESHOLD,
                statUsed = StatType.STRENGTH,
                targetValue = 8,
                damageFormula = DamageFormulas.FIXED_1D6,
                onFailBehavior = OnFailBehaviors.DAMAGE,
            ),
            pathwayRow = pathway(
                ruleType = RuleType.THRESHOLD,
                statUsed = StatType.WISDOM,
                targetValue = 9,
                onFailBehavior = OnFailBehaviors.BLOCK,
            ),
        )
        val orchestrator = orchestrator(store, FakeDiceRoller())

        // Exit stage: 5 + 4 = 9, + STR 3 = 12 ≥ 8 → passed.
        val exitAwait = orchestrator.runTurn(input()).asAwaitingRoll()
        assertEquals(RollStage.EXIT, exitAwait.stage)
        val pathwayAwait = orchestrator.resolveRoll(exitAwait.challengeId, listOf(5, 4)).asAwaitingRoll()

        // The pathway queues its own challenge — WISDOM this time, target 9.
        assertEquals(RollStage.PATHWAY, pathwayAwait.stage)
        assertEquals("wisdom", pathwayAwait.statLabel)
        assertEquals(4, pathwayAwait.statValue)
        assertEquals(9, pathwayAwait.targetValue)
        assertTrue("still nothing committed while the pathway roll is pending", store.history.isEmpty())

        // Pathway stage: 2 + 2 = 4, + WIS 4 = 8 < 9 → BLOCK → held, no move.
        val result = orchestrator.resolveRoll(pathwayAwait.challengeId, listOf(2, 2))

        val spoken = result.asSpoken()
        assertEquals(TurnVerdict.HELD, spoken.verdict)
        assertNull(spoken.movedToNodeId)
        assertEquals(NODE_SHRINE, store.sessions.getValue(SESSION).currentNodeId)
        assertEquals(1, store.history.size)
        // Both rule outcomes surface in the summary, in order.
        assertTrue(spoken.diceRollSummary!!.contains("2d6=5+4 + strength 3 = 12 vs 8"))
        assertTrue(spoken.diceRollSummary!!.contains("2d6=2+2 + wisdom 4 = 8 vs 9"))
    }

    // ------------------------------------------------------------------
    // CUSTOM_INVESTIGATE turns
    // ------------------------------------------------------------------

    @Test
    fun `custom investigate is a narration only turn`() = runBlocking {
        prismProbabilities = mapOf(
            SarvamConfig.CUSTOM_INVESTIGATE_EXIT_ID to 0.9,
            EXIT_101.toString() to 0.1,
        )
        val store = seededStore()
        val roller = FakeDiceRoller() // nothing may be rolled
        val result = orchestrator(store, roller).runTurn(input())

        val spoken = result.asSpoken()
        assertEquals(TurnVerdict.INVESTIGATED, spoken.verdict)
        assertNull(spoken.movedToNodeId)
        assertNull(spoken.diceRollSummary)
        assertEquals(10, spoken.hpAfter)
        assertTrue("no dice for investigate turns", roller.requestedSides.isEmpty())

        // No movement, no entity writes, but still exactly one audit row.
        assertEquals(NODE_SHRINE, store.sessions.getValue(SESSION).currentNodeId)
        assertEquals(1, store.history.size)
        val row = store.history.single()
        assertNull(row.matchedExitId)
        assertNull(row.diceRollSummary)
        assertTrue(row.stateDeltaJson.contains("investigated"))
        assertTrue(store.entityStates.isEmpty())
        assertTrue(store.getOwnedTreasureIds(SESSION, PLAYER).isEmpty())
    }

    // ------------------------------------------------------------------
    // Re-prompt paths — zero writes, minimal API spend
    // ------------------------------------------------------------------

    @Test
    fun `no answer reprompts without any write`() = runBlocking {
        prismProbabilities = emptyMap() // prism returns no usable answer
        val store = seededStore()
        val result = orchestrator(store, FakeDiceRoller()).runTurn(input())

        assertTrue(result is TurnResult.Reprompt)
        assertTrue(store.appliedDeltas.isEmpty())
        assertTrue(store.history.isEmpty())
        assertEquals(NODE_SHRINE, store.sessions.getValue(SESSION).currentNodeId)
    }

    @Test
    fun `empty transcript reprompts before routing`() = runBlocking {
        sttTranscript = "   "
        val store = seededStore()
        val result = orchestrator(store, FakeDiceRoller()).runTurn(input())

        assertTrue(result is TurnResult.Reprompt)
        assertEquals(
            "STT must run but prism must not",
            listOf(SarvamConfig.PATH_SPEECH_TO_TEXT),
            requestPaths,
        )
        assertTrue(store.history.isEmpty())
    }

    @Test
    fun `missing session reprompts without any api call`() = runBlocking {
        val store = FakeTurnStore()
        val result = orchestrator(store, FakeDiceRoller()).runTurn(input())

        assertTrue(result is TurnResult.Reprompt)
        assertTrue("no API call may be spent on an unknown session", requestPaths.isEmpty())
    }

    @Test
    fun `inactive session reprompts`() = runBlocking {
        val store = seededStore(status = SessionStatus.ABANDONED)
        val result = orchestrator(store, FakeDiceRoller()).runTurn(input())

        assertTrue(result is TurnResult.Reprompt)
        assertTrue(requestPaths.isEmpty())
    }

    // ------------------------------------------------------------------
    // Multi-turn + failure semantics
    // ------------------------------------------------------------------

    @Test
    fun `turn numbers increment across consecutive turns`() = runBlocking {
        val store = seededStore(
            exitRow = exit(
                ruleType = RuleType.THRESHOLD,
                statUsed = StatType.STRENGTH,
                targetValue = 8,
                damageFormula = DamageFormulas.FIXED_1D6,
                onFailBehavior = OnFailBehaviors.DAMAGE,
            ),
            pathwayRow = pathway(toNodeId = NODE_GROVE),
        )
        // Second hop: shrine → grove → river.
        store.nodes[NODE_RIVER] = node(NODE_RIVER, "River")
        store.exitsByNode[NODE_GROVE] = mutableListOf(
            exit(
                id = EXIT_201,
                nodeId = NODE_GROVE,
                ruleType = RuleType.THRESHOLD,
                statUsed = StatType.STRENGTH,
                targetValue = 6,
                damageFormula = DamageFormulas.FIXED_1D6,
                onFailBehavior = OnFailBehaviors.DAMAGE,
            ),
        )
        store.pathwaysByExit[EXIT_201] = pathway(
            id = PATHWAY_1002,
            exitId = EXIT_201,
            fromNodeId = NODE_GROVE,
            toNodeId = NODE_RIVER,
        )

        val orchestrator = orchestrator(store, FakeDiceRoller()) // both checks pass: no damage dice

        // Turn 1: 5 + 4 = 9, + STR 3 = 12 ≥ 8 → move to grove.
        prismProbabilities = mapOf(EXIT_101.toString() to 0.9, SarvamConfig.CUSTOM_INVESTIGATE_EXIT_ID to 0.1)
        val firstAwait = orchestrator.runTurn(input()).asAwaitingRoll()
        assertEquals(RollStage.EXIT, firstAwait.stage)
        val first = orchestrator.resolveRoll(firstAwait.challengeId, listOf(5, 4)).asSpoken()
        assertEquals(NODE_GROVE, first.movedToNodeId)
        assertEquals(1, first.turnNumber)

        // Turn 2: 4 + 3 = 7, + STR 3 = 10 ≥ 6 → move to river.
        prismProbabilities = mapOf(EXIT_201.toString() to 0.9, SarvamConfig.CUSTOM_INVESTIGATE_EXIT_ID to 0.1)
        val secondAwait = orchestrator.runTurn(input()).asAwaitingRoll()
        val second = orchestrator.resolveRoll(secondAwait.challengeId, listOf(4, 3)).asSpoken()
        assertEquals(NODE_RIVER, second.movedToNodeId)
        assertEquals(2, second.turnNumber)

        assertEquals(listOf(1, 2), store.history.map { it.turnNumber })
        assertEquals(NODE_RIVER, store.sessions.getValue(SESSION).currentNodeId)
    }

    @Test
    fun `tts failure still commits the turn with null audio`() = runBlocking {
        ttsStatus = HttpStatusCode.InternalServerError // 5xx → ServerException
        val store = seededStore(
            exitRow = exit(
                ruleType = RuleType.THRESHOLD,
                statUsed = StatType.STRENGTH,
                targetValue = 8,
            ),
        )
        val orchestrator = orchestrator(store, FakeDiceRoller())
        val awaiting = orchestrator.runTurn(input()).asAwaitingRoll()
        // 5 + 4 = 9, + STR 3 = 12 ≥ 8 → moved; the TTS hop then fails (5xx).
        val result = orchestrator.resolveRoll(awaiting.challengeId, listOf(5, 4))

        val spoken = result.asSpoken()
        assertEquals(TurnVerdict.MOVED, spoken.verdict)
        assertNull("audio is retriable, the turn is not lost", spoken.audio)
        assertEquals(narrationText, spoken.narration)
        assertEquals(1, store.history.size) // committed despite TTS failure
        assertEquals(NODE_GROVE, store.sessions.getValue(SESSION).currentNodeId)
    }

    @Test
    fun `api failure before commit returns failed and writes nothing`() = runBlocking {
        sttStatus = HttpStatusCode.Forbidden // 4xx → SarvamException before any write
        val store = seededStore()
        val result = orchestrator(store, FakeDiceRoller()).runTurn(input())

        assertTrue(result is TurnResult.Failed)
        val failed = result as TurnResult.Failed
        assertTrue(failed.cause is SarvamException)
        assertTrue(store.appliedDeltas.isEmpty())
        assertTrue(store.history.isEmpty())
        assertEquals(NODE_SHRINE, store.sessions.getValue(SESSION).currentNodeId)
    }
}
