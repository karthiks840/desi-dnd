package com.example.test1.data.remote

/**
 * Typed exception hierarchy for Sarvam API failures.
 *
 * The orchestrator catches [SarvamException] and maps it to a diegetic
 * failure message; the UI never sees raw HTTP codes. Retryable subclasses
 * ([RateLimitedException], [ModelOverloadedException]) may be re-attempted
 * after a short backoff.
 */
sealed class SarvamException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {

    /** Local key absent — BuildConfig field is empty; user must supply one. */
    class MissingApiKeyException : SarvamException(
        "SARVAM_API_KEY is not configured. Add it to local.properties or the environment.",
    )

    /** HTTP 401/403 with code `invalid_api_key_error`. */
    class InvalidApiKeyException(requestId: String?) : SarvamException(
        "Sarvam rejected the API key (invalid_api_key_error).${requestId?.let { " request_id=$it" } ?: ""}",
    )

    /** HTTP 402/429 with code `insufficient_quota_error`. */
    class InsufficientQuotaException(requestId: String?) : SarvamException(
        "Sarvam reports insufficient quota for this key.${requestId?.let { " request_id=$it" } ?: ""}",
    )

    /** HTTP 429 `rate_limit_exceeded_error` — retryable after backoff. */
    class RateLimitedException(
        message: String,
        requestId: String?,
        /** Server-advised wait in seconds, when present. */
        val retryAfterSeconds: Long? = null,
    ) : SarvamException(
        "Rate limited by Sarvam.${retryAfterSeconds?.let { " Retry in ${it}s." } ?: ""} request_id=$requestId",
    )

    /** HTTP 503 `model_overloaded` — retryable; prism enforces a 60s cap. */
    class ModelOverloadedException(
        message: String,
        requestId: String?,
    ) : SarvamException(
        "Sarvam model overloaded.${requestId?.let { " request_id=$it" } ?: ""}",
    )

    /** HTTP 422 `unprocessable_entity_error` — malformed request; [param] names the offending field. */
    class UnprocessableEntityException(
        message: String,
        val param: String?,
        requestId: String?,
    ) : SarvamException(
        "Sarvam rejected the request as malformed${param?.let { " (param: $param)" } ?: ""}. request_id=$requestId",
    )

    /** Any other 4xx (404 model not found, 400 bad request, …). */
    class ApiException(
        val statusCode: Int,
        message: String,
        requestId: String?,
    ) : SarvamException("Sarvam API error $statusCode: $message${requestId?.let { " request_id=$it" } ?: ""}")

    /** 5xx that is not [ModelOverloadedException]. */
    class ServerException(
        val statusCode: Int,
        message: String,
        requestId: String?,
    ) : SarvamException("Sarvam server error $statusCode: $message${requestId?.let { " request_id=$it" } ?: ""}")

    /** Transport failure (timeout, DNS, connection reset). */
    class NetworkException(message: String, cause: Throwable?) : SarvamException(
        "Network failure talking to Sarvam: $message",
        cause,
    )

    /** Response arrived but did not match the expected schema. */
    class MalformedResponseException(
        message: String,
        cause: Throwable? = null,
    ) : SarvamException("Malformed Sarvam response: $message", cause)
}
