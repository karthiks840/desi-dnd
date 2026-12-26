package com.example.test1.data.remote

/**
 * Typed exception hierarchy for Gemini image-generation failures.
 *
 * Scene art is optional garnish: the FILL_NODE_IMAGE job handler maps every
 * one of these to a silent FAILED job — the table keeps its gradient/parchment
 * fallback and the turn pipeline never sees these.
 */
sealed class GeminiImageException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {

    /** Local key absent (or the client/cache was never wired). */
    class MissingApiKeyException(
        detail: String? = null,
    ) : GeminiImageException(
        "GEMINI_API_KEY is not configured. Add it to local.properties or the environment." +
            (detail?.let { " ($it)" } ?: ""),
    )

    /** HTTP 400/403 with Gemini's API-key-invalid / permission-denied shape. */
    class InvalidApiKeyException : GeminiImageException(
        "Gemini rejected the API key (invalid key or missing permission).",
    )

    /** HTTP 429 — quota exhausted or rate limited. */
    class RateLimitedException(
        message: String,
    ) : GeminiImageException("Rate limited by Gemini: $message")

    /** Any other 4xx (bad request, model not found, …). */
    class ApiException(
        val statusCode: Int,
        message: String,
    ) : GeminiImageException("Gemini API error $statusCode: $message")

    /** 5xx server-side failure. */
    class ServerException(
        val statusCode: Int,
        message: String,
    ) : GeminiImageException("Gemini server error $statusCode: $message")

    /** Transport failure (timeout, DNS, connection reset). */
    class NetworkException(
        message: String,
        cause: Throwable? = null,
    ) : GeminiImageException("Network failure talking to Gemini: $message", cause)

    /** Response arrived but carried no decodable image part. */
    class MalformedResponseException(
        message: String,
        cause: Throwable? = null,
    ) : GeminiImageException("Malformed Gemini image response: $message", cause)
}