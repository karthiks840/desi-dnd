package com.jt.dnd.ui.dmprofile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract tests for the curated preset set: three voices, unique ids, and
 * the default id pointing at the first preset (the store seeds with ALL and
 * falls back to DEFAULT_ID when nothing valid is stored).
 */
class DmProfilePresetsTest {

    @Test
    fun `three curated presets ship with unique ids and builtin flags`() {
        assertEquals(3, DmProfilePresets.ALL.size)
        assertEquals(3, DmProfilePresets.ALL.map { it.id }.distinct().size)
        assertTrue("presets must be marked builtin (read-only)", DmProfilePresets.ALL.all { it.builtin })
        assertTrue("every preset needs usable style notes", DmProfilePresets.ALL.all { it.styleNotes.isNotBlank() })
    }

    @Test
    fun `the default preset is the first one`() {
        assertEquals(DmProfilePresets.DEFAULT_ID, DmProfilePresets.ALL.first().id)
    }
}
