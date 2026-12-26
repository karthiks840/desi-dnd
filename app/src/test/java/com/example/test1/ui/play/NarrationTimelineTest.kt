package com.example.test1.ui.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Word-timing approximation for TTS playback highlighting. Bulbul returns
 * no timestamps, so the timeline weights words by length (plus punctuation
 * pauses) and scales them to the measured clip duration. Pure Kotlin.
 */
class NarrationTimelineTest {

    @Test
    fun `blank text or non-positive duration yields no words`() {
        assertTrue(NarrationTimeline.words("", 5_000).isEmpty())
        assertTrue(NarrationTimeline.words("   ", 5_000).isEmpty())
        assertTrue(NarrationTimeline.words("hello there", 0).isEmpty())
        assertTrue(NarrationTimeline.words("hello there", -1).isEmpty())
    }

    @Test
    fun `words cover the text contiguously and span the whole duration`() {
        val text = "The road bends and the river speaks."
        val words = NarrationTimeline.words(text, 4_000)

        // Every token appears exactly once, in order.
        assertEquals(
            text.split(" ").filter { it.isNotBlank() },
            words.map { it.text },
        )
        // Character ranges point back at the source text.
        words.forEach { word ->
            assertEquals(word.text, text.substring(word.startChar, word.endChar))
        }
        assertEquals(0, words.first().startMs)
        assertEquals(4_000, words.last().endMs)
    }

    @Test
    fun `longer words hold the highlight longer`() {
        val words = NarrationTimeline.words("a bb ccc", 3_000)
        val durations = words.map { it.endMs - it.startMs }
        assertTrue(durations[0] < durations[1])
        assertTrue(durations[1] < durations[2])
    }

    @Test
    fun `punctuation adds a pause to the word that carries it`() {
        val words = NarrationTimeline.words("go. run", 4_000)
        val go = words[0]
        val run = words[1]
        // "go." carries a full-stop pause, so it outlasts the plain "run".
        assertTrue(go.endMs - go.startMs > run.endMs - run.startMs)
    }

    @Test
    fun `active word index tracks elapsed time`() {
        val words = NarrationTimeline.words("one two three", 3_000)
        assertEquals(-1, NarrationTimeline.activeWordIndex(emptyList(), 0))
        assertEquals(0, NarrationTimeline.activeWordIndex(words, 0))
        assertEquals(1, NarrationTimeline.activeWordIndex(words, 1_100))
        assertEquals(2, NarrationTimeline.activeWordIndex(words, 2_999))
        // Past the end the last word keeps the highlight.
        assertEquals(2, NarrationTimeline.activeWordIndex(words, 5_000))
    }
}