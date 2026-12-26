package com.example.test1.ui.play

/**
 * Word-level timing estimate for a narration clip.
 *
 * Sarvam's bulbul TTS returns plain audio only — no word timestamps — so we
 * estimate when each word is spoken: every word is weighted by its character
 * count (plus a pause penalty for trailing punctuation), and the weights are
 * scaled to the clip's total duration measured from the WAV. The estimate is
 * smooth enough for karaoke-style highlighting; exact sync is not required.
 */
object NarrationTimeline {

    /** One spoken word: its character range in the source text, its time range in ms. */
    data class Word(
        val text: String,
        val startChar: Int,
        val endChar: Int,
        val startMs: Int,
        val endMs: Int,
    )

    private val TokenPattern = Regex("\\S+")

    /**
     * Splits [text] into spoken words spread across [totalDurationMs]. Returns
     * an empty list for blank text or a non-positive duration (nothing to
     * highlight, nothing to play).
     */
    fun words(text: String, totalDurationMs: Long): List<Word> {
        if (text.isBlank() || totalDurationMs <= 0) return emptyList()
        val matches = TokenPattern.findAll(text).toList()
        if (matches.isEmpty()) return emptyList()

        val weights = matches.map { it.value.length.toLong() + trailingPause(it.value) }
        val totalWeight = weights.sum().coerceAtLeast(1L)

        var cursorMs = 0L
        var consumedWeight = 0L
        return matches.mapIndexed { index, match ->
            consumedWeight += weights[index]
            val endMs = (consumedWeight * totalDurationMs / totalWeight)
                .toInt()
                .coerceAtMost(totalDurationMs.toInt())
            val word = Word(
                text = match.value,
                startChar = match.range.first,
                endChar = match.range.last + 1,
                startMs = cursorMs.toInt(),
                endMs = endMs,
            )
            cursorMs = endMs.toLong()
            word
        }
    }

    /** Index of the word being spoken at [elapsedMs]; -1 when there are no words. */
    fun activeWordIndex(words: List<Word>, elapsedMs: Long): Int {
        if (words.isEmpty()) return -1
        val index = words.indexOfFirst { elapsedMs < it.endMs }
        return if (index == -1) words.lastIndex else index
    }

    /**
     * Extra weight (in "character" units) that a trailing punctuation mark
     * costs: the voice pauses after commas and much longer after a full stop,
     * exclamation or question mark, so those words hold the highlight longer.
     */
    private fun trailingPause(word: String): Long = when {
        word.endsWith('.') || word.endsWith('!') || word.endsWith('?') -> 4L
        word.endsWith(',') || word.endsWith(';') || word.endsWith(':') -> 2L
        else -> 0L
    }
}