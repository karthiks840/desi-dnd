package com.example.test1.game.generation

import com.example.test1.data.local.entity.NodeExit
import com.example.test1.data.local.entity.Pathway
import com.example.test1.model.DamageFormulas
import com.example.test1.model.OnFailBehaviors
import com.example.test1.model.RuleType
import com.example.test1.model.StatType

/**
 * Source of randomness for hazard planning. Injectable so tests can pin
 * every decision; production uses [SystemRandomness].
 */
interface Randomness {
    /** Uniform in `0 until bound`. */
    fun nextInt(bound: Int): Int

    /** Uniform in `0.0 until 1.0`. */
    fun nextFloat(): Float
}

object SystemRandomness : Randomness {
    private val random = java.util.Random()
    override fun nextInt(bound: Int): Int = random.nextInt(bound)
    override fun nextFloat(): Float = random.nextFloat()
}

/**
 * A complete, Kotlin-owned hazard rule. The LLM never sees any of these
 * fields; [HazardPlanner] picks every value.
 */
data class HazardPlan(
    val ruleType: RuleType,
    val statUsed: StatType,
    val targetValue: Int,
    val attemptsRequired: Int,
    val damageFormula: String,
    val onFailBehavior: String,
)

/**
 * Decides *which* exits/pathways carry hazards and *what* those hazards are,
 * enforcing the sparsity bands:
 *
 * - exits: ~25-30% of the story's exits end up with `ruleType != NONE`
 * - pathways: ~30-40% of the story's pathways end up with `ruleType != NONE`
 *
 * Existing counts (from the DAOs) are fed in so a story-wide ratio stays in
 * band across batches; when the band is arithmetically impossible for the
 * current total (tiny stories), the nearest achievable count is used.
 *
 * All numbers — stat, target, attempts, damage formula, fail behaviour —
 * are chosen here in Kotlin. [NodeExit] and [Pathway] hazard fields are
 * copied from a [HazardPlan] via [withHazard].
 */
object HazardPlanner {

    /** Sparsity bands in percent (integer math avoids float drift). */
    const val EXIT_LOW_PCT = 25
    const val EXIT_HIGH_PCT = 30
    const val PATHWAY_LOW_PCT = 30
    const val PATHWAY_HIGH_PCT = 40

    fun planExits(
        batchSize: Int,
        existingTotal: Int,
        existingHazardous: Int,
        randomness: Randomness,
    ): List<HazardPlan?> =
        plan(batchSize, existingTotal, existingHazardous, EXIT_LOW_PCT, EXIT_HIGH_PCT, randomness)

    fun planPathways(
        batchSize: Int,
        existingTotal: Int,
        existingHazardous: Int,
        randomness: Randomness,
    ): List<HazardPlan?> =
        plan(batchSize, existingTotal, existingHazardous, PATHWAY_LOW_PCT, PATHWAY_HIGH_PCT, randomness)

    private fun plan(
        batchSize: Int,
        existingTotal: Int,
        existingHazardous: Int,
        lowPct: Int,
        highPct: Int,
        randomness: Randomness,
    ): List<HazardPlan?> {
        if (batchSize <= 0) return emptyList()
        val totalAfter = existingTotal + batchSize

        // Smallest/largest final hazard count whose ratio stays inside the band.
        val minH = ceilDiv(lowPct * totalAfter, 100)
        val maxH = floorDiv(highPct * totalAfter, 100)
        // Nearest-to-midpoint target; when the band is empty for this total,
        // clamp between the two bounds so we land as close as possible.
        val midH = roundDiv((lowPct + highPct) * totalAfter, 200)
        val target = midH.coerceIn(minOf(minH, maxH), maxOf(minH, maxH))

        val toAdd = (target - existingHazardous).coerceIn(0, batchSize)
        if (toAdd == 0) return List(batchSize) { null }

        // Fisher-Yates: pick which candidates become hazards.
        val indices = (0 until batchSize).toMutableList()
        for (i in indices.lastIndex downTo 1) {
            val j = randomness.nextInt(i + 1)
            val tmp = indices[i]; indices[i] = indices[j]; indices[j] = tmp
        }
        val chosen = indices.take(toAdd).toSet()
        return List(batchSize) { i -> if (i in chosen) assignRule(randomness) else null }
    }

    /** Picks every rule field in Kotlin — the LLM never emits numbers. */
    private fun assignRule(randomness: Randomness): HazardPlan {
        val roll = randomness.nextFloat()
        val ruleType = when {
            roll < 0.50f -> RuleType.THRESHOLD
            roll < 0.80f -> RuleType.COUNTDOWN_THRESHOLD
            else -> RuleType.CLOSEST_TO
        }
        val statUsed = StatType.entries[randomness.nextInt(StatType.entries.size)]
        val targetValue = when (ruleType) {
            // 2d6 + stat (1–5) averages ~10, so the bands shift up from the
            // 1d6 era while keeping difficulty: THRESHOLD ~45% pass,
            // COUNTDOWN a stubborn multi-attempt gate, CLOSEST_TO damage =
            // distance from a target just above the average.
            // Demo conventions: THRESHOLD 10-12 (demo: 11), CLOSEST_TO 12-15 (demo: 13).
            RuleType.THRESHOLD -> 10 + randomness.nextInt(3)
            RuleType.COUNTDOWN_THRESHOLD -> 11 + randomness.nextInt(5)
            RuleType.CLOSEST_TO -> 12 + randomness.nextInt(4)
            RuleType.NONE -> error("unreachable: NONE is never planned as a hazard")
        }
        val attemptsRequired =
            if (ruleType == RuleType.COUNTDOWN_THRESHOLD) 2 + randomness.nextInt(2) else 1
        val damageFormula = when (ruleType) {
            RuleType.THRESHOLD -> DamageFormulas.FIXED_1D6
            RuleType.COUNTDOWN_THRESHOLD ->
                if (randomness.nextFloat() < 0.7f) DamageFormulas.FIXED_1D6 else DamageFormulas.FIXED_1D8
            RuleType.CLOSEST_TO -> DamageFormulas.DIFF_FROM_TARGET
            RuleType.NONE -> error("unreachable")
        }
        val onFailBehavior = when (ruleType) {
            RuleType.THRESHOLD ->
                if (randomness.nextFloat() < 0.7f) OnFailBehaviors.DAMAGE else OnFailBehaviors.BLOCK
            // A countdown gate must hold shut until everyone passes.
            RuleType.COUNTDOWN_THRESHOLD -> OnFailBehaviors.BLOCK
            RuleType.CLOSEST_TO -> OnFailBehaviors.DAMAGE
            RuleType.NONE -> error("unreachable")
        }
        return HazardPlan(
            ruleType = ruleType,
            statUsed = statUsed,
            targetValue = targetValue,
            attemptsRequired = attemptsRequired,
            damageFormula = damageFormula,
            onFailBehavior = onFailBehavior,
        )
    }

    // ------------------------------------------------------------------
    // Integer math helpers
    // ------------------------------------------------------------------

    private fun ceilDiv(numerator: Int, denominator: Int): Int =
        -floorDiv(-numerator, denominator)

    private fun floorDiv(numerator: Int, denominator: Int): Int {
        val q = numerator / denominator
        return if (numerator % denominator != 0 && (numerator < 0) != (denominator < 0)) q - 1 else q
    }

    private fun roundDiv(numerator: Int, denominator: Int): Int =
        (numerator + denominator / 2) / denominator

    // ------------------------------------------------------------------
    // Entity attachment
    // ------------------------------------------------------------------
}

/** Copies a [HazardPlan] onto a blueprint exit. */
fun NodeExit.withHazard(plan: HazardPlan): NodeExit = copy(
    ruleType = plan.ruleType,
    statUsed = plan.statUsed,
    targetValue = plan.targetValue,
    attemptsRequired = plan.attemptsRequired,
    damageFormula = plan.damageFormula,
    onFailBehavior = plan.onFailBehavior,
)

/** Copies a [HazardPlan] onto a blueprint pathway. */
fun Pathway.withHazard(plan: HazardPlan): Pathway = copy(
    ruleType = plan.ruleType,
    statUsed = plan.statUsed,
    targetValue = plan.targetValue,
    attemptsRequired = plan.attemptsRequired,
    damageFormula = plan.damageFormula,
    onFailBehavior = plan.onFailBehavior,
)
