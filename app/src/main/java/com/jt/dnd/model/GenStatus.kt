package com.jt.dnd.model

/**
 * Generation lifecycle status shared by `stories`, `story_nodes`, and `generation_jobs`.
 *
 * Lifecycle: [PENDING] -> [IN_PROGRESS] -> [READY], or -> [FAILED] (retryable).
 */
enum class GenStatus {
    PENDING,
    IN_PROGRESS,
    READY,
    FAILED,
}