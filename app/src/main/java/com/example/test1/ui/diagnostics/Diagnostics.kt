package com.example.test1.ui.diagnostics

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * In-memory failure journal behind the debug-only diagnostics drawer.
 *
 * Sarvam and Gemini failures are silent on the UI by design (the table
 * must never block on garnish or a flaky voice API), but they must stay
 * diagnosable: every swallowed failure is recorded here instead. Bounded
 * ring — the oldest entries fall off; nothing is ever persisted.
 */
object Diagnostics {

    private const val MAX_ENTRIES = 50

    data class Entry(val timestampMs: Long, val source: String, val message: String)

    private val _entries = MutableStateFlow<List<Entry>>(emptyList())

    /** Newest first — the drawer collects this. */
    val entries = _entries.asStateFlow()

    /** Log one swallowed failure. [message] null/blank degrades to "unknown". */
    fun record(source: String, message: String?) {
        val entry = Entry(
            timestampMs = System.currentTimeMillis(),
            source = source,
            message = message.orEmpty().ifBlank { "unknown" },
        )
        _entries.update { current -> (listOf(entry) + current).take(MAX_ENTRIES) }
    }

    fun clear() {
        _entries.value = emptyList()
    }
}