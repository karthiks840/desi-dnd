package com.example.test1.model

/**
 * Narrative role of a story node. Used by the world generator to vary scene pacing.
 */
enum class NodeType {
    /** Opening scene of the story or a spine segment. */
    OPENING,

    /** A trial, hazard, or confrontation of some kind. */
    CHALLENGE,

    /** A discovery, clue, or treasure-revealing scene. */
    DISCOVERY,

    /** A safe scene where players can rest and use abilities. */
    REST,

    /** Closing scene of the story or a spine segment. */
    FINALE,
}