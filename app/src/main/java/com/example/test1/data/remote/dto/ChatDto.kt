package com.example.test1.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire DTOs for STT (`POST /speech-to-text`), TTS (`POST /text-to-speech`)
 * and the OpenAI-compatible chat completions endpoint used for narration
 * and structured world generation.
 */

// --- STT (multipart request handled by the client, JSON response) ----------

@Serializable
data class SttResponse(
    val request_id: String? = null,
    val transcript: String = "",
    /** Present when `mode = translate`. */
    val translated_transcript: String? = null,
    /** Present for `codemix` / `translit` modes. */
    val code_mixed_transcript: String? = null,
    val language_code: String? = null,
)

// --- TTS (JSON in, base64 audio out) ---------------------------------------

@Serializable
data class TtsRequest(
    val text: String,
    val target_language_code: String,
    val speaker: String? = null,
    val model: String? = null,
    val pace: Double? = null,
    val pitch: Double? = null,
    val loudness: Double? = null,
    val temperature: Double? = null,
    val speech_sample_rate: Int? = null,
    val enable_preprocessing: Boolean? = null,
)

@Serializable
data class TtsResponse(
    val request_id: String? = null,
    /** One base64-encoded audio chunk per request; join + decode. */
    val audios: List<String> = emptyList(),
)

// --- Chat completions (narration + world gen) ------------------------------

@Serializable
data class ChatMessage(
    val role: String,
    val content: String,
)

@Serializable
data class ChatCompletionRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val max_tokens: Int? = null,
    val temperature: Double? = null,
)

@Serializable
data class ChatCompletionResponse(
    val id: String? = null,
    val choices: List<ChatChoice> = emptyList(),
    val usage: ChatUsage? = null,
)

@Serializable
data class ChatChoice(
    val index: Int = 0,
    val message: ChatMessage? = null,
    @SerialName("finish_reason") val finishReason: String? = null,
)

@Serializable
data class ChatUsage(
    val prompt_tokens: Int? = null,
    val completion_tokens: Int? = null,
    val total_tokens: Int? = null,
)
