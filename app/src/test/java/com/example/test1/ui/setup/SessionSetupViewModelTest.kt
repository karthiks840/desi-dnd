package com.example.test1.ui.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pure form validation for the session setup table (no Android needed —
 * [SessionSetupViewModel.validate] is a companion helper).
 */
class SessionSetupViewModelTest {

    private fun validState() = SessionSetupUiState(
        seats = listOf(
            SeatUi(name = "Asha", classId = 1L),
            SeatUi(name = "Ravi", classId = 2L),
        ),
    )

    @Test
    fun `a fully filled two-seat form is valid`() {
        assertNull(SessionSetupViewModel.validate(validState()))
    }

    @Test
    fun `one seat is rejected`() {
        val state = validState().copy(seats = validState().seats.take(1))
        assertNotNull(SessionSetupViewModel.validate(state))
    }

    @Test
    fun `five seats are rejected`() {
        val state = validState().copy(
            seats = (1..5).map { SeatUi(name = "P$it", classId = it.toLong()) },
        )
        assertNotNull(SessionSetupViewModel.validate(state))
    }

    @Test
    fun `a blank player name is rejected`() {
        val state = validState().copy(
            seats = validState().seats.mapIndexed { i, seat ->
                if (i == 1) seat.copy(name = "  ") else seat
            },
        )
        assertNotNull(SessionSetupViewModel.validate(state))
    }

    @Test
    fun `a missing hero class is rejected`() {
        val state = validState().copy(
            seats = validState().seats.mapIndexed { i, seat ->
                if (i == 0) seat.copy(classId = null) else seat
            },
        )
        assertNotNull(SessionSetupViewModel.validate(state))
    }

    @Test
    fun `an unknown table language is rejected`() {
        val state = validState().copy(languageCode = "fr-FR")
        assertNotNull(SessionSetupViewModel.validate(state))
    }

    @Test
    fun `the default table language is offered in the picker`() {
        assertEquals(
            true,
            SessionSetupViewModel.LANGUAGE_OPTIONS.any { it.first == "en-IN" },
        )
    }

    @Test
    fun `seat bounds match the repository contract`() {
        // SessionRepository enforces 2..4 players; the form must agree.
        assertEquals(2, SessionSetupViewModel.MIN_SEATS)
        assertEquals(4, SessionSetupViewModel.MAX_SEATS)
    }
}