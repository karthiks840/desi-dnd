package com.example.test1.game.generation

import kotlinx.serialization.Serializable

/**
 * Strict-JSON payloads the world generator (sarvam-105b) must return.
 *
 * The LLM only ever produces narrative structure — titles, descriptions,
 * keyword lists and index references. Every game-math field (stat, target,
 * damage, behaviour) is owned by Kotlin via [HazardPlanner] and is never
 * present in these DTOs.
 */

// ---------------------------------------------------------------------------
// SPINE_KICKOFF payload: the MAIN spine of a story
// ---------------------------------------------------------------------------

@Serializable
data class SpinePayload(
    val setting: String = "",
    val backstory: String = "",
    val nodes: List<SpineNodeSpec>,
)

@Serializable
data class SpineNodeSpec(
    val title: String,
    val sceneDescription: String = "",
    /** [com.example.test1.model.NodeType] name, case-insensitive. */
    val nodeType: String,
    val exits: List<SpineExitSpec> = emptyList(),
)

@Serializable
data class SpineExitSpec(
    val label: String,
    val physicalCue: String = "",
    /** Words sarvam-prism should map spoken speech onto this exit. */
    val triggerKeywords: List<String> = emptyList(),
    /** Index into [SpinePayload.nodes]; self-references are rejected. */
    val toNodeIndex: Int,
)

// ---------------------------------------------------------------------------
// NODE_FILL payload: SUB nodes + treasures + obstacles for one spine segment
// ---------------------------------------------------------------------------

@Serializable
data class FillPayload(
    val obstacles: List<ObstacleSpec> = emptyList(),
    val nodes: List<FillNodeSpec>,
)

@Serializable
data class ObstacleSpec(
    val name: String,
    val description: String = "",
    /** [com.example.test1.model.ObstacleType] name, case-insensitive. */
    val obstacleType: String,
)

@Serializable
data class FillNodeSpec(
    val title: String,
    val sceneDescription: String = "",
    /** [com.example.test1.model.NodeType] name, case-insensitive. */
    val nodeType: String,
    val treasures: List<TreasureSpec> = emptyList(),
    val exits: List<FillExitSpec> = emptyList(),
)

@Serializable
data class TreasureSpec(
    val name: String,
    val description: String = "",
    /** [com.example.test1.model.ItemType] name, case-insensitive. */
    val itemType: String,
    /** Short narrative effect phrase; Kotlin wraps it into `effect_json`. */
    val effect: String = "",
)

@Serializable
data class FillExitSpec(
    val label: String,
    val physicalCue: String = "",
    val triggerKeywords: List<String> = emptyList(),
    /**
     * Index into [FillPayload.nodes] (a sibling SUB node), or `-1` to
     * continue onward to the segment's destination MAIN node.
     */
    val toNodeIndex: Int,
    /** Index into [FillPayload.obstacles], or `-1` for none. */
    val obstacleIndex: Int = -1,
)
