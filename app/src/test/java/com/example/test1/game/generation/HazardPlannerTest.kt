package com.example.test1.game.generation

import com.example.test1.data.local.entity.NodeExit
import com.example.test1.data.local.entity.Pathway
import com.example.test1.model.DamageFormulas
import com.example.test1.model.OnFailBehaviors
import com.example.test1.model.RuleType
import com.example.test1.model.StatType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [HazardPlanner]: sparsity bands, existing-count awareness and
 * Kotlin-owned rule fields. A [ScriptedRandomness] fake pins every decision,
 * so results are fully deterministic without any Android runtime.
 */
class HazardPlannerTest {

    /** Pops scripted float values; ints always fall back to 0 once exhausted. */
    private class ScriptedRandomness(vararg floats: Float) : Randomness {
        private val floatQueue = ArrayDeque(floats.toList())
        override fun nextFloat(): Float = floatQueue.removeFirstOrNull() ?: 0f
        override fun nextInt(bound: Int): Int = 0
    }

    // ------------------------------------------------------------------
    // Band arithmetic
    // ------------------------------------------------------------------

    @Test
    fun `empty batch plans nothing`() {
        assertEquals(emptyList<HazardPlan?>(), HazardPlanner.planExits(0, 0, 0, ScriptedRandomness()))
        assertEquals(emptyList<HazardPlan?>(), HazardPlanner.planPathways(-3, 0, 0, ScriptedRandomness()))
    }

    @Test
    fun `exit band target is exact for a batch of 8 from scratch`() {
        // totalAfter=8 → min=ceil(200/100)=2, max=floor(240/100)=2 → toAdd=2.
        val plans = HazardPlanner.planExits(8, 0, 0, ScriptedRandomness(0.1f, 0.1f))
        assertEquals(8, plans.size)
        assertEquals(2, plans.count { it != null })
        assertTrue(plans.filterNotNull().all { it.ruleType != RuleType.NONE })
    }

    @Test
    fun `pathway band target is exact for a batch of 10 from scratch`() {
        // totalAfter=10 → min=ceil(300/100)=3, max=floor(400/100)=4, mid=4 → toAdd=4.
        val plans = HazardPlanner.planPathways(10, 0, 0, ScriptedRandomness())
        assertEquals(4, plans.count { it != null })
    }

    @Test
    fun `exit hazard ratio stays inside the band across batch sizes`() {
        for (batchSize in 1..16) {
            val plans = HazardPlanner.planExits(batchSize, 0, 0, ScriptedRandomness())
            val hazardous = plans.count { it != null }
            val minH = -Math.floorDiv(-25 * batchSize, 100) // ceil
            val maxH = 30 * batchSize / 100 // floor
            assertTrue(
                "batch $batchSize produced $hazardous hazards, band [$minH..$maxH]",
                hazardous in minOf(minH, maxH)..maxOf(minH, maxH),
            )
        }
    }

    @Test
    fun `pathway hazard ratio stays inside the band across batch sizes`() {
        for (batchSize in 1..16) {
            val plans = HazardPlanner.planPathways(batchSize, 0, 0, ScriptedRandomness())
            val hazardous = plans.count { it != null }
            val minH = -Math.floorDiv(-30 * batchSize, 100)
            val maxH = 40 * batchSize / 100
            assertTrue(
                "batch $batchSize produced $hazardous hazards, band [$minH..$maxH]",
                hazardous in minOf(minH, maxH)..maxOf(minH, maxH),
            )
        }
    }

    // ------------------------------------------------------------------
    // Existing counts (story-wide ratio across batches)
    // ------------------------------------------------------------------

    @Test
    fun `already at band ceiling adds nothing`() {
        // totalAfter=10 → band [3..3]; existingHazardous=3 already at target → nothing added.
        val plans = HazardPlanner.planExits(5, 5, 3, ScriptedRandomness())
        assertEquals(5, plans.size)
        assertTrue(plans.all { it == null })
    }

    @Test
    fun `below-ceiling existing count tops up to the band target`() {
        // totalAfter=10 → min=max=mid=3; existingHazardous=2 → exactly 1 more.
        val plans = HazardPlanner.planExits(5, 5, 2, ScriptedRandomness())
        assertEquals(1, plans.count { it != null })
    }

    @Test
    fun `existing hazardous above band target never removes or over-adds`() {
        // totalAfter=10, existingHazardous=5 (over target 3) → toAdd clamped to 0.
        val plans = HazardPlanner.planPathways(4, 6, 5, ScriptedRandomness())
        assertTrue(plans.all { it == null })
    }

    // ------------------------------------------------------------------
    // Kotlin-owned rule fields (LLM never sees these)
    // ------------------------------------------------------------------

    @Test
    fun `threshold rule fields follow demo conventions`() {
        // Single hazard (totalAfter=3 → target 1). roll 0.1 → THRESHOLD; onFail 0.2 → DAMAGE.
        val plans = HazardPlanner.planExits(3, 0, 0, ScriptedRandomness(0.1f, 0.2f))
        val plan = plans.filterNotNull().single()
        assertEquals(RuleType.THRESHOLD, plan.ruleType)
        assertTrue(plan.targetValue in 10..12)
        assertEquals(1, plan.attemptsRequired)
        assertEquals(DamageFormulas.FIXED_1D6, plan.damageFormula)
        assertEquals(OnFailBehaviors.DAMAGE, plan.onFailBehavior)
        assertTrue(plan.statUsed in StatType.entries)
    }

    @Test
    fun `countdown rule always blocks and demands 2-3 attempts`() {
        // roll 0.6 → COUNTDOWN; damage float 0.3 → FIXED_1D6.
        val plans = HazardPlanner.planExits(3, 0, 0, ScriptedRandomness(0.6f, 0.3f))
        val plan = plans.filterNotNull().single()
        assertEquals(RuleType.COUNTDOWN_THRESHOLD, plan.ruleType)
        assertTrue(plan.targetValue in 11..15)
        assertTrue(plan.attemptsRequired in 2..3)
        assertEquals(OnFailBehaviors.BLOCK, plan.onFailBehavior)
        assertTrue(plan.damageFormula in setOf(DamageFormulas.FIXED_1D6, DamageFormulas.FIXED_1D8))
    }

    @Test
    fun `closest to rule damages by miss distance`() {
        // roll 0.95 → CLOSEST_TO.
        val plans = HazardPlanner.planExits(3, 0, 0, ScriptedRandomness(0.95f))
        val plan = plans.filterNotNull().single()
        assertEquals(RuleType.CLOSEST_TO, plan.ruleType)
        assertTrue(plan.targetValue in 12..15)
        assertEquals(1, plan.attemptsRequired)
        assertEquals(DamageFormulas.DIFF_FROM_TARGET, plan.damageFormula)
        assertEquals(OnFailBehaviors.DAMAGE, plan.onFailBehavior)
    }

    @Test
    fun `no planned hazard is ever NONE`() {
        repeat(20) { seed ->
            val plans = HazardPlanner.planExits(12, 0, 0, ScriptedRandomness()) +
                HazardPlanner.planPathways(12, 0, 0, ScriptedRandomness())
            plans.filterNotNull().forEach { assertNotEquals(RuleType.NONE, it.ruleType) }
            assertTrue("seed $seed produced no hazards at all", plans.any { it != null })
        }
    }

    // ------------------------------------------------------------------
    // Entity attachment
    // ------------------------------------------------------------------

    @Test
    fun `withHazard copies the plan onto an exit and leaves the original alone`() {
        val plan = HazardPlan(
            ruleType = RuleType.THRESHOLD,
            statUsed = StatType.WISDOM,
            targetValue = 8,
            attemptsRequired = 1,
            damageFormula = DamageFormulas.FIXED_1D6,
            onFailBehavior = OnFailBehaviors.BLOCK,
        )
        val original = NodeExit(id = 1, storyId = 2, nodeId = 3, label = "Climb")
        val hazardous = original.withHazard(plan)

        assertEquals(RuleType.NONE, original.ruleType)
        assertNull(original.statUsed)
        assertEquals(RuleType.THRESHOLD, hazardous.ruleType)
        assertEquals(StatType.WISDOM, hazardous.statUsed)
        assertEquals(8, hazardous.targetValue)
        assertEquals(1, hazardous.attemptsRequired)
        assertEquals(DamageFormulas.FIXED_1D6, hazardous.damageFormula)
        assertEquals(OnFailBehaviors.BLOCK, hazardous.onFailBehavior)
        // Non-rule fields survive the copy.
        assertEquals(original.label, hazardous.label)
        assertEquals(original.nodeId, hazardous.nodeId)
        assertEquals(original.id, hazardous.id)
    }

    @Test
    fun `withHazard copies the plan onto a pathway`() {
        val plan = HazardPlan(
            ruleType = RuleType.CLOSEST_TO,
            statUsed = StatType.CHARISMA,
            targetValue = 10,
            attemptsRequired = 1,
            damageFormula = DamageFormulas.DIFF_FROM_TARGET,
            onFailBehavior = OnFailBehaviors.DAMAGE,
        )
        val hazardous = Pathway(id = 5, storyId = 2, fromNodeId = 3, toNodeId = 4).withHazard(plan)
        assertEquals(RuleType.CLOSEST_TO, hazardous.ruleType)
        assertEquals(StatType.CHARISMA, hazardous.statUsed)
        assertEquals(10, hazardous.targetValue)
        assertEquals(3, hazardous.fromNodeId)
        assertEquals(4, hazardous.toNodeId)
    }
}