package com.example.test1.game.engine

import com.example.test1.model.RuleType

/**
 * Everything the [DiceRuleEngine] needs to evaluate one rule for one turn.
 * Mapped from the blueprint columns of a `node_exits` / `pathways` row plus
 * the current session state (`session_entity_states.progress_count`).
 */
data class RuleAttempt(
    val ruleType: RuleType,
    /**
     * English RPG ability name the check uses (e.g. `"strength"`, `"wisdom"`).
     * Informational — used only to phrase the [RuleOutcome.summary] log line.
     */
    val statUsed: String,
    val statValue: Int,
    /** Null target values are malformed blueprint rows and degrade to an automatic pass. */
    val targetValue: Int? = null,
    /** COUNTDOWN_THRESHOLD: how many successful attempts clear the rule. */
    val attemptsRequired: Int = 1,
    /** Vocabulary constant from [com.example.test1.model.DamageFormulas]; null means no damage. */
    val damageFormula: String? = null,
    /** Vocabulary constant from [com.example.test1.model.OnFailBehaviors]; null defaults to BLOCK. */
    val onFailBehavior: String? = null,
    /** Current `progress_count` from session state, for COUNTDOWN_THRESHOLD. */
    val currentProgress: Int = 0,
)
