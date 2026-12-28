package com.jt.dnd.game.turn

import android.util.Log
import com.jt.dnd.data.local.entity.NodeExit
import com.jt.dnd.data.local.entity.Pathway
import com.jt.dnd.data.local.entity.Session
import com.jt.dnd.data.local.entity.SessionEntityState
import com.jt.dnd.data.local.entity.SessionPlayerCharacter
import com.jt.dnd.data.local.entity.StoryNode
import com.jt.dnd.data.remote.SarvamApiClient
import com.jt.dnd.data.remote.SarvamConfig
import com.jt.dnd.data.remote.SarvamException
import com.jt.dnd.data.remote.SarvamHttpClientFactory
import com.jt.dnd.data.remote.dto.ChatMessage
import com.jt.dnd.data.remote.dto.PrismRoutingResult
import com.jt.dnd.game.engine.DiceRuleEngine
import com.jt.dnd.game.engine.RuleAttempt
import com.jt.dnd.game.engine.RuleOutcome
import com.jt.dnd.game.prompts.PromptSource
import com.jt.dnd.model.RuleType
import com.jt.dnd.model.SessionStatus
import com.jt.dnd.model.StatType
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * The turn orchestrator: one push-to-talk utterance in, one committed turn out.
 *
 * Flow per turn:
 *  1. STT (saaras:v4) transcribes the utterance.
 *  2. sarvam-prism routes it to a real blueprint exit or CUSTOM_INVESTIGATE.
 *  3. A real rule (exit, then — only if the exit cleared — the linked
 *     pathway's rule) stops the turn as [TurnResult.AwaitingRoll]: the player
 *     rolls two genuine d6 and [resolveRoll] evaluates them. No dice math is
 *     invented — Kotlin only ever judges the dice the table rolled.
 *  4. HP deltas, entity states, playhead advance, treasure pickups and the
 *     `turn_history` audit row commit in ONE [TurnStore.applyTurn] transaction.
 *  5. sarvam-105b-conversations narrates the outcome; bulbul:v4-flash voices it.
 *
 * The LLM never calculates: dice, HP and pass/fail are decided before the
 * narration prompt is built, and the narration model only describes them.
 */
class TurnOrchestrator(
    private val api: SarvamApiClient,
    private val store: TurnStore,
    private val engine: DiceRuleEngine,
    private val prompts: PromptSource,
    /**
     * The table's active DM voice: free-form style notes from the DM style
     * profile store (see `com.jt.dnd.ui.dmprofile`), appended to the
     * narration system prompt *after* the base template so the guardrails
     * can never be deleted by a profile. Blank by default — no seasoning.
     */
    private val styleNotes: () -> String = { "" },
    private val json: Json = SarvamHttpClientFactory.json,
) {

    /**
     * Roll challenges awaiting the player's genuine dice, keyed by challenge
     * id. In-memory only: a challenge dies with the process (or
     * [discardRoll]); nothing is committed to the DB while a roll is pending.
     */
    private val pendingRolls = ConcurrentHashMap<Long, PendingRoll>()

    private val nextChallengeId = AtomicLong(1)

    /**
     * Run one full turn. [TurnResult.Failed] is only possible before the turn
     * transaction commits — after that the caller always receives [TurnResult.Spoken]
     * (or an [TurnResult.AwaitingRoll] when a genuine player roll is needed).
     */
    suspend fun runTurn(input: TurnInput): TurnResult = try {
        runTurnInternal(input)
    } catch (e: SarvamException) {
        // Full cause goes to logcat — the diegetic message on the card is for
        // the player, this is for whoever has to diagnose a failed turn.
        Log.e(TAG, "Turn failed before commit: ${e::class.java.simpleName}: ${e.message}", e)
        TurnResult.Failed(message = diegeticFailure(e), cause = e)
    }

    /**
     * Resolve a pending roll challenge with the player's genuine dice values.
     * The engine judges the dice as rolled — it never re-rolls. Same failure
     * contract as [runTurn]: [TurnResult.Failed] only before the commit.
     */
    suspend fun resolveRoll(challengeId: Long, dice: List<Int>): TurnResult = try {
        resolveRollInternal(challengeId, dice)
    } catch (e: SarvamException) {
        Log.e(TAG, "Roll resolution failed before commit: ${e::class.java.simpleName}: ${e.message}", e)
        TurnResult.Failed(message = diegeticFailure(e), cause = e)
    }

    /** Drop a pending roll challenge (e.g. the table re-spoke instead of rolling). */
    fun discardRoll(challengeId: Long) {
        pendingRolls.remove(challengeId)
    }

    /**
     * Everything needed to finish one committed turn once every dice has been
     * resolved. Lives in memory only — a pending turn commits exactly once,
     * in [commitExitTurn], after the last roll lands.
     */
    private data class PendingRoll(
        val input: TurnInput,
        val session: Session,
        val scene: StoryNode,
        val character: SessionPlayerCharacter,
        val exit: NodeExit,
        val transcript: String,
        val exitAttempt: RuleAttempt,
        val exitOutcome: RuleOutcome?,
        val pathway: Pathway?,
        val pathwayAttempt: RuleAttempt?,
    )

    // ------------------------------------------------------------------
    // Turn pipeline
    // ------------------------------------------------------------------

    private suspend fun runTurnInternal(input: TurnInput): TurnResult {
        // Local preconditions first — fail before spending any API call.
        val session = store.getSession(input.sessionId)
            ?: return TurnResult.Reprompt("No such session at this table.")
        if (session.status != SessionStatus.ACTIVE) {
            return TurnResult.Reprompt("That session is ${session.status.name.lowercase()} — start a new one.")
        }
        val sceneNodeId = session.currentNodeId
            ?: return TurnResult.Reprompt("The story hasn't started for this session yet.")
        val scene = store.getNode(sceneNodeId)
            ?: return TurnResult.Reprompt("The scene file is missing — regenerate the story.")
        val exits = store.getExitsForNode(sceneNodeId)
        if (exits.isEmpty()) {
            return TurnResult.Reprompt("There's no way out of this scene yet — the DM is still writing it.")
        }
        val character = store.getCharacter(input.sessionId, input.playerId)
            ?: return TurnResult.Reprompt("That player has no hero in this session yet.")

        // 1. Speech → text. The D6 text-input fallback supplies the
        // transcript up front and skips the STT hop entirely.
        val transcript = if (input.prefilledTranscript != null) {
            input.prefilledTranscript.trim()
        } else {
            if (input.audioBytes.isEmpty()) {
                return TurnResult.Reprompt("No audio was captured — hold the card and speak, or type your action.")
            }
            val stt = api.transcribe(
                audioBytes = input.audioBytes,
                mode = input.sttMode,
                languageCode = session.languageCode,
                keyTerms = keyTermsFor(scene, exits),
            )
            stt.transcript.trim()
        }
        if (transcript.isEmpty()) {
            return TurnResult.Reprompt(
                if (input.prefilledTranscript != null) {
                    "The typed message was empty — say what your hero does or says."
                } else {
                    "I didn't catch that. Lean in and say it again."
                },
            )
        }

        // 2. prism routes the utterance to a real exit (or CUSTOM_INVESTIGATE).
        val routing = api.routeIntent(
            stateJson = buildGameStateJson(scene, session, exits, character),
            question = "The player said: \"$transcript\". Which option best matches what they intend to do?",
            realExitIds = exits.map { it.id.toString() },
            exitDescriptions = exits.associate { it.id.toString() to describeExit(it) },
        )

        return when (routing) {
            PrismRoutingResult.NoAnswer ->
                TurnResult.Reprompt("The party couldn't tell what you meant. Ask the player to name a direction.")

            PrismRoutingResult.Investigate ->
                investigateTurn(input, session, scene, character, transcript)

            is PrismRoutingResult.Exit ->
                exitTurn(input, session, scene, character, exits, routing.exitId, transcript)
        }
    }

    // ------------------------------------------------------------------
    // Exit turns
    // ------------------------------------------------------------------

    private suspend fun exitTurn(
        input: TurnInput,
        session: Session,
        scene: StoryNode,
        character: SessionPlayerCharacter,
        exits: List<NodeExit>,
        routedExitId: String,
        transcript: String,
    ): TurnResult {
        val exit = exits.firstOrNull { it.id.toString() == routedExitId }
            ?: return TurnResult.Reprompt("That exit no longer exists — ask the player again.")

        // 3. Kotlin owns the dice — but the player rolls them. A real exit rule
        // stops the turn here as AwaitingRoll; nothing commits until resolveRoll.
        val attempt = exitAttempt(input.sessionId, character, exit)
        val pending = PendingRoll(
            input = input,
            session = session,
            scene = scene,
            character = character,
            exit = exit,
            transcript = transcript,
            exitAttempt = attempt,
            exitOutcome = null,
            pathway = null,
            pathwayAttempt = null,
        )
        if (needsPlayerRoll(attempt)) {
            val challengeId = nextChallengeId.getAndIncrement()
            pendingRolls[challengeId] = pending
            return TurnResult.AwaitingRoll(
                challengeId = challengeId,
                heroName = character.heroName,
                statLabel = statLabel(exit.statUsed),
                statValue = statValue(character, exit.statUsed),
                targetValue = requireNotNull(attempt.targetValue),
                stage = RollStage.EXIT,
            )
        }
        // No rule, or a malformed one (null target): resolved inline — NONE is
        // free passage, malformed auto-passes; the roller is never touched.
        return afterExitOutcome(pending, engine.evaluate(attempt))
    }

    /**
     * Linked pathway rule — runs ONLY when the exit outcome cleared. A real
     * pathway rule queues its own AwaitingRoll (PATHWAY stage); a malformed
     * one auto-passes; both then fall through to the shared commit.
     */
    private suspend fun afterExitOutcome(
        pending: PendingRoll,
        exitOutcome: RuleOutcome,
    ): TurnResult {
        val pathway = if (exitOutcome.cleared) store.getPathwayForExit(pending.exit.id) else null
        if (pathway != null && pathway.ruleType != RuleType.NONE) {
            val attempt = pathwayAttempt(pending.input.sessionId, pending.character, pathway)
            if (needsPlayerRoll(attempt)) {
                val challengeId = nextChallengeId.getAndIncrement()
                pendingRolls[challengeId] = pending.copy(
                    exitOutcome = exitOutcome,
                    pathway = pathway,
                    pathwayAttempt = attempt,
                )
                return TurnResult.AwaitingRoll(
                    challengeId = challengeId,
                    heroName = pending.character.heroName,
                    statLabel = statLabel(pathway.statUsed),
                    statValue = statValue(pending.character, pathway.statUsed),
                    targetValue = requireNotNull(attempt.targetValue),
                    stage = RollStage.PATHWAY,
                )
            }
            // Malformed pathway rule: automatic pass, roller untouched.
            return commitExitTurn(pending, exitOutcome, pathway, engine.evaluate(attempt))
        }
        return commitExitTurn(pending, exitOutcome, pathway, null)
    }

    /** The player's genuine dice for a pending challenge arrive here. */
    private suspend fun resolveRollInternal(challengeId: Long, dice: List<Int>): TurnResult {
        val pending = pendingRolls.remove(challengeId)
            ?: return TurnResult.Reprompt("That roll challenge has expired — say your deed again.")
        return if (pending.pathwayAttempt == null) {
            // EXIT stage: the dice resolve the exit rule.
            afterExitOutcome(pending, engine.evaluateWithRoll(pending.exitAttempt, dice))
        } else {
            // PATHWAY stage: the dice resolve the linked pathway rule.
            commitExitTurn(
                pending,
                requireNotNull(pending.exitOutcome),
                pending.pathway,
                engine.evaluateWithRoll(pending.pathwayAttempt, dice),
            )
        }
    }

    /**
     * The shared commit tail: HP math, entity writes, treasure pickups,
     * narration, and the single applyTurn transaction. Reached only once
     * every dice that needed rolling have been resolved.
     */
    private suspend fun commitExitTurn(
        pending: PendingRoll,
        exitOutcome: RuleOutcome,
        pathway: Pathway?,
        pathwayOutcome: RuleOutcome?,
    ): TurnResult {
        val input = pending.input
        val session = pending.session
        val scene = pending.scene
        val character = pending.character
        val exit = pending.exit
        val transcript = pending.transcript

        var movedToNodeId: Long? = null
        if (pathway != null) {
            movedToNodeId = if (pathway.ruleType == RuleType.NONE) {
                pathway.toNodeId
            } else if (pathwayOutcome?.cleared == true) {
                pathway.toNodeId
            } else {
                null
            }
        }

        // 4. HP math (Kotlin-owned). DAMAGE-behaviour failures still proceed;
        //    a hero reduced to 0 HP is down and holds position.
        val totalDamage = exitOutcome.damage + (pathwayOutcome?.damage ?: 0)
        val newHp = (character.hp - totalDamage).coerceIn(0, character.maxHp)
        val heroDied = totalDamage > 0 && newHp == 0
        if (heroDied) movedToNodeId = null

        // 5. Entity-state deltas for whatever rules actually ran.
        val entityWrites = mutableListOf<SessionEntityState>()
        if (exit.ruleType != RuleType.NONE) {
            entityWrites += ruleStateRow(
                input.sessionId, TurnEntityTypes.NODE_EXIT, exit.id,
                cleared = exitOutcome.cleared, progress = exitOutcome.progress,
            )
        }
        if (exitOutcome.cleared && exit.obstacleId != null) {
            entityWrites += ruleStateRow(input.sessionId, TurnEntityTypes.OBSTACLE, exit.obstacleId, cleared = true)
        }
        if (pathway != null && pathway.ruleType != RuleType.NONE && pathwayOutcome != null) {
            entityWrites += ruleStateRow(
                input.sessionId, TurnEntityTypes.PATHWAY, pathway.id,
                cleared = pathwayOutcome.cleared, progress = pathwayOutcome.progress,
            )
        }

        // Treasure pickup when the party actually arrives somewhere new.
        val pickups = if (movedToNodeId != null && movedToNodeId != scene.id) {
            val owned = store.getOwnedTreasureIds(input.sessionId, input.playerId)
            store.getTreasuresForNode(movedToNodeId).map { it.id }.filterNot { it in owned }
        } else {
            emptyList()
        }

        val verdict = if (movedToNodeId != null) TurnVerdict.MOVED else TurnVerdict.HELD
        val diceRollSummary = listOfNotNull(
            exitOutcome.summary.takeIf { exit.ruleType != RuleType.NONE },
            pathwayOutcome?.summary?.takeIf { pathway?.ruleType != RuleType.NONE },
        ).joinToString(" | ").ifBlank { null }

        // The playhead is about to advance to the destination, so the table
        // will be shown the *destination's* exits next. Narrate toward those
        // actual options instead of improvising a closing line for the scene
        // we're leaving — that drift is what makes the prose and the choices
        // disagree. A missing destination node just falls back to plain prose.
        val destination = if (movedToNodeId != null && movedToNodeId != scene.id) {
            store.getNode(movedToNodeId)
        } else {
            null
        }
        val destinationExits = destination?.let { store.getExitsForNode(it.id) }.orEmpty()

        // Narration happens BEFORE the transaction so the audit row carries it.
        val narration = narrateTurn(
            session = session,
            brief = buildTurnBrief(
                scene = scene,
                destination = destination,
                destinationExits = destinationExits,
                hero = character,
                hpAfter = newHp,
                transcript = transcript,
                exit = exit,
                diceRollSummary = diceRollSummary,
                verdictLine = verdictLine(verdict, heroDied, totalDamage),
                pickups = pickups,
            ),
        )

        // 6. Single transaction: HP, entity states, playhead, inventory, history.
        val turnNumber = store.applyTurn(
            TurnDelta(
                sessionId = session.id,
                playerId = input.playerId,
                sceneNodeId = scene.id,
                playerAction = transcript,
                matchedExitId = exit.id,
                diceRollSummary = diceRollSummary,
                dmNarration = narration,
                newStateHp = newHp,
                heroDied = heroDied,
                movedToNodeId = movedToNodeId,
                entityStateWrites = entityWrites,
                treasurePickups = pickups,
                stateDeltaJson = buildStateDeltaJson(newHp - character.hp, newHp, heroDied, movedToNodeId, entityWrites, pickups),
            ),
        )

        // 7. Voice the committed narration; TTS failure leaves audio null (retriable).
        val audio = speak(narration, session.languageCode)

        return TurnResult.Spoken(
            narration = narration,
            audio = audio,
            turnNumber = turnNumber,
            verdict = verdict,
            movedToNodeId = movedToNodeId,
            hpAfter = newHp,
            diceRollSummary = diceRollSummary,
        )
    }

    // ------------------------------------------------------------------
    // CUSTOM_INVESTIGATE turns
    // ------------------------------------------------------------------

    /**
     * prism chose CUSTOM_INVESTIGATE: a narration-only turn. No dice, no
     * movement, no playhead advance — but still one audit row per turn.
     */
    private suspend fun investigateTurn(
        input: TurnInput,
        session: Session,
        scene: StoryNode,
        character: SessionPlayerCharacter,
        transcript: String,
    ): TurnResult {
        val brief = buildString {
            appendLine("Scene: ${scene.title} — ${scene.sceneDescription}")
            appendLine("Hero: ${character.heroName} (HP ${character.hp}/${character.maxHp})")
            appendLine("The player said: \"$transcript\" and chose to investigate instead of moving.")
            append("Narrate what they discover or how the scene responds to their probing.")
        }
        val narration = narrateTurn(session, brief)

        val turnNumber = store.applyTurn(
            TurnDelta(
                sessionId = session.id,
                playerId = input.playerId,
                sceneNodeId = scene.id,
                playerAction = transcript,
                matchedExitId = null,
                diceRollSummary = null,
                dmNarration = narration,
                newStateHp = null,
                heroDied = false,
                movedToNodeId = null,
                entityStateWrites = emptyList(),
                treasurePickups = emptyList(),
                stateDeltaJson = """{"investigated":true}""",
            ),
        )

        val audio = speak(narration, session.languageCode)

        return TurnResult.Spoken(
            narration = narration,
            audio = audio,
            turnNumber = turnNumber,
            verdict = TurnVerdict.INVESTIGATED,
            movedToNodeId = null,
            hpAfter = character.hp,
            diceRollSummary = null,
        )
    }

    // ------------------------------------------------------------------
    // Rule attempts — blueprint row + live session state → DiceRuleEngine input
    // ------------------------------------------------------------------

    /** A rule the player must roll genuine dice for: real rule, real target. */
    private fun needsPlayerRoll(attempt: RuleAttempt): Boolean =
        attempt.ruleType != RuleType.NONE && attempt.targetValue != null

    private suspend fun exitAttempt(
        sessionId: Long,
        character: SessionPlayerCharacter,
        exit: NodeExit,
    ): RuleAttempt = RuleAttempt(
        ruleType = exit.ruleType,
        statUsed = statLabel(exit.statUsed),
        statValue = statValue(character, exit.statUsed),
        targetValue = exit.targetValue,
        attemptsRequired = exit.attemptsRequired,
        damageFormula = exit.damageFormula,
        onFailBehavior = exit.onFailBehavior,
        currentProgress = entityProgress(sessionId, TurnEntityTypes.NODE_EXIT, exit.id),
    )

    private suspend fun pathwayAttempt(
        sessionId: Long,
        character: SessionPlayerCharacter,
        pathway: Pathway,
    ): RuleAttempt = RuleAttempt(
        ruleType = pathway.ruleType,
        statUsed = statLabel(pathway.statUsed),
        statValue = statValue(character, pathway.statUsed),
        targetValue = pathway.targetValue,
        attemptsRequired = pathway.attemptsRequired,
        damageFormula = pathway.damageFormula,
        onFailBehavior = pathway.onFailBehavior,
        currentProgress = entityProgress(sessionId, TurnEntityTypes.PATHWAY, pathway.id),
    )

    private suspend fun entityProgress(sessionId: Long, entityType: String, entityId: Long): Int =
        store.getEntityState(sessionId, entityType, entityId)?.progressCount ?: 0

    /**
     * A full replacement `session_entity_states` row: state moves to CLEARED
     * when the rule cleared, otherwise stays OPEN (or keeps a prior bespoke
     * state like "SEALED"). Progress carries COUNTDOWN_THRESHOLD counts.
     */
    private suspend fun ruleStateRow(
        sessionId: Long,
        entityType: String,
        entityId: Long,
        cleared: Boolean,
        progress: Int? = null,
    ): SessionEntityState {
        val existing = store.getEntityState(sessionId, entityType, entityId)
        return SessionEntityState(
            sessionId = sessionId,
            entityType = entityType,
            entityId = entityId,
            state = when {
                cleared -> TurnEntityStates.CLEARED
                existing == null || existing.state == TurnEntityStates.OPEN -> TurnEntityStates.OPEN
                else -> existing.state
            },
            progressCount = progress ?: existing?.progressCount ?: 0,
        )
    }

    /** A real rule without a stat column is malformed; strength is the least-surprising default. */
    private fun statValue(character: SessionPlayerCharacter, stat: StatType?): Int = when (stat) {
        StatType.STRENGTH -> character.strength
        StatType.WISDOM -> character.wisdom
        StatType.CHARISMA -> character.charisma
        null -> character.strength
    }

    private fun statLabel(stat: StatType?): String = (stat ?: StatType.STRENGTH).name.lowercase()

    // ------------------------------------------------------------------
    // prism input shaping
    // ------------------------------------------------------------------

    private fun buildGameStateJson(
        scene: StoryNode,
        session: Session,
        exits: List<NodeExit>,
        hero: SessionPlayerCharacter,
    ): String = json.encodeToString(
        buildJsonObject {
            put("sceneTitle", scene.title)
            put("sceneDescription", scene.sceneDescription)
            put("rollingSummary", session.rollingSummary)
            put(
                "hero",
                buildJsonObject {
                    put("heroName", hero.heroName)
                    put("hp", hero.hp)
                    put("maxHp", hero.maxHp)
                    put("strength", hero.strength)
                    put("wisdom", hero.wisdom)
                    put("charisma", hero.charisma)
                },
            )
            putJsonArray("exits") {
                exits.forEach { exit ->
                    add(
                        buildJsonObject {
                            put("id", exit.id.toString())
                            put("label", exit.label)
                            if (exit.physicalCue.isNotBlank()) put("physicalCue", exit.physicalCue)
                            putJsonArray("triggerKeywords") {
                                exit.triggerKeywords.forEach { add(it) }
                            }
                        },
                    )
                }
            }
        },
    )

    /** Option description prism sees: label — cue (keywords: …). */
    private fun describeExit(exit: NodeExit): String = buildString {
        append(exit.label)
        if (exit.physicalCue.isNotBlank()) append(" — ${exit.physicalCue}")
        if (exit.triggerKeywords.isNotEmpty()) {
            append(" (keywords: ${exit.triggerKeywords.joinToString(", ")})")
        }
    }

    /** STT keyterms: scene title + exit labels + trigger keywords, deduped, ≤50. */
    private fun keyTermsFor(scene: StoryNode, exits: List<NodeExit>): List<String> =
        (listOf(scene.title) + exits.flatMap { listOf(it.label) + it.triggerKeywords })
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_STT_KEY_TERMS)

    // ------------------------------------------------------------------
    // Narration + TTS
    // ------------------------------------------------------------------

    private suspend fun narrateTurn(session: Session, brief: String): String {
        val recent = store.getRecentTurns(session.id, NARRATION_CONTEXT_TURNS)
        val messages = buildList {
            add(ChatMessage(role = "system", content = narrationSystemPrompt(session.languageCode)))
            // Past turns give the model scene continuity: what was said, what was
            // narrated. getRecentTurns is newest-first → replay oldest-first.
            recent.asReversed().forEach { turn ->
                add(ChatMessage(role = "user", content = turn.playerAction))
                turn.dmNarration?.let { add(ChatMessage(role = "assistant", content = it)) }
            }
            add(ChatMessage(role = "user", content = brief))
        }
        return api.narrate(messages).trim()
    }

    /** TTS after the commit: failure yields null audio, never a lost turn. */
    private suspend fun speak(narration: String, languageCode: String): ByteArray? =
        try {
            api.synthesize(narration, languageCode, SarvamConfig.NARRATOR_SPEAKER)
        } catch (_: SarvamException) {
            null
        }

    /** Narrator persona; text lives in `assets/prompts/narration-system.md`. */
    /**
     * The narration system prompt: the bundled template with the session
     * language filled in, plus — appended after it, never before, so the
     * guardrails can't be deleted — the table's active DM style profile.
     * A blank or throwing profile changes nothing.
     */
    private fun narrationSystemPrompt(languageCode: String): String {
        val base = prompts.template("narration-system").replace("{language}", languageCode)
        val notes = runCatching { styleNotes() }.getOrNull().orEmpty().trim()
        if (notes.isEmpty()) return base
        return buildString {
            append(base)
            append("\n\n")
            append(DM_STYLE_NOTES_HEADER)
            append("\n")
            append(notes)
        }
    }

    private fun buildTurnBrief(
        scene: StoryNode,
        destination: StoryNode?,
        destinationExits: List<NodeExit>,
        hero: SessionPlayerCharacter,
        hpAfter: Int,
        transcript: String,
        exit: NodeExit,
        diceRollSummary: String?,
        verdictLine: String,
        pickups: List<Long>,
    ): String = buildString {
        appendLine("Scene: ${scene.title} — ${scene.sceneDescription}")
        appendLine("Hero: ${hero.heroName} (HP $hpAfter/${hero.maxHp})")
        appendLine("The player said: \"$transcript\" and headed for: ${exit.label}.")
        if (diceRollSummary != null) appendLine("Outcome (final, do not recalculate): $diceRollSummary")
        appendLine(verdictLine)
        if (pickups.isNotEmpty()) {
            appendLine("The hero picked up: ${pickups.joinToString(", ")} (treasure ids). Mention the find in-world.")
        }
        if (destination != null) {
            // Ground the closing line in where the party actually landed and in
            // the exits the UI is about to show — never a farewell to the scene
            // we left behind.
            appendLine("The party has arrived at: ${destination.title} — ${destination.sceneDescription}")
            if (destinationExits.isNotEmpty()) {
                appendLine("The paths open there: ${destinationExits.joinToString("; ") { describeExit(it) }}")
                append(
                    "Settle the final sentence inside this new place, turning toward those paths. " +
                        "The table is shown exactly these options next, so the closing line must lead " +
                        "into them without numbering them or reading them out as a menu."
                )
            } else {
                append("Settle the final sentence inside this new place.")
            }
        } else {
            append("Narrate what happens next.")
        }
    }

    private fun verdictLine(
        verdict: TurnVerdict,
        heroDied: Boolean,
        totalDamage: Int,
    ): String = when {
        heroDied -> "The hero fell to 0 HP and cannot move; the party holds position."
        verdict == TurnVerdict.MOVED -> "The party moved forward."
        totalDamage > 0 -> "The party is held back but hurt ($totalDamage damage)."
        else -> "The party is held back; they do not move."
    }

    // ------------------------------------------------------------------
    // Audit JSON
    // ------------------------------------------------------------------

    private fun buildStateDeltaJson(
        hpDelta: Int,
        hpAfter: Int,
        heroDied: Boolean,
        movedToNodeId: Long?,
        entityWrites: List<SessionEntityState>,
        pickups: List<Long>,
    ): String = json.encodeToString(
        buildJsonObject {
            put("hpDelta", hpDelta)
            put("hpAfter", hpAfter)
            put("heroDied", heroDied)
            if (movedToNodeId != null) put("movedToNodeId", movedToNodeId)
            putJsonArray("entityStates") {
                entityWrites.forEach { write ->
                    add(
                        buildJsonObject {
                            put("entityType", write.entityType)
                            put("entityId", write.entityId)
                            put("state", write.state)
                            put("progressCount", write.progressCount)
                        },
                    )
                }
            }
            putJsonArray("treasureIds") {
                pickups.forEach { add(it) }
            }
        },
    )

    // ------------------------------------------------------------------
    // Failure mapping — UI never sees raw HTTP codes
    // ------------------------------------------------------------------

    private fun diegeticFailure(e: SarvamException): String = when (e) {
        is SarvamException.MissingApiKeyException ->
            "SARVAM_API_KEY is not configured — add it to local.properties and rebuild."
        is SarvamException.InvalidApiKeyException ->
            "The Sarvam API key was rejected. Check local.properties."
        is SarvamException.InsufficientQuotaException ->
            "The Sarvam quota for this key is exhausted."
        is SarvamException.RateLimitedException ->
            "The spirits are busy — too many requests. Wait a moment and press the rune again."
        is SarvamException.ModelOverloadedException ->
            "The Sarvam model is overloaded — try that utterance again shortly."
        is SarvamException.UnprocessableEntityException ->
            "The offering was malformed${e.param?.let { " (field: $it)" } ?: ""} — the DM cannot act on it."
        is SarvamException.NetworkException ->
            "The road to Sarvam is blocked — the table could not reach the API. " +
                "Check the connection, then press the rune again. (${e.message})"
        is SarvamException.MalformedResponseException ->
            "The Sarvam reply came back unreadable — the turn was not committed. " +
                "Try again. (${e.message})"
        is SarvamException.ServerException ->
            "The Sarvam servers are troubled (HTTP ${e.statusCode}) — the turn was not " +
                "committed. Try again shortly. (${e.message})"
        is SarvamException.ApiException ->
            "The Sarvam API refused the offering (HTTP ${e.statusCode}) — the turn was not " +
                "committed. (${e.message})"
        else -> "The Sarvam API call failed — the turn was not committed. Try again. " +
            "(${e::class.java.simpleName}: ${e.message})"
    }

    private companion object {
        const val TAG = "TurnOrchestrator"
        const val NARRATION_CONTEXT_TURNS = 4
        const val MAX_STT_KEY_TERMS = 50

        /**
         * The seam between the template's guardrails and the table's chosen
         * voice: appended after the base prompt and explicitly subordinate
         * to it, so a DM profile can re-tone the Sutradhar but never delete
         * the rules (session language, diegetic choices, no game math).
         */
        const val DM_STYLE_NOTES_HEADER =
            "DM STYLE NOTES — voice only: every rule above (session language, " +
                "diegetic choices, no game math) still takes precedence. Narrate " +
                "in the table's chosen voice on top of them:"
    }
}
