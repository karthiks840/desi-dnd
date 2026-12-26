package com.example.test1.game.engine

/**
 * Result of evaluating one [RuleAttempt].
 *
 * - [passed]  — did this attempt beat the rule?
 * - [cleared] — does the player get to move on? (A failed DAMAGE attempt still
 *   proceeds; a failed BLOCK attempt does not.)
 * - [damage]  — HP to subtract; non-zero only when the failure penalty is DAMAGE.
 * - [progress] — new `progress_count` to persist for COUNTDOWN_THRESHOLD.
 * - [summary] — one-line log for `turn_history.dice_roll_summary`.
 */
data class RuleOutcome(
    val passed: Boolean,
    val cleared: Boolean,
    val damage: Int,
    val progress: Int,
    val summary: String,
)
