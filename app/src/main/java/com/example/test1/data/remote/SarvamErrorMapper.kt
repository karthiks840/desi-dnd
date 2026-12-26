package com.example.test1.data.remote

import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Maps an HTTP response (and, on failure, its JSON error body) onto the
 * typed [SarvamException] hierarchy.
 *
 * Sarvam error bodies look like:
 * `{"error":{"code":"invalid_api_key_error","message":"...","request_id":"...","param":<only on 422>}}`
 *
 * Body parsing is defensive: any parse failure degrades to the raw status
 * + body snippet instead of masking the real HTTP problem.
 */
object SarvamErrorMapper {

    /** Returns null on 2xx; throws the mapped [SarvamException] otherwise. */
    fun checkSuccess(response: HttpResponse, bodyText: String?): SarvamException? {
        if (response.status.isSuccess()) return null
        return mapFailure(response, bodyText)
    }

    /** Full mapping of a non-2xx response. */
    fun mapFailure(response: HttpResponse, bodyText: String?): SarvamException {
        val status = response.status.value
        val errorBody = bodyText?.let(::parseErrorBody)
        val code = errorBody?.code
        val message = errorBody?.message ?: bodyText?.take(300) ?: "no error body"
        val requestId = errorBody?.requestId

        // Prefer the machine-readable `code` over the numeric status when both
        // exist; unknown/absent codes fall back to status-based mapping.
        return when (code) {
            "invalid_api_key_error" ->
                SarvamException.InvalidApiKeyException(requestId)

            "insufficient_quota_error" ->
                SarvamException.InsufficientQuotaException(requestId)

            "rate_limit_exceeded_error" ->
                SarvamException.RateLimitedException(
                    message = message,
                    requestId = requestId,
                    retryAfterSeconds = retryAfterSeconds(response),
                )

            "model_overloaded" ->
                SarvamException.ModelOverloadedException(message, requestId)

            "unprocessable_entity_error" ->
                SarvamException.UnprocessableEntityException(
                    message = message,
                    param = errorBody?.param,
                    requestId = requestId,
                )

            // No recognized code (or an unknown one): fall back to the status.
            else -> when (status) {
                401, 403 -> SarvamException.InvalidApiKeyException(requestId)
                402 -> SarvamException.InsufficientQuotaException(requestId)
                408, 429 -> SarvamException.RateLimitedException(
                    message = message,
                    requestId = requestId,
                    retryAfterSeconds = retryAfterSeconds(response),
                )
                422 -> SarvamException.UnprocessableEntityException(
                    message = message,
                    param = errorBody?.param,
                    requestId = requestId,
                )
                in 500..599 -> SarvamException.ServerException(status, message, requestId)
                else -> SarvamException.ApiException(status, message, requestId)
            }
        }
    }

    // --- helpers -------------------------------------------------------------

    private fun parseErrorBody(text: String): ErrorBody? = try {
        val element = SarvamHttpClientFactory.json.parseToJsonElement(text)
        val error = (element as? JsonObject)?.get("error") as? JsonObject ?: return null
        ErrorBody(
            code = error.jsonPrimitiveOrNull("code"),
            message = error.jsonPrimitiveOrNull("message"),
            requestId = error.jsonPrimitiveOrNull("request_id"),
            param = error.jsonPrimitiveOrNull("param"),
        )
    } catch (_: Exception) {
        null
    }

    private fun JsonObject.jsonPrimitiveOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun retryAfterSeconds(response: HttpResponse): Long? =
        response.headers[HttpHeaders.RetryAfter]?.toLongOrNull()

    private data class ErrorBody(
        val code: String?,
        val message: String?,
        val requestId: String?,
        val param: String?,
    )
}
