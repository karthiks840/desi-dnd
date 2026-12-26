package com.example.test1.model

/**
 * Type of background world-generation work tracked in `generation_jobs`.
 */
enum class JobType {
    /** Kickoff job: generate the story row + MAIN spine nodes (fast path so TTS can start). */
    SPINE_KICKOFF,

    /** Fill job: generate SUB nodes, exits, pathways, obstacles, and treasures for one spine segment. */
    NODE_FILL,

    /** Optional scene-art job: paint one node's illustration via Gemini and cache it on disk. */
    FILL_NODE_IMAGE,
}