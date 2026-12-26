package com.example.test1.data.remote

import com.example.test1.BuildConfig
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentLength
import kotlinx.serialization.Serializable
import java.util.Base64

/**
 * Single endpoint to Gemini's image generation: `gemini-2.5-flash-image` via
 * `generateContent`. Scene art is optional garnish for the play table — every
 * failure surfaces as a typed [GeminiImageException] and the caller (the
 * FILL_NODE_IMAGE job) marks the job FAILED silently so the UI keeps its
 * gradient/parchment fallback.
 *
 * Rules baked in here:
 * - Auth is the `x-goog-api-key` header; a blank key never leaves the device.
 * - `responseModalities: ["Image"]` keeps the response image-only.
 * - The image arrives as base64 in `inlineData.data`; decode with the MIME
 *   decoder so server-side line wrapping can never corrupt the payload.
 * - Shared [SarvamHttpClientFactory] Json + engine seam for MockEngine tests.
 */
class GeminiImageClient(
    private val httpClient: HttpClient,
    private val apiKey: String,
) {

    companion object {
        const val MODEL = "gemini-2.5-flash-image"
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        private const val HEADER_API_KEY = "x-goog-api-key"

        /**
         * Fixed style prefix every scene prompt carries — the house look of
         * the app's generated art. Callers append `<title> — <sceneDescription>`.
         */
        const val PROMPT_PREFIX =
            "Atmospheric Indian epic digital painting, warm brass lamp lighting, " +
                "moody shadows, painterly fantasy style, no text, no letters, no watermarks. Scene: "

        /** Convenience factory for production wiring (uses the shared client). */
        fun create(apiKey: String = BuildConfig.GEMINI_API_KEY): GeminiImageClient =
            GeminiImageClient(SarvamHttpClientFactory.shared(), apiKey)
    }

    /**
     * Generate one scene illustration.
     *
     * @param prompt full prompt (callers prepend [PROMPT_PREFIX])
     * @return raw PNG/JPEG bytes exactly as the model returned them
     */
    suspend fun generateImage(prompt: String): ByteArray {
        if (apiKey.isBlank()) throw GeminiImageException.MissingApiKeyException()

        val response = transportCall("gemini-image") {
            httpClient.post {
                url("$BASE_URL/models/$MODEL:generateContent")
                header(HEADER_API_KEY, apiKey)
                headers.append(HttpHeaders.Accept, "application/json")
                // Ktor 3.x ContentNegotiation only serializes a DTO body when the
                // request carries an explicit JSON Content-Type (same trap as Sarvam).
                headers.append(HttpHeaders.ContentType, "application/json")
                setBody(
                    GeminiImageRequest(
                        contents = listOf(GeminiContent(parts = listOf(GeminiPart(text = prompt)))),
                        generationConfig = GeminiGenerationConfig(responseModalities = listOf("Image")),
                    ),
                )
            }
        }

        val text = transportCall("gemini-image-body") { response.bodyAsText() }
        mapError(response, text)

        val parsed = try {
            SarvamHttpClientFactory.json.decodeFromString<GeminiImageResponse>(text)
        } catch (e: Exception) {
            throw GeminiImageException.MalformedResponseException(e.message ?: "unparseable JSON", e)
        }

        val base64 = parsed.candidates
            .asSequence()
            .flatMap { candidate -> candidate.content?.parts?.asSequence() ?: emptySequence() }
            .mapNotNull { it.inlineData?.data }
            .firstOrNull { it.isNotBlank() }
            ?: throw GeminiImageException.MalformedResponseException(
                "no inlineData image part in ${parsed.candidates.size} candidate(s)",
            )

        val bytes = try {
            Base64.getMimeDecoder().decode(base64)
        } catch (e: IllegalArgumentException) {
            throw GeminiImageException.MalformedResponseException("inlineData is not valid base64", e)
        }
        if (bytes.isEmpty()) {
            throw GeminiImageException.MalformedResponseException("decoded image is empty")
        }
        return bytes
    }

    // --- error mapping ---------------------------------------------------------

    private fun mapError(response: HttpResponse, bodyText: String) {
        if (response.status.value < 400) return
        val message = parseErrorMessage(bodyText)
        when (response.status) {
            HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden ->
                throw GeminiImageException.InvalidApiKeyException()

            HttpStatusCode.TooManyRequests ->
                throw GeminiImageException.RateLimitedException(message)

            HttpStatusCode.BadRequest ->
                // Gemini reports an invalid key as 400 INVALID_ARGUMENT — fold the
                // key-shaped ones into the typed key failure, leave the rest generic.
                if (message.contains("API key", ignoreCase = true)) {
                    throw GeminiImageException.InvalidApiKeyException()
                } else {
                    throw GeminiImageException.ApiException(response.status.value, message)
                }
        }
        if (response.status.value >= 500) {
            throw GeminiImageException.ServerException(response.status.value, message)
        }
        throw GeminiImageException.ApiException(response.status.value, message)
    }

    /** Best-effort read of `error.message` from Gemini's error envelope. */
    private fun parseErrorMessage(bodyText: String): String =
        try {
            SarvamHttpClientFactory.json.decodeFromString<GeminiErrorResponse>(bodyText)
                .error?.message
                ?: "empty error message"
        } catch (e: Exception) {
            bodyText.take(200)
        }

    private suspend fun <T> transportCall(label: String, block: suspend () -> T): T =
        try {
            block()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            throw GeminiImageException.NetworkException(
                "$label: ${e.message ?: e::class.java.simpleName}",
                e,
            )
        }
}

// --- wire DTOs -------------------------------------------------------------------
// Gemini's generateContent shape; unknown keys are ignored by the shared Json.

@Serializable
private data class GeminiImageRequest(
    val contents: List<GeminiContent>,
    val generationConfig: GeminiGenerationConfig,
)

@Serializable
private data class GeminiContent(
    val parts: List<GeminiPart>,
)

@Serializable
private data class GeminiPart(
    val text: String? = null,
    val inlineData: GeminiInlineData? = null,
)

@Serializable
private data class GeminiGenerationConfig(
    val responseModalities: List<String>,
)

@Serializable
private data class GeminiImageResponse(
    val candidates: List<GeminiCandidate> = emptyList(),
)

@Serializable
private data class GeminiCandidate(
    val content: GeminiCandidateContent? = null,
)

@Serializable
private data class GeminiCandidateContent(
    val parts: List<GeminiPart> = emptyList(),
)

@Serializable
private data class GeminiInlineData(
    val mimeType: String? = null,
    val data: String? = null,
)

@Serializable
private data class GeminiErrorResponse(
    val error: GeminiErrorBody? = null,
)

@Serializable
private data class GeminiErrorBody(
    val code: Int? = null,
    val message: String? = null,
    val status: String? = null,
)