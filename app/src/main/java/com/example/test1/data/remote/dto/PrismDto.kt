package com.example.test1.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire DTOs for sarvam-prism (`POST /v2/systemone`).
 *
 * prism is a decision API, not a text model: the request carries typed
 * questions and the response carries calibrated probabilities per option.
 *
 * Wire shape verified live against the API (2026-12-26):
 * - `questions` is a JSON *object* keyed by question id — a JSON array
 *   422s with "questions: Input should be a valid dictionary".
 * - each entry carries a `type` discriminator (`"choice"`) plus a `criteria`
 *   map of option key → description. A `question`/`question_type`/`choices`
 *   payload 422s with "Unable to extract tag using discriminator 'type'".
 * - because no per-question prompt field exists, the routing prompt travels
 *   inside `state`.
 * - the answer echoes `type`, the picked `choice`, `confidence` and full
 *   `probabilities`; `model`/`usage` top-level keys are ignored on decode.
 *
 * Strictly forbidden fields (422 if sent): `temperature`, `stream`,
 * `max_tokens`. Never add them here.
 */

// --- Request ---------------------------------------------------------------

@Serializable
data class PrismRequest(
    val model: String,
    /** Free-form context: the game-state JSON string plus the routing prompt. */
    val state: String,
    /** Question id → question. The API rejects a JSON array in this slot. */
    val questions: Map<String, PrismQuestion>,
)

/**
 * One typed question. [type] is the server-side discriminator; [criteria]
 * maps option keys to their descriptions (`choice` accepts 2..255 entries).
 */
@Serializable
data class PrismQuestion(
    val type: PrismQuestionType,
    val criteria: Map<String, String>,
)

@Serializable
enum class PrismQuestionType {
    @SerialName("noul") NOUL,
    @SerialName("choice") CHOICE,
    @SerialName("score") SCORE,
}

// --- Response ---------------------------------------------------------------

@Serializable
data class PrismResponse(
    val request_id: String? = null,
    val answers: Map<String, PrismAnswer> = emptyMap(),
)

@Serializable
data class PrismAnswer(
    /** Echo of the question type ("choice"). */
    val type: String? = null,
    /** The picked option key, when the deployment echoes it. */
    val choice: String? = null,
    val confidence: Double? = null,
    val probabilities: Map<String, Double> = emptyMap(),
)

/** Result of routing one intent question. */
sealed interface PrismRoutingResult {
    /** A specific exit option won (option ids are echoed verbatim). */
    data class Exit(val exitId: String, val probability: Double) : PrismRoutingResult

    /** The CUSTOM_INVESTIGATE pseudo-exit won. */
    data object Investigate : PrismRoutingResult

    /** prism returned nothing usable for this question. */
    data object NoAnswer : PrismRoutingResult
}