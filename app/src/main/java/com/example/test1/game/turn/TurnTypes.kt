package com.example.test1.game.turn

import com.example.test1.data.local.entity.SessionEntityState
import com.example.test1.data.remote.SarvamException

/**
 * Everything the push-to-talk card hands [TurnOrchestrator] for one turn.
 * Plain class (not data) so [audioBytes] keeps identity equality.
 */
class TurnInput(
    val sessionId: Long,
    val playerId: Long,
    /** Raw push-to-talk audio (webm/opus per the Sarvam STT docs). */
    val audioBytes: ByteArray,
    /** STT mode: "transcribe" | "translate" | "codemix" | "verbatim" | "translit". */
    val sttMode: String = "transcribe",
    /**
     * D6 text-input fallback: when non-null, the utterance already exists as
     * text (typed at the table) and the STT hop is skipped entirely —
     * [audioBytes] is then ignored. Default null keeps the voice-only
     * behavior of D1–D5 untouched.
     */
    val prefilledTranscript: String? = null,
)

/** What the orchestrator decided about this turn's movement. */
enum class TurnVerdict {
    /** Exit (and its linked pathway) cleared — the session playhead advanced. */
    MOVED,

    /** A blocking rule stopped the party — no movement; damage may still apply. */
    HELD,

    /** prism chose CUSTOM_INVESTIGATE — narration-only turn, no dice, no movement. */
    INVESTIGATED,
}

/** Which rule of the turn a pending player roll belongs to. */
enum class RollStage {
    /** The exit rule of the matched exit. */
    EXIT,

    /** The pathway rule linked to the cleared exit. */
    PATHWAY,
}

/**
 * Outcome of [TurnOrchestrator.runTurn].
 *
 * Ordering contract: [Failed] can only happen BEFORE the turn transaction
 * commits (DB untouched). Once committed, the caller always gets [Spoken] —
 * with [Spoken.audio] null only if TTS failed after the commit (the narration
 * text is still available for a retried synthesis).
 */
sealed interface TurnResult {

    /** Utterance unusable or session not playable; nothing was written. Re-prompt the table. */
    data class Reprompt(val message: String) : TurnResult

    /**
     * A rule needs a genuine physical roll from the player: nothing was
     * written yet. The UI shows the prompt (spoken + on screen), the player
     * rolls two real d6, and the values are handed back via
     * [TurnOrchestrator.resolveRoll] with [challengeId]. A [PATHWAY]-stage
     * prompt follows a cleared exit rule and resolves the linked pathway.
     */
    data class AwaitingRoll(
        val challengeId: Long,
        val heroName: String,
        /** Display name of the stat the roll adds (e.g. "Strength"). */
        val statLabel: String,
        val statValue: Int,
        val targetValue: Int,
        val stage: RollStage,
    ) : TurnResult

    /** Turn committed to the DB and narrated. */
    class Spoken(
        /** The 2-3 sentence in-fiction narration actually spoken. */
        val narration: String,
        /** Synthesized audio, or null when TTS failed post-commit. */
        val audio: ByteArray?,
        /** `turn_history.turn_number` assigned inside the transaction. */
        val turnNumber: Int,
        val verdict: TurnVerdict,
        /** Node the playhead advanced to; null when the party held. */
        val movedToNodeId: Long?,
        val hpAfter: Int,
        /** `turn_history.dice_roll_summary` content; null when no rule ran. */
        val diceRollSummary: String?,
    ) : TurnResult

    /** A Sarvam API failure before the turn transaction; DB untouched, safe to retry. */
    data class Failed(val message: String, val cause: SarvamException?) : TurnResult
}

/**
 * The single write payload handed to [TurnStore.applyTurn] — applied atomically
 * inside one Room transaction: HP/aliveness, entity states, playhead, treasure
 * pickups and the immutable `turn_history` audit row commit together or not at all.
 */
data class TurnDelta(
    val sessionId: Long,
    val playerId: Long,
    /** Scene the turn happened in (the node the party was standing on). */
    val sceneNodeId: Long?,
    /** Raw STT transcript (or CUSTOM_INVESTIGATE free text) of the utterance. */
    val playerAction: String,
    val matchedExitId: Long?,
    val diceRollSummary: String?,
    val dmNarration: String,
    /** New HP for the acting player; null = HP untouched (investigate turns). */
    val newStateHp: Int?,
    /** True when [newStateHp] hit 0 — flip `is_alive` inside the same transaction. */
    val heroDied: Boolean,
    /** New playhead node; null = stay put. */
    val movedToNodeId: Long?,
    /** Full replacement rows for the `session_entity_states` touched this turn. */
    val entityStateWrites: List<SessionEntityState>,
    /** Treasure ids to add to the acting player's inventory (pickup on arrival). */
    val treasurePickups: List<Long>,
    /** JSON object of everything this turn changed (audit trail). */
    val stateDeltaJson: String,
)

/** `session_entity_states.entity_type` values the orchestrator writes. */
object TurnEntityTypes {
    const val NODE_EXIT = "NODE_EXIT"
    const val PATHWAY = "PATHWAY"
    const val OBSTACLE = "OBSTACLE"
}

/** Free-form `session_entity_states.state` vocabulary for rule outcomes. */
object TurnEntityStates {
    const val OPEN = "OPEN"
    const val CLEARED = "CLEARED"
}
