package com.example.test1.data.remote

import com.example.test1.data.remote.dto.PrismResponse
import com.example.test1.data.remote.dto.PrismRoutingResult
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

/**
 * MockEngine-backed tests for [SarvamApiClient] + [SarvamErrorMapper].
 *
 * No network: every endpoint is answered by a canned handler, and the
 * outgoing request is asserted for shape (auth header, forbidden fields,
 * multipart boundary) where it matters.
 */
class SarvamApiClientTest {

    private val testKey = "test-key-123"

    private fun clientWith(handler: MockRequestHandler): SarvamApiClient {
        val http = SarvamHttpClientFactory.buildWithEngine(MockEngine.create { addHandler(handler) })
        return SarvamApiClient(http, testKey)
    }

    /**
     * Engine for testing pure functions ([SarvamApiClient.resolveRouting]) that must
     * never issue an HTTP request. Ktor 3.6.3 requires at least one handler at
     * construction, so we register a tripwire that fails loudly if the wire is touched.
     */
    private fun clientWithNoRequests(): SarvamApiClient {
        val http = SarvamHttpClientFactory.buildWithEngine(
            MockEngine.create {
                addHandler { error("resolveRouting is pure and must not issue HTTP requests") }
            }
        )
        return SarvamApiClient(http, testKey)
    }

    private fun MockRequestHandleScope.jsonResponse(json: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(
            content = json,
            status = status,
            headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
        )

    // --- happy paths -----------------------------------------------------------

    @Test
    fun `transcribe parses transcript and sends auth header`() = runBlocking {
        var sawAuthHeader: String? = null
        var sawMultipart = false
        val client = clientWith { request: HttpRequestData ->
            sawAuthHeader = request.headers[SarvamConfig.HEADER_API_KEY]
            sawMultipart = request.body.contentType?.match(ContentType.MultiPart.FormData) == true
            jsonResponse(
                """{"request_id":"r1","transcript":"deva ne van me raasta chhupaaya","language_code":"hi-IN"}"""
            )
        }

        val result = client.transcribe(byteArrayOf(1, 2, 3, 4))

        assertEquals("deva ne van me raasta chhupaaya", result.transcript)
        assertEquals(testKey, sawAuthHeader)
        assertTrue("STT must be multipart/form-data", sawMultipart)
    }

    @Test
    fun `routeIntent sends choice question with CUSTOM_INVESTIGATE and no forbidden fields`() = runBlocking {
        var requestBody: String? = null
        val client = clientWith { request: HttpRequestData ->
            requestBody = (request.body as? io.ktor.http.content.TextContent)?.text
            // Canned reply mirrors the live wire shape, including the top-level
            // `model`/`usage` keys and per-answer `type`/`choice` that the DTOs
            // must tolerate (ignoreUnknownKeys) or read (`probabilities`).
            jsonResponse(
                """{"model":"sarvam-prism","answers":{"intent":{"type":"choice","choice":"exit_forest","confidence":0.8,"probabilities":{"exit_forest":0.8,"CUSTOM_INVESTIGATE":0.2}}},"usage":{"input_tokens":120,"output_tokens":0}}"""
            )
        }

        val result = client.routeIntent(
            stateJson = """{"node":"n1"}""",
            question = "Which way does the party go?",
            realExitIds = listOf("exit_forest", "exit_river"),
            exitDescriptions = mapOf("exit_forest" to "A dark forest path"),
        )

        assertEquals(PrismRoutingResult.Exit("exit_forest", 0.8), result)

        val body = requireNotNull(requestBody) { "prism request body was not captured" }
        // Required fields present…
        assertTrue(body.contains("\"model\":\"${SarvamConfig.MODEL_PRISM}\""))
        // …`questions` is a JSON object keyed by question id (a list 422s live)…
        assertTrue(body.contains("\"questions\":{\"${SarvamConfig.INTENT_QUESTION_ID}\":"))
        // …each entry carries the `type` discriminator + `criteria` map…
        assertTrue(body.contains("\"type\":\"choice\""))
        assertTrue(body.contains("\"criteria\":"))
        assertTrue(body.contains("\"exit_forest\""))
        assertTrue(body.contains("\"${SarvamConfig.CUSTOM_INVESTIGATE_EXIT_ID}\""))
        // …and the routing prompt rides inside `state` (no prompt field exists).
        assertTrue(body.contains("Which way does the party go?"))
        // …and the forbidden generation knobs are absent (prism 422s on them).
        assertTrue("temperature must never be sent to prism", !body.contains("temperature"))
        assertTrue("stream must never be sent to prism", !body.contains("\"stream\""))
        assertTrue("max_tokens must never be sent to prism", !body.contains("max_tokens"))
    }

    @Test
    fun `narrate returns message content`() = runBlocking {
        val client = clientWith {
            jsonResponse(
                """{"id":"c1","choices":[{"index":0,"message":{"role":"assistant","content":"Agniweshya tower glows."},"finish_reason":"stop"}]}"""
            )
        }

        val text = client.narrate(
            listOf(
                com.example.test1.data.remote.dto.ChatMessage("system", "You narrate."),
                com.example.test1.data.remote.dto.ChatMessage("user", "The party enters."),
            )
        )

        assertEquals("Agniweshya tower glows.", text)
    }

    @Test
    fun `synthesize joins base64 chunks and decodes`() = runBlocking {
        val full = byteArrayOf(10, 20, 30, 40, 50)
        val encoded = Base64.getEncoder().encodeToString(full)
        val chunkA = encoded.substring(0, 4)
        val chunkB = encoded.substring(4)
        val client = clientWith {
            jsonResponse("""{"request_id":"r3","audios":["$chunkA","$chunkB"]}""")
        }

        val audio = client.synthesize("yatra shuru", "hi-IN")

        assertArrayEquals(full, audio)
    }

    @Test
    fun `synthesize sends the narrator pace and temperature dials`() = runBlocking {
        var requestBody: String? = null
        val encoded = Base64.getEncoder().encodeToString(byteArrayOf(7, 8, 9))
        val client = clientWith { request: HttpRequestData ->
            requestBody = (request.body as? io.ktor.http.content.TextContent)?.text
            jsonResponse("""{"request_id":"r3b","audios":["$encoded"]}""")
        }

        client.synthesize("yatra shuru", "hi-IN", SarvamConfig.NARRATOR_SPEAKER)

        val body = requireNotNull(requestBody) { "text-to-speech request body was not captured" }
        assertTrue(
            "TTS must carry the narrator's pace dial, got: $body",
            body.contains("\"pace\":${SarvamConfig.NARRATION_PACE}"),
        )
        assertTrue(
            "TTS must carry the narrator's temperature dial, got: $body",
            body.contains("\"temperature\":${SarvamConfig.NARRATION_TTS_TEMPERATURE}"),
        )
        assertTrue(
            "TTS must pin the narrator persona, got: $body",
            body.contains("\"speaker\":\"${SarvamConfig.NARRATOR_SPEAKER}\""),
        )
    }

    // --- routing resolution (pure) ----------------------------------------------

    @Test
    fun `resolveRouting picks highest probability`() {
        val client = clientWithNoRequests()
        val parsed = PrismResponse(
            answers = mapOf(
                SarvamConfig.INTENT_QUESTION_ID to com.example.test1.data.remote.dto.PrismAnswer(
                    type = "choice",
                    choice = "exit_river",
                    confidence = 0.9,
                    probabilities = mapOf("exit_forest" to 0.3, "exit_river" to 0.7),
                )
            )
        )
        assertEquals(
            PrismRoutingResult.Exit("exit_river", 0.7),
            client.resolveRouting(parsed, SarvamConfig.INTENT_QUESTION_ID),
        )
    }

    @Test
    fun `resolveRouting maps CUSTOM_INVESTIGATE win`() {
        val client = clientWithNoRequests()
        val parsed = PrismResponse(
            answers = mapOf(
                SarvamConfig.INTENT_QUESTION_ID to com.example.test1.data.remote.dto.PrismAnswer(
                    probabilities = mapOf("exit_forest" to 0.1, SarvamConfig.CUSTOM_INVESTIGATE_EXIT_ID to 0.9),
                )
            )
        )
        assertEquals(
            PrismRoutingResult.Investigate,
            client.resolveRouting(parsed, SarvamConfig.INTENT_QUESTION_ID),
        )
    }

    @Test
    fun `resolveRouting handles missing answer`() {
        val client = clientWithNoRequests()
        val parsed = PrismResponse(answers = emptyMap())
        assertEquals(
            PrismRoutingResult.NoAnswer,
            client.resolveRouting(parsed, SarvamConfig.INTENT_QUESTION_ID),
        )
    }

    // --- error mapping -----------------------------------------------------------

    @Test
    fun `403 invalid_api_key_error maps to InvalidApiKeyException`() = runBlocking {
        val client = clientWith {
            jsonResponse(
                """{"error":{"code":"invalid_api_key_error","message":"Invalid API key","request_id":"req-403"}}""",
                HttpStatusCode.Forbidden,
            )
        }

        try {
            client.transcribe(byteArrayOf(1))
            fail("expected InvalidApiKeyException")
        } catch (e: SarvamException.InvalidApiKeyException) {
            assertTrue(e.message!!.contains("req-403"))
        }
    }

    @Test
    fun `401 with no error body still maps to InvalidApiKeyException`() = runBlocking {
        val client = clientWith {
            respond(content = "", status = HttpStatusCode.Unauthorized)
        }

        try {
            client.transcribe(byteArrayOf(1))
            fail("expected InvalidApiKeyException")
        } catch (e: SarvamException.InvalidApiKeyException) {
            assertTrue(true)
        }
    }

    @Test
    fun `429 rate_limit_exceeded_error maps to retryable RateLimitedException`() = runBlocking {
        val client = clientWith {
            respond(
                content = """{"error":{"code":"rate_limit_exceeded_error","message":"Slow down","request_id":"req-429"}}""",
                status = HttpStatusCode.TooManyRequests,
                headers = headersOf(HttpHeaders.RetryAfter, "7"),
            )
        }

        try {
            client.transcribe(byteArrayOf(1))
            fail("expected RateLimitedException")
        } catch (e: SarvamException.RateLimitedException) {
            assertEquals(7L, e.retryAfterSeconds)
        }
    }

    @Test
    fun `503 model_overloaded maps to retryable ModelOverloadedException`() = runBlocking {
        val client = clientWith {
            jsonResponse(
                """{"error":{"code":"model_overloaded","message":"Prism is busy","request_id":"req-503"}}""",
                HttpStatusCode.ServiceUnavailable,
            )
        }

        try {
            client.routeIntent("{}", "go?", listOf("a", "b"))
            fail("expected ModelOverloadedException")
        } catch (e: SarvamException.ModelOverloadedException) {
            assertTrue(e.message!!.contains("req-503"))
        }
    }

    @Test
    fun `422 with param maps to UnprocessableEntityException naming the field`() = runBlocking {
        val client = clientWith {
            jsonResponse(
                """{"error":{"code":"unprocessable_entity_error","message":"temperature not allowed","param":"temperature","request_id":"req-422"}}""",
                HttpStatusCode.UnprocessableEntity,
            )
        }

        try {
            client.routeIntent("{}", "go?", listOf("a", "b"))
            fail("expected UnprocessableEntityException")
        } catch (e: SarvamException.UnprocessableEntityException) {
            assertEquals("temperature", e.param)
        }
    }

    @Test
    fun `500 maps to ServerException`() = runBlocking {
        val client = clientWith {
            respond(content = """{"error":{"code":"internal_error","message":"boom"}}""", status = HttpStatusCode.InternalServerError)
        }

        try {
            client.synthesize("hi", "hi-IN")
            fail("expected ServerException")
        } catch (e: SarvamException.ServerException) {
            assertEquals(500, e.statusCode)
        }
    }

    // --- client-side guards -------------------------------------------------------

    @Test
    fun `blank api key throws MissingApiKeyException before hitting the wire`() = runBlocking {
        var handlerCalled = false
        val client = SarvamApiClient(
            SarvamHttpClientFactory.buildWithEngine(MockEngine.create { addHandler { handlerCalled = true; jsonResponse("{}") } }),
            apiKey = "",
        )

        try {
            client.transcribe(byteArrayOf(1))
            fail("expected MissingApiKeyException")
        } catch (e: SarvamException.MissingApiKeyException) {
            assertTrue("handler must not be reached without a key", !handlerCalled)
        }
    }

    @Test
    fun `tts with zero audio chunks is malformed`() = runBlocking {
        val client = clientWith { jsonResponse("""{"request_id":"r4","audios":[]}""") }

        try {
            client.synthesize("hi", "hi-IN")
            fail("expected MalformedResponseException")
        } catch (e: SarvamException.MalformedResponseException) {
            assertTrue(e.message!!.contains("zero audio"))
        }
    }

    @Test
    fun `oversized tts text is rejected client-side`() = runBlocking {
        var handlerCalled = false
        val client = clientWith { handlerCalled = true; jsonResponse("{}") }

        try {
            client.synthesize("x".repeat(SarvamConfig.MAX_TTS_TEXT_CHARS + 1), "hi-IN")
            fail("expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(!handlerCalled)
        }
    }

    @Test
    fun `stt keyterms over 50 rejected client-side`() = runBlocking {
        var handlerCalled = false
        val client = clientWith { handlerCalled = true; jsonResponse("{}") }

        try {
            client.transcribe(byteArrayOf(1), keyTerms = List(51) { "term$it" })
            fail("expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(!handlerCalled)
        }
    }

    @Test
    fun `stt response with unknown extra keys still parses`() = runBlocking {
        val client = clientWith {
            jsonResponse(
                """{"request_id":"r5","transcript":"namaste","language_code":"hi-IN","brand_new_field":{"x":1},"future":[1,2,3]}"""
            )
        }

        val result = client.transcribe(byteArrayOf(1))
        assertEquals("namaste", result.transcript)
        assertNull(result.translated_transcript)
    }
}
