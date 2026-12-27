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
 * - Checks are always 2d6 (see [CHECK_DIE_COUNT]): the player rolls both dice,
 *   and the engine adds the character stat and compares against the target.
 *   [evaluateWithRoll] judges the player's genuine dice; [evaluate] is an
 *   auto-roll convenience that rolls 2d6 itself before delegating.
 * - Null `targetValue` on any real rule is a malformed blueprint row → automatic pass.
 * - Null `onFailBehavior` on failure defaults to [OnFailBehaviors.BLOCK].
 * - Damage is rolled/applied only when the failure behavior is [OnFailBehaviors.DAMAGE].
 */
class DiceRuleEngine(private val roller: DiceRoller) {

    /**
     * Evaluate one rule attempt, rolling the check dice itself (auto-roll
     * convenience). Damage rolls and [RuleType.NONE] are unaffected.
     */
    fun evaluate(attempt: RuleAttempt): RuleOutcome {
        if (attempt.ruleType == RuleType.NONE) {
            return RuleOutcome(
                passed = true,
                cleared = true,
                damage = 0,
                progress = attempt.currentProgress,
                summary = "No rule — free passage.",
            )
        }
        if (attempt.targetValue == null) {
            // Malformed blueprint row: automatic pass, and the roller stays
            // untouched — no roll is ever meaningful without a target.
            return malformedPass(attempt)
        }
        val dice = List(CHECK_DIE_COUNT) { roller.roll(CHECK_DIE_SIDES) }
        return evaluateWithRoll(attempt, dice)
    }

    /**
     * Evaluate one rule attempt using player-supplied check dice. The dice are
     * genuine physical rolls — this engine never re-rolls or "corrects" them.
     *
     * @throws IllegalArgumentException if the dice list is not exactly
     *   [CHECK_DIE_COUNT] fair [CHECK_DIE_SIDES]-sided values.
     */
    fun evaluateWithRoll(attempt: RuleAttempt, dice: List<Int>): RuleOutcome {
        require(dice.size == CHECK_DIE_COUNT) {
            "A check needs exactly $CHECK_DIE_COUNT dice, got ${dice.size}"
        }
        require(dice.all { it in 1..CHECK_DIE_SIDES }) {
            "Check dice must be 1..$CHECK_DIE_SIDES, got $dice"
        }
        return when (attempt.ruleType) {
            RuleType.NONE -> RuleOutcome(
                passed = true,
                cleared = true,
                damage = 0,
                progress = attempt.currentProgress,
                summary = "No rule — free passage.",
            )

            RuleType.THRESHOLD -> evaluateThreshold(attempt, dice)
            RuleType.COUNTDOWN_THRESHOLD -> evaluateCountdown(attempt, dice)
            RuleType.CLOSEST_TO -> evaluateClosestTo(attempt, dice)
        }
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

    private fun evaluateThreshold(attempt: RuleAttempt, dice: List<Int>): RuleOutcome {
        val target = attempt.targetValue ?: return malformedPass(attempt)

        val roll = dice.sum()
        val total = roll + attempt.statValue
        val passed = total >= target

        if (passed) {
            return RuleOutcome(
                passed = true,
                cleared = true,
                damage = 0,
                progress = attempt.currentProgress,
                summary = checkLine(attempt, dice, total, target) + " → success.",
            )
        }

        val behavior = attempt.onFailBehavior ?: OnFailBehaviors.BLOCK
        val damage = if (behavior == OnFailBehaviors.DAMAGE) rollDamage(attempt.damageFormula) else 0
        return RuleOutcome(
            passed = false,
            cleared = behavior != OnFailBehaviors.BLOCK,
            damage = damage,
            progress = attempt.currentProgress,
            summary = checkLine(attempt, dice, total, target) +
                " → failure ($behavior${damageSuffix(damage)}).",
        )
    }

    private fun evaluateCountdown(attempt: RuleAttempt, dice: List<Int>): RuleOutcome {
        val target = attempt.targetValue ?: return malformedPass(attempt)
        val required = attempt.attemptsRequired.coerceAtLeast(1)

        val roll = dice.sum()
        val total = roll + attempt.statValue
        val passed = total >= target
        val progress = if (passed) attempt.currentProgress + 1 else attempt.currentProgress
        val outcome = if (passed) "success" else "failure"

        return RuleOutcome(
            passed = passed,
            cleared = progress >= required,
            damage = 0,
            progress = progress,
            summary = checkLine(attempt, dice, total, target) +
                " → $outcome, progress $progress/$required.",
        )
    }

    private fun evaluateClosestTo(attempt: RuleAttempt, dice: List<Int>): RuleOutcome {
        val target = attempt.targetValue ?: return malformedPass(attempt)

        val roll = dice.sum()
        val total = roll + attempt.statValue
        val offBy = abs(total - target)
        val passed = offBy == 0

        if (passed) {
            return RuleOutcome(
                passed = true,
                cleared = true,
                damage = 0,
                progress = attempt.currentProgress,
                summary = checkLine(attempt, dice, total, target) + " → perfect hit.",
            )
        }

        val behavior = attempt.onFailBehavior ?: OnFailBehaviors.BLOCK
        val damage = if (behavior == OnFailBehaviors.DAMAGE) offBy else 0
        return RuleOutcome(
            passed = false,
            cleared = behavior != OnFailBehaviors.BLOCK,
            damage = damage,
            progress = attempt.currentProgress,
            summary = checkLine(attempt, dice, total, target) +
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

    private fun checkLine(attempt: RuleAttempt, dice: List<Int>, total: Int, target: Int): String {
        val rollText = dice.joinToString("+")
        return "2d6=$rollText + ${attempt.statUsed} ${attempt.statValue} = $total vs $target"
    }

    private fun damageSuffix(damage: Int): String =
        if (damage > 0) ", $damage damage" else ""
}
