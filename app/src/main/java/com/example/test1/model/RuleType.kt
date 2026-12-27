package com.example.test1.model

/**
 * Deterministic rule attached to a `node_exits` row or a `pathways` row.
 *
 * Kotlin owns all rule math — the LLM never calculates dice, HP, or pass/fail outcomes.
 * Most exits/pathways are [NONE] to keep generated content unpredictable-but-safe;
 * the generator enforces sparsity (~25-30% of exits, ~30-40% of pathways non-NONE).
 */
enum class RuleType {
    /** No rule: the exit/pathway always succeeds, no dice involved. */
    NONE,

    /** Pass if `2d6 + statUsed >= targetValue` — the player rolls both dice. */
    THRESHOLD,

    /**
     * Track `progress_count` in `session_entity_states` until `attemptsRequired`
     * distinct players each pass `2d6 + statUsed >= targetValue` (e.g. a closing
     * door that the next 2 players must each hold at 12+).
     */
    COUNTDOWN_THRESHOLD,

    /**
     * Precision rule: damage is computed from how close the roll lands to
     * `targetValue` (see [DamageFormulas.DIFF_FROM_TARGET]).
     */
    CLOSEST_TO,
}