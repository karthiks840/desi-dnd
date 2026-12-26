package com.example.test1.game.generation

import com.example.test1.data.remote.SarvamException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [GenerationParser]: the defensive layer between raw
 * sarvam-105b output and Room. Prose/fences must be stripped; anything that
 * would let a broken blueprint through must throw
 * [SarvamException.MalformedResponseException].
 */
class GenerationParserTest {

    private companion object {
        const val SPINE_OK = """
            {
              "setting": "The Naimisha forest",
              "backstory": "A lamp went out.",
              "nodes": [
                {"title": "Bank of the Sarayu", "sceneDescription": "Dawn mist.", "nodeType": "OPENING",
                 "exits": [{"label": "Follow the deer trail", "physicalCue": "walk on", "triggerKeywords": ["trail", "deer"], "toNodeIndex": 1}]},
                {"title": "The Crooked Banyan", "nodeType": "CHALLENGE",
                 "exits": [{"label": "Climb the banyan", "toNodeIndex": 2}]},
                {"title": "The Dark Shrine", "nodeType": "FINALE", "exits": []}
              ]
            }
        """

        const val FILL_OK = """
            {
              "obstacles": [{"name": "Vine curtain", "description": "Thick vines.", "obstacleType": "PHYSICAL"}],
              "nodes": [
                {"title": "Hidden Glade", "sceneDescription": "Fireflies.", "nodeType": "DISCOVERY",
                 "treasures": [{"name": "Naimisha Ember", "description": "Warm.", "itemType": "ARTIFACT", "effect": "restores 2 HP"}],
                 "exits": [
                   {"label": "Deeper in", "toNodeIndex": -1, "obstacleIndex": 0},
                   {"label": "Back out", "toNodeIndex": -1}
                 ]},
                {"title": "Root Hollow", "nodeType": "REST", "exits": [{"label": "Onward", "toNodeIndex": -1}]}
              ]
            }
        """
    }

    // ------------------------------------------------------------------
    // Extraction: fences + prose
    // ------------------------------------------------------------------

    @Test
    fun `extracts json from markdown fences`() {
        val raw = "```json\n$SPINE_OK\n```"
        val payload = GenerationParser.parseSpine(raw)
        assertEquals(3, payload.nodes.size)
    }

    @Test
    fun `extracts json surrounded by prose`() {
        val raw = "Sure! Here is the blueprint you asked for:\n$SPINE_OK\nLet me know if you want changes."
        val payload = GenerationParser.parseSpine(raw)
        assertEquals("The Naimisha forest", payload.setting)
    }

    @Test
    fun `prose without any json object is malformed`() {
        assertThrows(SarvamException.MalformedResponseException::class.java) {
            GenerationParser.parseSpine("I'm sorry, I cannot generate a story right now.")
        }
    }

    @Test
    fun `empty response is malformed`() {
        assertThrows(SarvamException.MalformedResponseException::class.java) {
            GenerationParser.parseFill("   ")
        }
    }

    // ------------------------------------------------------------------
    // Spine validation
    // ------------------------------------------------------------------

    @Test
    fun `valid spine parses with enums and exits intact`() {
        val payload = GenerationParser.parseSpine(SPINE_OK)
        assertEquals(3, payload.nodes.size)
        assertEquals("OPENING", payload.nodes[0].nodeType)
        assertEquals(1, payload.nodes[0].exits.single().toNodeIndex)
        assertEquals(listOf("trail", "deer"), payload.nodes[0].exits.single().triggerKeywords)
    }

    @Test
    fun `unknown enum value is malformed`() {
        val raw = SPINE_OK.replace("\"OPENING\"", "\"MYSTERY\"")
        assertThrows(SarvamException.MalformedResponseException::class.java) {
            GenerationParser.parseSpine(raw)
        }
    }

    @Test
    fun `enum matching is case-insensitive`() {
        val raw = SPINE_OK.replace("\"OPENING\"", "\"opening\"")
        val payload = GenerationParser.parseSpine(raw)
        assertEquals("opening", payload.nodes[0].nodeType) // raw string kept; validator accepts it
    }

    @Test
    fun `out-of-range toNodeIndex is malformed`() {
        val raw = SPINE_OK.replace("\"toNodeIndex\": 1", "\"toNodeIndex\": 9")
        assertThrows(SarvamException.MalformedResponseException::class.java) {
            GenerationParser.parseSpine(raw)
        }
    }

    @Test
    fun `self-referencing exit is malformed`() {
        // node 1's exit points back at node 1 itself.
        val raw = """
            {"nodes": [
              {"title": "A", "nodeType": "OPENING", "exits": [{"label": "x", "toNodeIndex": 1}]},
              {"title": "B", "nodeType": "CHALLENGE", "exits": [{"label": "y", "toNodeIndex": 1}]}
            ]}
        """.trimIndent()
        assertThrows(SarvamException.MalformedResponseException::class.java) {
            GenerationParser.parseSpine(raw)
        }
    }

    @Test
    fun `missing onward exit is malformed`() {
        // node 0 has no exit to node 1.
        val raw = """
            {"nodes": [
              {"title": "A", "nodeType": "OPENING", "exits": []},
              {"title": "B", "nodeType": "FINALE", "exits": []}
            ]}
        """.trimIndent()
        assertThrows(SarvamException.MalformedResponseException::class.java) {
            GenerationParser.parseSpine(raw)
        }
    }

    @Test
    fun `too many spine nodes is malformed`() {
        val nodes = (1..9).joinToString(",") {
            """{"title": "N$it", "nodeType": "CHALLENGE", "exits": [{"label": "x", "toNodeIndex": ${it % 9}}]}"""
        }
        assertThrows(SarvamException.MalformedResponseException::class.java) {
            GenerationParser.parseSpine("""{"nodes": [$nodes]}""")
        }
    }

    @Test
    fun `blank title is malformed`() {
        val raw = """{"nodes": [{"title": "  ", "nodeType": "OPENING", "exits": []}]}"""
        assertThrows(SarvamException.MalformedResponseException::class.java) {
            GenerationParser.parseSpine(raw)
        }
    }

    @Test
    fun `missing required field is malformed`() {
        // exits[].toNodeIndex absent
        val raw = """{"nodes": [{"title": "A", "nodeType": "OPENING", "exits": [{"label": "x"}]}]}"""
        assertThrows(SarvamException.MalformedResponseException::class.java) {
            GenerationParser.parseSpine(raw)
        }
    }

    @Test
    fun `wrong json type is malformed`() {
        val raw = """{"nodes": "not-a-list"}"""
        assertThrows(SarvamException.MalformedResponseException::class.java) {
            GenerationParser.parseSpine(raw)
        }
    }

    // ------------------------------------------------------------------
    // Fill validation
    // ------------------------------------------------------------------

    @Test
    fun `valid fill parses with -1 onward exits`() {
        val payload = GenerationParser.parseFill(FILL_OK)
        assertEquals(1, payload.obstacles.size)
        assertEquals(2, payload.nodes.size)
        assertEquals(-1, payload.nodes[0].exits[0].toNodeIndex)
        assertEquals(0, payload.nodes[0].exits[0].obstacleIndex)
        assertEquals(-1, payload.nodes[0].exits[1].obstacleIndex) // default
    }

    @Test
    fun `fill onward index out of range is malformed`() {
        val raw = FILL_OK.replace("\"toNodeIndex\": -1", "\"toNodeIndex\": 5")
        assertThrows(SarvamException.MalformedResponseException::class.java) {
            GenerationParser.parseFill(raw)
        }
    }

    @Test
    fun `fill obstacle index out of range is malformed`() {
        val raw = FILL_OK.replace("\"obstacleIndex\": 0", "\"obstacleIndex\": 3")
        assertThrows(SarvamException.MalformedResponseException::class.java) {
            GenerationParser.parseFill(raw)
        }
    }

    @Test
    fun `fill unknown obstacle type is malformed`() {
        val raw = FILL_OK.replace("\"PHYSICAL\"", "\"ELDRITCH\"")
        assertThrows(SarvamException.MalformedResponseException::class.java) {
            GenerationParser.parseFill(raw)
        }
    }

    @Test
    fun `fill with empty node list is malformed`() {
        assertThrows(SarvamException.MalformedResponseException::class.java) {
            GenerationParser.parseFill("""{"nodes": []}""")
        }
    }

    @Test
    fun `fill with too many sub nodes is malformed`() {
        val nodes = (1..5).joinToString(",") {
            """{"title": "S$it", "nodeType": "CHALLENGE", "exits": []}"""
        }
        assertThrows(SarvamException.MalformedResponseException::class.java) {
            GenerationParser.parseFill("""{"nodes": [$nodes]}""")
        }
    }

    @Test
    fun `extra unknown keys are tolerated`() {
        val raw = """
            {"unexpectedTop": 1, "nodes": [{"title": "A", "nodeType": "OPENING", "futureField": true, "exits": []}]}
        """.trimIndent()
        val payload = GenerationParser.parseSpine(raw)
        assertEquals(1, payload.nodes.size)
        assertTrue(payload.nodes[0].title == "A")
    }
}