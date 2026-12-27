package com.example.test1.ui.play

import com.example.test1.game.turn.RollStage
import com.example.test1.model.RuleType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure Play Table helpers — subtitle derivation, pass-and-play rotation and
 * hazard gating. No Android, no Room: everything here is deterministic.
 */
class PlayTableLogicTest {

    // ------------------------------------------------------------- subtitle

    @Test
    fun `subtitle takes the first sentence`() {
        val narration = "The gate groans open. Dust rains down. Beyond lies the courtyard."
        assertEquals("The gate groans open.", PlayTableLogic.subtitleFor(narration))
    }

    @Test
    fun `subtitle keeps exclamation and question endings`() {
        assertEquals("Hold your breath!", PlayTableLogic.subtitleFor("Hold your breath! Then jump."))
        assertEquals("Which door?", PlayTableLogic.subtitleFor("Which door? Choose wisely."))
    }

    @Test
    fun `subtitle truncates long first sentences with an ellipsis`() {
        val long = "A".repeat(200)
        val subtitle = PlayTableLogic.subtitleFor(long, maxChars = 50)
        assertEquals(50, subtitle.length)
        assertTrue(subtitle.endsWith("…"))
    }

    @Test
    fun `subtitle of blank narration is empty`() {
        assertEquals("", PlayTableLogic.subtitleFor("   "))
        assertEquals("", PlayTableLogic.subtitleFor(""))
    }

    @Test
    fun `single sentence without terminator passes through`() {
        assertEquals("No period here", PlayTableLogic.subtitleFor("No period here"))
    }

    // ---------------------------------------------------------- nextSpeaker

    @Test
    fun `nextSpeaker rotates through the seat order`() {
        val alive = listOf(1L, 2L, 3L)
        assertEquals(2L, PlayTableLogic.nextSpeaker(1L, alive))
        assertEquals(3L, PlayTableLogic.nextSpeaker(2L, alive))
    }

    @Test
    fun `nextSpeaker wraps around the end`() {
        val alive = listOf(1L, 2L, 3L)
        assertEquals(1L, PlayTableLogic.nextSpeaker(3L, alive))
    }

    @Test
    fun `nextSpeaker skips dead players`() {
        // Seat 2 is dead; after 1 the next living speaker is 3.
        val alive = listOf(1L, 3L)
        assertEquals(3L, PlayTableLogic.nextSpeaker(1L, alive))
        assertEquals(1L, PlayTableLogic.nextSpeaker(3L, alive))
    }

    @Test
    fun `nextSpeaker hands the table to the first living player when the current one is unknown or dead`() {
        val alive = listOf(2L, 3L)
        assertEquals(2L, PlayTableLogic.nextSpeaker(99L, alive)) // unknown
        assertEquals(2L, PlayTableLogic.nextSpeaker(null, alive)) // nobody yet
        assertEquals(2L, PlayTableLogic.nextSpeaker(1L, alive)) // dead seat
    }

    @Test
    fun `nextSpeaker returns null when nobody is alive`() {
        assertNull(PlayTableLogic.nextSpeaker(1L, emptyList()))
    }

    @Test
    fun `firstSpeaker is the first living player`() {
        assertEquals(2L, PlayTableLogic.firstSpeaker(listOf(2L, 3L)))
        assertNull(PlayTableLogic.firstSpeaker(emptyList()))
    }

    // -------------------------------------------------------- hazard gating

    @Test
    fun `hazard never appears for a NONE exit even with a pathway`() {
        // A linked pathway rule can only upgrade a real exit rule, never invent one.
        assertNull(PlayTableLogic.hazardRuleType(RuleType.NONE, RuleType.THRESHOLD))
        assertNull(PlayTableLogic.hazardRuleType(RuleType.NONE, null))
    }

    @Test
    fun `exit rule applies when no pathway exists`() {
        assertEquals(RuleType.THRESHOLD, PlayTableLogic.hazardRuleType(RuleType.THRESHOLD, null))
    }

    @Test
    fun `exit rule applies when the pathway has no rule of its own`() {
        assertEquals(
            RuleType.COUNTDOWN_THRESHOLD,
            PlayTableLogic.hazardRuleType(RuleType.COUNTDOWN_THRESHOLD, RuleType.NONE),
        )
    }

    @Test
    fun `linked pathway rule wins when it is real`() {
        assertEquals(
            RuleType.CLOSEST_TO,
            PlayTableLogic.hazardRuleType(RuleType.THRESHOLD, RuleType.CLOSEST_TO),
        )
    }

    // ------------------------------------------------------------- roll prompt

    @Test
    fun `exit roll prompt names the hero stat and DC`() {
        assertEquals(
            "Arjun — Strength check, DC 15. Roll the dice.",
            PlayTableLogic.rollPrompt("Arjun", "strength", 15, RollStage.EXIT),
        )
    }

    @Test
    fun `pathway roll prompt warns the trial lives on the linked path`() {
        assertEquals(
            "Arjun — the path holds a trial: Wisdom check, DC 12. Roll the dice.",
            PlayTableLogic.rollPrompt("Arjun", "wisdom", 12, RollStage.PATHWAY),
        )
    }

    @Test
    fun `roll prompt is a pure template — same inputs, same words`() {
        val first = PlayTableLogic.rollPrompt("Arjun", "charisma", 11, RollStage.EXIT)
        val second = PlayTableLogic.rollPrompt("Arjun", "charisma", 11, RollStage.EXIT)
        assertEquals(first, second)
    }
}