package com.example.test1.ui.play

import com.example.test1.game.turn.RollStage
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The pure half of the Sutradhar's face: which expression the turn phase
 * earns, and how a real audio amplitude becomes a mouth opening. The
 * Canvas drawing itself is device territory — these helpers decide what
 * it draws.
 */
class DmFaceTest {

    @Test
    fun `idle phase rests`() {
        assertEquals(DmFaceState.Idle, dmFaceState(TurnPhase.Idle, speaking = false))
    }

    @Test
    fun `listening opens the face to the mic`() {
        assertEquals(DmFaceState.Listening, dmFaceState(TurnPhase.Listening, speaking = false))
    }

    @Test
    fun `processing and awaiting roll think`() {
        assertEquals(DmFaceState.Thinking, dmFaceState(TurnPhase.Processing, speaking = false))
        val awaiting = TurnPhase.AwaitingRoll(
            challengeId = 1L,
            heroName = "Arjuna",
            statLabel = "AGI",
            statValue = 14,
            targetValue = 12,
            stage = RollStage.EXIT,
            prompt = "Arjuna — AGI check, DC 12.",
        )
        assertEquals(DmFaceState.Thinking, dmFaceState(awaiting, speaking = false))
    }

    @Test
    fun `reprompt and failure stay worried`() {
        assertEquals(DmFaceState.Concerned, dmFaceState(TurnPhase.Reprompt("once more"), speaking = false))
        assertEquals(DmFaceState.Concerned, dmFaceState(TurnPhase.Failed("the thread snapped", false), speaking = false))
    }

    @Test
    fun `a spoken clip makes the face talk`() {
        val spoken = TurnPhase.Spoken("once upon a time", "", null, null)
        assertEquals(DmFaceState.Speaking, dmFaceState(spoken, speaking = true))
    }

    @Test
    fun `worry outranks speech — the face stays concerned while it apologises`() {
        assertEquals(DmFaceState.Concerned, dmFaceState(TurnPhase.Reprompt("once more"), speaking = true))
        assertEquals(DmFaceState.Concerned, dmFaceState(TurnPhase.Failed("the thread snapped", true), speaking = true))
    }

    @Test
    fun `mouth target floors silence and clamps the roar`() {
        assertEquals(0f, mouthTargetFor(0f), 1e-6f)
        assertEquals(0f, mouthTargetFor(0.02f), 1e-6f) // under the floor
        assertEquals(0.22f, mouthTargetFor(0.1f), 1e-4f) // 0.1 * 3.2 - 0.1
        assertEquals(1f, mouthTargetFor(2f), 1e-6f) // clamped
    }

    @Test
    fun `mouth target crosses zero exactly at the floor`() {
        // amplitude * GAIN == FLOOR -> 0 (GAIN 3.2, FLOOR 0.10).
        assertEquals(0f, mouthTargetFor(0.1f / 3.2f), 1e-6f)
    }
}
