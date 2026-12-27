package com.example.test1.ui.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The retained-roll snapshot: the total is always the app's own arithmetic
 * (d1 + d2 + stat modifier) over the genuine settled faces — never a
 * re-roll, never a re-derivation from anything but the record itself.
 */
class DiceRollRecordTest {

    @Test
    fun `total sums both faces and the stat modifier`() {
        val roll = DiceRollRecord(
            turnNumber = 3,
            challengeId = 11L,
            statLabel = "martial prowess",
            statValue = 3,
            faces = 4 to 5,
            targetValue = 13,
        )
        assertEquals(12, roll.total)
    }

    @Test
    fun `total handles negative stat modifiers`() {
        val roll = DiceRollRecord(
            turnNumber = null,
            challengeId = 12L,
            statLabel = "grace",
            statValue = -1,
            faces = 1 to 1,
            targetValue = 10,
        )
        assertEquals(1, roll.total)
    }

    @Test
    fun `turn number starts null until the turn commits`() {
        val roll = DiceRollRecord(
            turnNumber = null,
            challengeId = 13L,
            statLabel = "wit",
            statValue = 2,
            faces = 6 to 6,
            targetValue = 14,
        )
        assertNull(roll.turnNumber)
        assertEquals(roll.copy(turnNumber = 7).turnNumber, 7)
    }
}