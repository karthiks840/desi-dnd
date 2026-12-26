package com.example.test1.game.generation

import com.example.test1.model.ItemType
import com.example.test1.model.NodeType
import com.example.test1.model.ObstacleType
import com.example.test1.model.RuleType
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Defensive parser for world-generator output.
 *
 * sarvam-105b is told to return strict JSON, but models drift: prose around
 * the object, markdown fences, unknown fields, missing keys, wrong types,
 * out-of-range index references. Anything that would let a broken blueprint
 * reach Room is rejected here with
 * [SarvamException.MalformedResponseException] so the worker can retry the
 * job instead of persisting garbage.
 */
object GenerationParser {

    const val MAX_SPINE_NODES = 8
    const val MIN_SPINE_NODES = 1
    const val MAX_EXITS_PER_NODE = 4
    const val MAX_SUB_NODES = 4
    const val MAX_TREASURES_PER_NODE = 3
    const val MAX_OBSTACLES = 2

    /**
     * Lenient about *extra* keys (APIs evolve), strict about *structure*:
     * missing required fields, wrong types and malformed JSON all throw.
     */
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        coerceInputValues = true
        explicitNulls = false
    }

    // -----------------------------------------------------------------------
    // Spine
    // -----------------------------------------------------------------------

    fun parseSpine(raw: String): SpinePayload {
        val payload = decode<SpinePayload>(raw, "spine")
        try {
            validateSpine(payload)
        } catch (e: IllegalArgumentException) {
            throw com.example.test1.data.remote.SarvamException.MalformedResponseException(
                "Invalid spine payload: ${e.message}", e,
            )
        }
        return payload
    }

    fun validateSpine(payload: SpinePayload) {
        val nodes = payload.nodes
        require(nodes.size in MIN_SPINE_NODES..MAX_SPINE_NODES) {
            "spine must have $MIN_SPINE_NODES..$MAX_SPINE_NODES nodes, got ${nodes.size}"
        }
        nodes.forEachIndexed { i, node ->
            require(node.title.isNotBlank()) { "nodes[$i].title must not be blank" }
            requireEnum(NodeType.entries, node.nodeType, "nodes[$i].nodeType")
            require(node.exits.size <= MAX_EXITS_PER_NODE) {
                "nodes[$i] has ${node.exits.size} exits (max $MAX_EXITS_PER_NODE)"
            }
            node.exits.forEachIndexed { j, exit ->
                require(exit.label.isNotBlank()) { "nodes[$i].exits[$j].label must not be blank" }
                require(exit.toNodeIndex in nodes.indices) {
                    "nodes[$i].exits[$j].toNodeIndex ${exit.toNodeIndex} out of range 0..${nodes.lastIndex}"
                }
                require(exit.toNodeIndex != i) {
                    "nodes[$i].exits[$j] must not point at its own node"
                }
            }
            if (i < nodes.lastIndex) {
                require(node.exits.any { it.toNodeIndex == i + 1 }) {
                    "nodes[$i] lacks an onward exit to nodes[${i + 1}]"
                }
            }
        }
    }

    // -----------------------------------------------------------------------
    // Fill
    // -----------------------------------------------------------------------

    fun parseFill(raw: String): FillPayload {
        val payload = decode<FillPayload>(raw, "fill")
        try {
            validateFill(payload)
        } catch (e: IllegalArgumentException) {
            throw com.example.test1.data.remote.SarvamException.MalformedResponseException(
                "Invalid fill payload: ${e.message}", e,
            )
        }
        return payload
    }

    fun validateFill(payload: FillPayload) {
        require(payload.nodes.isNotEmpty()) { "fill must contain at least 1 SUB node" }
        require(payload.nodes.size <= MAX_SUB_NODES) {
            "fill has ${payload.nodes.size} SUB nodes (max $MAX_SUB_NODES)"
        }
        require(payload.obstacles.size <= MAX_OBSTACLES) {
            "fill has ${payload.obstacles.size} obstacles (max $MAX_OBSTACLES)"
        }
        payload.obstacles.forEachIndexed { i, obstacle ->
            require(obstacle.name.isNotBlank()) { "obstacles[$i].name must not be blank" }
            requireEnum(ObstacleType.entries, obstacle.obstacleType, "obstacles[$i].obstacleType")
        }
        payload.nodes.forEachIndexed { i, node ->
            require(node.title.isNotBlank()) { "nodes[$i].title must not be blank" }
            requireEnum(NodeType.entries, node.nodeType, "nodes[$i].nodeType")
            require(node.treasures.size <= MAX_TREASURES_PER_NODE) {
                "nodes[$i] has ${node.treasures.size} treasures (max $MAX_TREASURES_PER_NODE)"
            }
            node.treasures.forEachIndexed { j, treasure ->
                require(treasure.name.isNotBlank()) { "nodes[$i].treasures[$j].name must not be blank" }
                requireEnum(ItemType.entries, treasure.itemType, "nodes[$i].treasures[$j].itemType")
            }
            require(node.exits.size <= MAX_EXITS_PER_NODE) {
                "nodes[$i] has ${node.exits.size} exits (max $MAX_EXITS_PER_NODE)"
            }
            node.exits.forEachIndexed { j, exit ->
                require(exit.label.isNotBlank()) { "nodes[$i].exits[$j].label must not be blank" }
                require(exit.toNodeIndex == -1 || exit.toNodeIndex in payload.nodes.indices) {
                    "nodes[$i].exits[$j].toNodeIndex ${exit.toNodeIndex} must be -1 or 0..${payload.nodes.lastIndex}"
                }
                require(exit.obstacleIndex == -1 || exit.obstacleIndex in payload.obstacles.indices) {
                    "nodes[$i].exits[$j].obstacleIndex ${exit.obstacleIndex} must be -1 or 0..${payload.obstacles.lastIndex}"
                }
            }
        }
    }

    // -----------------------------------------------------------------------
    // Internals
    // -----------------------------------------------------------------------

    private inline fun <reified T> decode(raw: String, kind: String): T {
        val extracted = try {
            extractJsonObject(raw)
        } catch (e: IllegalArgumentException) {
            throw com.example.test1.data.remote.SarvamException.MalformedResponseException(
                "$kind response contained no JSON object: ${e.message}", e,
            )
        }
        return try {
            json.decodeFromString<T>(extracted)
        } catch (e: SerializationException) {
            throw com.example.test1.data.remote.SarvamException.MalformedResponseException(
                "$kind response did not match the expected schema: ${e.message}", e,
            )
        }
    }

    /**
     * Strips markdown fences and surrounding prose, keeping the outermost
     * `{ ... }` span. Throws [IllegalArgumentException] when no JSON object
     * is present at all.
     */
    internal fun extractJsonObject(raw: String): String {
        val text = raw.trim()
        require(text.isNotEmpty()) { "empty response" }
        val unfenced = text
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = unfenced.indexOf('{')
        val end = unfenced.lastIndexOf('}')
        require(start >= 0 && end > start) { "no JSON object found in response" }
        return unfenced.substring(start, end + 1)
    }

    private fun requireEnum(values: Collection<Enum<*>>, raw: String, field: String) {
        require(values.any { it.name.equals(raw.trim(), ignoreCase = true) }) {
            "$field \"$raw\" is not one of ${values.joinToString { it.name }}"
        }
    }
}
