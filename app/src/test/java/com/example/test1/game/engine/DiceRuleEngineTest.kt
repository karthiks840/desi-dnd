package com.example.test1.game.engine

import com.example.test1.model.DamageFormulas
import com.example.test1.model.OnFailBehaviors
import com.example.test1.model.RuleType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deterministic tests for [DiceRuleEngine]. Uses [FakeDiceRoller] so every
 * assertion pins exact dice values and exact roller-call counts.
 */
class DiceRuleEngineTest {

    /**
     * Fake roller: hands out queued rolls in order and records every requested
     * die size. Throws if the engine rolls more dice than the test queued.
     */
    private class FakeDiceRoller(vararg rolls: Int) : DiceRoller {
        val requestedSides = mutableListOf<Int>()
        private val queue = ArrayDeque(rolls.toList())

        override fun roll(sides: Int): Int {
            requestedSides += sides
            check(queue.isNotEmpty()) { "Unexpected extra dice roll requested" }
            return queue.removeFirst()
        }
    }

    private fun attempt(
        ruleType: RuleType,
        statValue: Int = 3,
        targetValue: Int? = 8,
        attemptsRequired: Int = 1,
        damageFormula: String? = null,
        onFailBehavior: String? = null,
        currentProgress: Int = 0,
    ) = RuleAttempt(
        ruleType = ruleType,
        statUsed = "strength",
        statValue = statValue,
        targetValue = targetValue,
        attemptsRequired = attemptsRequired,
        damageFormula = damageFormula,
        onFailBehavior = onFailBehavior,
        currentProgress = currentProgress,
    )

    // ------------------------------------------------------------------
    // NONE
    // ------------------------------------------------------------------

    @Test
    fun `NONE rule skips the roller entirely`() {
        val roller = FakeDiceRoller()
        val outcome = DiceRuleEngine(roller).evaluate(attempt(RuleType.NONE))

        assertTrue(outcome.passed)
        assertTrue(outcome.cleared)
        assertEquals(0, outcome.damage)
        assertEquals(0, outcome.progress)
        assertTrue(outcome.summary.isNotBlank())
        assertTrue("NONE must not roll dice", roller.requestedSides.isEmpty())
    }

    // ------------------------------------------------------------------
    // THRESHOLD
    // ------------------------------------------------------------------

    @Test
    fun `THRESHOLD passes when roll plus stat reaches the target`() {
        val roller = FakeDiceRoller(4, 1) // 4 + 1 + 3 = 8 >= 8
        val outcome = DiceRuleEngine(roller).evaluate(attempt(RuleType.THRESHOLD, statValue = 3, targetValue = 8))

        assertTrue(outcome.passed)
        assertTrue(outcome.cleared)
        assertEquals(0, outcome.damage)
        assertEquals(listOf(CHECK_DIE_SIDES, CHECK_DIE_SIDES), roller.requestedSides)
    }

    @Test
    fun `THRESHOLD failure with DAMAGE behavior rolls the fixed damage die and proceeds`() {
        val roller = FakeDiceRoller(1, 2, 6) // check fails (1 + 2 + 2 = 5 < 8); d8 damage die comes up 6
        val outcome = DiceRuleEngine(roller).evaluate(
            attempt(
                RuleType.THRESHOLD,
                statValue = 2,
                targetValue = 8,
                damageFormula = DamageFormulas.FIXED_1D8,
                onFailBehavior = OnFailBehaviors.DAMAGE,
            )
        )

        assertFalse(outcome.passed)
        assertTrue("DAMAGE failure still lets the player proceed", outcome.cleared)
        assertEquals(6, outcome.damage)
        assertEquals(listOf(CHECK_DIE_SIDES, CHECK_DIE_SIDES, 8), roller.requestedSides)
    }

    @Test
    fun `THRESHOLD failure with BLOCK behavior deals no damage and does not clear`() {
        val roller = FakeDiceRoller(1, 2) // 1 + 2 + 2 = 5 < 8
        val outcome = DiceRuleEngine(roller).evaluate(
            attempt(
                RuleType.THRESHOLD,
                statValue = 2,
                targetValue = 8,
                damageFormula = DamageFormulas.FIXED_1D6,
                onFailBehavior = OnFailBehaviors.BLOCK,
            )
        )

        assertFalse(outcome.passed)
        assertFalse(outcome.cleared)
        assertEquals(0, outcome.damage)
        assertEquals("BLOCK must not roll a damage die", listOf(CHECK_DIE_SIDES, CHECK_DIE_SIDES), roller.requestedSides)
    }

    @Test
    fun `THRESHOLD failure with PROCEED behavior deals no damage but clears`() {
        val roller = FakeDiceRoller(1, 2)
        val outcome = DiceRuleEngine(roller).evaluate(
            attempt(
                RuleType.THRESHOLD,
                statValue = 2,
                targetValue = 8,
                damageFormula = DamageFormulas.FIXED_1D6,
                onFailBehavior = OnFailBehaviors.PROCEED,
            )
        )

        assertFalse(outcome.passed)
        assertTrue(outcome.cleared)
        assertEquals(0, outcome.damage)
    }

    @Test
    fun `THRESHOLD failure with null onFailBehavior defaults to BLOCK`() {
        val roller = FakeDiceRoller(1, 2)
        val outcome = DiceRuleEngine(roller).evaluate(
            attempt(
                RuleType.THRESHOLD,
                statValue = 2,
                targetValue = 8,
                damageFormula = DamageFormulas.FIXED_1D6,
                onFailBehavior = null,
            )
        )

        assertFalse(outcome.passed)
        assertFalse("Null behavior must default to BLOCK", outcome.cleared)
        assertEquals(0, outcome.damage)
    }

    // ------------------------------------------------------------------
    // COUNTDOWN_THRESHOLD
    // ------------------------------------------------------------------

    @Test
    fun `COUNTDOWN pass advances progress without clearing before attemptsRequired`() {
        val roller = FakeDiceRoller(4, 1) // 4 + 1 + 3 = 8 >= 8
        val outcome = DiceRuleEngine(roller).evaluate(
            attempt(RuleType.COUNTDOWN_THRESHOLD, statValue = 3, targetValue = 8, attemptsRequired = 2)
        )

        assertTrue(outcome.passed)
        assertFalse(outcome.cleared)
        assertEquals(1, outcome.progress)
        assertEquals(0, outcome.damage)
    }

    @Test
    fun `COUNTDOWN clears once progress reaches attemptsRequired`() {
        val roller = FakeDiceRoller(4, 1)
        val outcome = DiceRuleEngine(roller).evaluate(
            attempt(
                RuleType.COUNTDOWN_THRESHOLD,
                statValue = 3,
                targetValue = 8,
                attemptsRequired = 2,
                currentProgress = 1,
            )
        )

        assertTrue(outcome.passed)
        assertTrue(outcome.cleared)
        assertEquals(2, outcome.progress)
    }

    @Test
    fun `COUNTDOWN failure does not advance progress`() {
        val roller = FakeDiceRoller(1, 2) // 1 + 2 + 2 = 5 < 8
        val outcome = DiceRuleEngine(roller).evaluate(
            attempt(
                RuleType.COUNTDOWN_THRESHOLD,
                statValue = 2,
                targetValue = 8,
                attemptsRequired = 2,
                currentProgress = 1,
            )
        )

        assertFalse(outcome.passed)
        assertFalse(outcome.cleared)
        assertEquals("Failure must not advance progress", 1, outcome.progress)
    }

    @Test
    fun `COUNTDOWN with attemptsRequired below one is treated as one`() {
        val roller = FakeDiceRoller(4, 1)
        val outcome = DiceRuleEngine(roller).evaluate(
            attempt(RuleType.COUNTDOWN_THRESHOLD, statValue = 3, targetValue = 8, attemptsRequired = 0)
        )

        assertTrue(outcome.cleared)
        assertEquals(1, outcome.progress)
    }

    // ------------------------------------------------------------------
    // CLOSEST_TO
    // ------------------------------------------------------------------

    @Test
    fun `CLOSEST_TO exact hit deals zero damage and clears`() {
        val roller = FakeDiceRoller(2, 3) // 2 + 3 + 5 = 10 == target 10
        val outcome = DiceRuleEngine(roller).evaluate(
            attempt(RuleType.CLOSEST_TO, statValue = 5, targetValue = 10)
        )

        assertTrue(outcome.passed)
        assertTrue(outcome.cleared)
        assertEquals(0, outcome.damage)
    }

    @Test
    fun `CLOSEST_TO miss with DAMAGE behavior applies the absolute difference`() {
        val roller = FakeDiceRoller(1, 1) // 1 + 1 + 4 = 6, |6 - 10| = 4
        val outcome = DiceRuleEngine(roller).evaluate(
            attempt(
                RuleType.CLOSEST_TO,
                statValue = 4,
                targetValue = 10,
                damageFormula = DamageFormulas.DIFF_FROM_TARGET,
                onFailBehavior = OnFailBehaviors.DAMAGE,
            )
        )

        assertFalse(outcome.passed)
        assertTrue(outcome.cleared)
        assertEquals(4, outcome.damage)
        assertEquals(listOf(CHECK_DIE_SIDES, CHECK_DIE_SIDES), roller.requestedSides)
    }

    @Test
    fun `CLOSEST_TO miss with BLOCK behavior deals no damage and does not clear`() {
        val roller = FakeDiceRoller(1, 1)
        val outcome = DiceRuleEngine(roller).evaluate(
            attempt(
                RuleType.CLOSEST_TO,
                statValue = 4,
                targetValue = 10,
                onFailBehavior = OnFailBehaviors.BLOCK,
            )
        )

        assertFalse(outcome.passed)
        assertFalse(outcome.cleared)
        assertEquals(0, outcome.damage)
    }

    // ------------------------------------------------------------------
    // Malformed rules
    // ------------------------------------------------------------------

    @Test
    fun `null targetValue degrades to an automatic pass without rolling`() {
        val roller = FakeDiceRoller()
        for (ruleType in listOf(RuleType.THRESHOLD, RuleType.COUNTDOWN_THRESHOLD, RuleType.CLOSEST_TO)) {
            val outcome = DiceRuleEngine(roller).evaluate(attempt(ruleType, targetValue = null))
            assertTrue("$ruleType with null target must auto-pass", outcome.passed)
            assertTrue(outcome.cleared)
            assertEquals(0, outcome.damage)
        }
        assertTrue("Malformed rules must not roll dice", roller.requestedSides.isEmpty())
    }

    // ------------------------------------------------------------------
    // Player-supplied rolls (evaluateWithRoll)
    // ------------------------------------------------------------------

    @Test
    fun `evaluateWithRoll judges player dice for THRESHOLD without rolling`() {
        val roller = FakeDiceRoller()
        val outcome = DiceRuleEngine(roller).evaluateWithRoll(
            attempt(RuleType.THRESHOLD, statValue = 3, targetValue = 8),
            dice = listOf(4, 1), // 4 + 1 + 3 = 8 >= 8
        )

        assertTrue(outcome.passed)
        assertTrue(outcome.cleared)
        assertEquals(0, outcome.damage)
        assertTrue("Player-supplied rolls must never be re-rolled", roller.requestedSides.isEmpty())
    }

    @Test
    fun `evaluateWithRoll failure with DAMAGE behavior still rolls the damage die`() {
        val roller = FakeDiceRoller(5)
        val outcome = DiceRuleEngine(roller).evaluateWithRoll(
            attempt(
                RuleType.THRESHOLD,
                statValue = 1,
                targetValue = 8,
                damageFormula = DamageFormulas.FIXED_1D6,
                onFailBehavior = OnFailBehaviors.DAMAGE,
            ),
            dice = listOf(1, 2), // 1 + 2 + 1 = 4 < 8; the d6 damage die comes up 5
        )

        assertFalse(outcome.passed)
        assertTrue(outcome.cleared)
        assertEquals(5, outcome.damage)
        assertEquals(listOf(6), roller.requestedSides)
    }

    @Test
    fun `evaluateWithRoll NONE rule passes without touching the roller`() {
        val roller = FakeDiceRoller()
        val outcome = DiceRuleEngine(roller).evaluateWithRoll(attempt(RuleType.NONE), dice = listOf(6, 6))

        assertTrue(outcome.passed)
        assertTrue(outcome.cleared)
        assertEquals(0, outcome.damage)
        assertTrue(roller.requestedSides.isEmpty())
    }

    @Test
    fun `evaluateWithRoll rejects a wrong die count`() {
        val result = runCatching {
            DiceRuleEngine(FakeDiceRoller()).evaluateWithRoll(attempt(RuleType.THRESHOLD), dice = listOf(3))
        }
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `evaluateWithRoll rejects out-of-range dice`() {
        val result = runCatching {
            DiceRuleEngine(FakeDiceRoller()).evaluateWithRoll(attempt(RuleType.THRESHOLD), dice = listOf(0, 7))
        }
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun `check summary shows the 2d6 breakdown`() {
        val outcome = DiceRuleEngine(FakeDiceRoller(4, 1)).evaluate(
            attempt(RuleType.THRESHOLD, statValue = 3, targetValue = 8),
        )

        assertTrue("Summary must show both dice: ${outcome.summary}", outcome.summary.contains("2d6=4+1"))
        assertTrue("Summary must show total vs target: ${outcome.summary}", outcome.summary.contains("= 8 vs 8"))
    }

    // ------------------------------------------------------------------
    // rollDamage vocabulary
    // ------------------------------------------------------------------

    @Test
    fun `rollDamage maps fixed formulas to the right die sizes`() {
        val roller = FakeDiceRoller(3, 5, 7)
        val engine = DiceRuleEngine(roller)

        assertEquals(3, engine.rollDamage(DamageFormulas.FIXED_1D6))
        assertEquals(5, engine.rollDamage(DamageFormulas.FIXED_1D8))
        assertEquals(7, engine.rollDamage(DamageFormulas.FIXED_1D12))
        assertEquals(listOf(6, 8, 12), roller.requestedSides)
    }

    @Test
    fun `rollDamage returns zero for null unknown and target-diff formulas without rolling`() {
        val roller = FakeDiceRoller()
        val engine = DiceRuleEngine(roller)

        assertEquals(0, engine.rollDamage(null))
        assertEquals(0, engine.rollDamage("SOMETHING_ELSE"))
        assertEquals("DIFF_FROM_TARGET needs a target and is handled in evaluate()", 0, engine.rollDamage(DamageFormulas.DIFF_FROM_TARGET))
        assertTrue(roller.requestedSides.isEmpty())
    }

    // ------------------------------------------------------------------
    // DefaultDiceRoller bounds
    // ------------------------------------------------------------------

    @Test
    fun `DefaultDiceRoller stays within inclusive bounds over many rolls`() {
        val roller = DefaultDiceRoller()
        for (sides in listOf(6, 8, 12)) {
            val rolls = (1..20_000).map { roller.roll(sides) }
            assertTrue("rolls must stay within 1..$sides", rolls.all { it in 1..sides })
            assertTrue("dice must not be constant for 1..$sides", rolls.toSet().size > 1)
        }
    }
}
