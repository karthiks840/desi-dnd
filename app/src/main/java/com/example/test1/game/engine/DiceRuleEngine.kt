package com.example.test1.game.engine

import com.example.test1.model.DamageFormulas
import com.example.test1.model.OnFailBehaviors
import com.example.test1.model.RuleType
import kotlin.math.abs

/**
 * Pure-Kotlin owner of all dice / HP / pass-fail math in Dharma & Dice.
 * The LLM never calculates — the orchestrator hands a [RuleAttempt] in and
 * applies the resulting [RuleOutcome] (HP delta, progress, navigation) itself.
 *
 * Determinism contract:
 * - [RuleType.NONE] never touches the roller.
 * - Null `targetValue` on any real rule is a malformed blueprint row → automatic pass.
 * - Null `onFailBehavior` on failure defaults to [OnFailBehaviors.BLOCK].
 * - Damage is rolled/applied only when the failure behavior is [OnFailBehaviors.DAMAGE].
 */
class DiceRuleEngine(private val roller: DiceRoller) {

    /** Evaluate one rule attempt for the current turn. */
    fun evaluate(attempt: RuleAttempt): RuleOutcome = when (attempt.ruleType) {
        RuleType.NONE -> RuleOutcome(
            passed = true,
            cleared = true,
            damage = 0,
            progress = attempt.currentProgress,
            summary = "No rule — free passage.",
        )

        RuleType.THRESHOLD -> evaluateThreshold(attempt)
        RuleType.COUNTDOWN_THRESHOLD -> evaluateCountdown(attempt)
        RuleType.CLOSEST_TO -> evaluateClosestTo(attempt)
    }

    /**
     * Roll a standalone damage die for a fixed-die [DamageFormulas] constant.
     * Returns 0 for null/unknown formulas, and for [DamageFormulas.DIFF_FROM_TARGET]
     * (which cannot be evaluated without a target — see [evaluate]).
     */
    fun rollDamage(damageFormula: String?): Int = when (damageFormula) {
        DamageFormulas.FIXED_1D6 -> roller.roll(6)
        DamageFormulas.FIXED_1D8 -> roller.roll(8)
        DamageFormulas.FIXED_1D12 -> roller.roll(12)
        else -> 0
    }

    // ---------------------------------------------------------------------
    // Rule implementations
    // ---------------------------------------------------------------------

    private fun evaluateThreshold(attempt: RuleAttempt): RuleOutcome {
        val target = attempt.targetValue ?: return malformedPass(attempt)

        val roll = roller.roll(CHECK_DIE_SIDES)
        val total = roll + attempt.statValue
        val passed = total >= target

        if (passed) {
            return RuleOutcome(
                passed = true,
                cleared = true,
                damage = 0,
                progress = attempt.currentProgress,
                summary = checkLine(attempt, roll, total, target) + " → success.",
            )
        }

        val behavior = attempt.onFailBehavior ?: OnFailBehaviors.BLOCK
        val damage = if (behavior == OnFailBehaviors.DAMAGE) rollDamage(attempt.damageFormula) else 0
        return RuleOutcome(
            passed = false,
            cleared = behavior != OnFailBehaviors.BLOCK,
            damage = damage,
            progress = attempt.currentProgress,
            summary = checkLine(attempt, roll, total, target) +
                " → failure ($behavior${damageSuffix(damage)}).",
        )
    }

    private fun evaluateCountdown(attempt: RuleAttempt): RuleOutcome {
        val target = attempt.targetValue ?: return malformedPass(attempt)
        val required = attempt.attemptsRequired.coerceAtLeast(1)

        val roll = roller.roll(CHECK_DIE_SIDES)
        val total = roll + attempt.statValue
        val passed = total >= target
        val progress = if (passed) attempt.currentProgress + 1 else attempt.currentProgress
        val outcome = if (passed) "success" else "failure"

        return RuleOutcome(
            passed = passed,
            cleared = progress >= required,
            damage = 0,
            progress = progress,
            summary = checkLine(attempt, roll, total, target) +
                " → $outcome, progress $progress/$required.",
        )
    }

    private fun evaluateClosestTo(attempt: RuleAttempt): RuleOutcome {
        val target = attempt.targetValue ?: return malformedPass(attempt)

        val roll = roller.roll(CHECK_DIE_SIDES)
        val total = roll + attempt.statValue
        val offBy = abs(total - target)
        val passed = offBy == 0

        if (passed) {
            return RuleOutcome(
                passed = true,
                cleared = true,
                damage = 0,
                progress = attempt.currentProgress,
                summary = checkLine(attempt, roll, total, target) + " → perfect hit.",
            )
        }

        val behavior = attempt.onFailBehavior ?: OnFailBehaviors.BLOCK
        val damage = if (behavior == OnFailBehaviors.DAMAGE) offBy else 0
        return RuleOutcome(
            passed = false,
            cleared = behavior != OnFailBehaviors.BLOCK,
            damage = damage,
            progress = attempt.currentProgress,
            summary = checkLine(attempt, roll, total, target) +
                " → off by $offBy ($behavior${damageSuffix(damage)}).",
        )
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    /** Malformed blueprint rows (null target) never fail the player. */
    private fun malformedPass(attempt: RuleAttempt): RuleOutcome = RuleOutcome(
        passed = true,
        cleared = true,
        damage = 0,
        progress = attempt.currentProgress,
        summary = "Malformed rule (no target value) — automatic pass.",
    )

    private fun checkLine(attempt: RuleAttempt, roll: Int, total: Int, target: Int): String =
        "d$CHECK_DIE_SIDES=$roll + ${attempt.statUsed} ${attempt.statValue} = $total vs $target"

    private fun damageSuffix(damage: Int): String =
        if (damage > 0) ", $damage damage" else ""
}
