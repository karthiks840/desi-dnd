package com.example.test1.data.remote

import android.util.Log
import com.example.test1.BuildConfig
import com.example.test1.data.remote.dto.ChatCompletionRequest
import com.example.test1.data.remote.dto.ChatCompletionResponse
import com.example.test1.data.remote.dto.ChatMessage
import com.example.test1.data.remote.dto.PrismAnswer
import com.example.test1.data.remote.dto.PrismQuestion
import com.example.test1.data.remote.dto.PrismQuestionType
import com.example.test1.data.remote.dto.PrismRequest
import com.example.test1.data.remote.dto.PrismResponse
import com.example.test1.data.remote.dto.PrismRoutingResult
import com.example.test1.data.remote.dto.SttResponse
import com.example.test1.data.remote.dto.TtsRequest
import com.example.test1.data.remote.dto.TtsResponse
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headers
import io.ktor.http.headersOf
import java.util.Base64
import kotlinx.coroutines.delay

/**
 * Single gateway to every Sarvam endpoint used by Dharma & Dice:
 * STT (saaras:v4), intent routing (sarvam-prism), world generation and
 * narration (sarvam-105b / -conversations), and TTS (bulbul:v4-flash).
 *
 * Rules baked in here:
 * - Never send `temperature` / `stream` / `max_tokens` to prism (422).
 * - prism answers are read via `probabilities[optionId]`, never `confidence`.
 * - TTS returns base64 chunks in `audios`; join then decode.
 * - All failures surface as typed [SarvamException]s.
 */
class SarvamApiClient(
    private val httpClient: HttpClient,
    private val apiKey: String,
) {

    /** Convenience factory for production wiring (uses the shared client). */
    companion object {
        private const val TAG = "SarvamApiClient"

        /** Total tries per request: the initial call plus one retry. */
        private const val MAX_ATTEMPTS = 2

        /** Backoff base; the nth retry waits BASE × n milliseconds. */
        private const val BASE_RETRY_DELAY_MS = 700L

        /** A server Retry-After hint above this is a dead end, not a blip. */
        private const val MAX_RETRY_AFTER_SECONDS = 8L

        fun create(apiKey: String = BuildConfig.SARVAM_API_KEY): SarvamApiClient =
            SarvamApiClient(SarvamHttpClientFactory.shared(), apiKey)
    }

    // --- STT ------------------------------------------------------------------

    /**
     * Transcribe a short voice clip (≤ [SarvamConfig.STT_MAX_SECONDS]s).
     *
     * @param audioBytes raw audio (webm/opus/wav/mp3 per Sarvam STT docs)
     * @param mode `transcribe` | `translate` | `codemix` | `verbatim` | `translit`
     * @param languageCode BCP-47 hint, e.g. `hi-IN`, `kn-IN`
     * @param keyTerms optional ≤50 domain terms that improve proper-noun accuracy
     */
    suspend fun transcribe(
        audioBytes: ByteArray,
        mode: String = "transcribe",
        languageCode: String = "hi-IN",
        keyTerms: List<String> = emptyList(),
    ): SttResponse {
        require(audioBytes.isNotEmpty()) { "audioBytes must not be empty" }
        require(keyTerms.size <= 50) { "keyterms accepts at most 50 terms" }

        val multipart = MultiPartFormDataContent(
            formData {
                append(
                    "file",
                    audioBytes,
                    // Ktor auto-generates `form-data; name="file"` and appends
                    // custom Content-Disposition values for the same name, so
                    // passing the full disposition here would emit a garbled,
                    // duplicated header the server rejects with a 400. Only the
                    // filename fragment belongs there. The Content-Type is set
                    // explicitly because Ktor emits none for a raw ByteArray
                    // part — without it Sarvam reports "Invalid file type: None".
                    headers {
                        append(HttpHeaders.ContentDisposition, "filename=\"audio.webm\"")
                        append(HttpHeaders.ContentType, sniffAudioMimeType(audioBytes))
                    },
                )
                append("model", SarvamConfig.MODEL_SAARAS)
                append("mode", mode)
                append("language_code", languageCode)
                if (keyTerms.isNotEmpty()) {
                    append("keyterms", SarvamHttpClientFactory.json.encodeToString(keyTerms))
                }
            },
        )

        return postFormAndDecode<SttResponse>(
            SarvamConfig.PATH_SPEECH_TO_TEXT,
            multipart,
            "speech-to-text",
        )
    }

    // --- prism intent routing ---------------------------------------------------

    /**
     * Route the player's spoken intent through sarvam-prism.
     *
     * Builds a single `choice` question whose `criteria` are the real
     * blueprint exits plus the [SarvamConfig.CUSTOM_INVESTIGATE_EXIT_ID]
     * pseudo-exit, then resolves the winner by highest
     * `probabilities[optionId]`.
     *
     * @param stateJson free-form game-state description (string state)
     * @param question the routing prompt, e.g. "Which direction does the party head?"
     * @param realExitIds ordered blueprint exit ids
     * @param exitDescriptions option id → criteria description (may be blank)
     */
    suspend fun routeIntent(
        stateJson: String,
        question: String,
        realExitIds: List<String>,
        exitDescriptions: Map<String, String> = emptyMap(),
    ): PrismRoutingResult {
        val options = LinkedHashMap<String, String>()
        realExitIds.forEach { options[it] = exitDescriptions[it] ?: "" }
        options[SarvamConfig.CUSTOM_INVESTIGATE_EXIT_ID] =
            "Investigate something else instead of moving through an exit."

        // prism choice accepts 2..255 options total (real exits + investigate).
        require(options.size in 2..255) {
            "prism choice needs 2..255 options; got ${options.size}"
        }

        // prism has no per-question prompt field (a `question` key on a
        // question entry 422s), so the routing prompt rides inside `state`.
        val request = PrismRequest(
            model = SarvamConfig.MODEL_PRISM,
            state = "$stateJson\n\n$question",
            questions = mapOf(
                SarvamConfig.INTENT_QUESTION_ID to PrismQuestion(
                    type = PrismQuestionType.CHOICE,
                    criteria = options,
                ),
            ),
        )

        val parsed = postJsonAndDecode<PrismRequest, PrismResponse>(
            SarvamConfig.PATH_SYSTEM_ONE,
            request,
            "systemone",
        )
        return resolveRouting(parsed, SarvamConfig.INTENT_QUESTION_ID)
    }

    /**
     * Pure resolution: highest probability wins; the CUSTOM_INVESTIGATE
     * option becomes [PrismRoutingResult.Investigate]. `confidence` is
     * deliberately ignored — it is rescaled decisiveness, not the pick.
     */
    fun resolveRouting(parsed: PrismResponse, questionId: String): PrismRoutingResult {
        val answer: PrismAnswer = parsed.answers[questionId] ?: return PrismRoutingResult.NoAnswer
        if (answer.probabilities.isNotEmpty()) {
            val winner = answer.probabilities.entries.maxByOrNull { it.value } ?: return PrismRoutingResult.NoAnswer
            return if (winner.key == SarvamConfig.CUSTOM_INVESTIGATE_EXIT_ID) {
                PrismRoutingResult.Investigate
            } else {
                PrismRoutingResult.Exit(winner.key, winner.value)
            }
        }
        // Some deployments echo the bare answer without probabilities.
        val bare = answer.choice ?: return PrismRoutingResult.NoAnswer
        return if (bare == SarvamConfig.CUSTOM_INVESTIGATE_EXIT_ID) {
            PrismRoutingResult.Investigate
        } else {
            PrismRoutingResult.Exit(bare, 1.0)
        }
    }

    // --- world generation (structured JSON) ------------------------------------

    /**
     * Generate a story-blueprint fragment (nodes/exits/pathways as strict JSON).
     * Returns the raw content string; the caller validates + parses the JSON
     * against the blueprint schema.
     */
    suspend fun generateWorld(systemPrompt: String, userPrompt: String): String =
        chatCompletion(
            model = SarvamConfig.MODEL_WORLD_GEN,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
        )

    // --- narration ---------------------------------------------------------------

    /**
     * In-fiction narration: 2–3 punchy diegetic sentences, never numbered
     * choices. Multi-turn so the model keeps scene continuity.
     */
    suspend fun narrate(history: List<ChatMessage>): String = chatCompletion(
        model = SarvamConfig.MODEL_NARRATION,
        messages = history,
    )

    // --- TTS ---------------------------------------------------------------------

    /**
     * Synthesize narration text into audio bytes.
     * Joins every base64 chunk from `audios`, then decodes to one buffer.
     * [pace] and [temperature] default to the narrator's tuned delivery
     * (see [SarvamConfig]) — bulbul has no SSML, so these are the dials
     * for how the narration sounds.
     */
    suspend fun synthesize(
        text: String,
        languageCode: String,
        speaker: String? = null,
        pace: Double = SarvamConfig.NARRATION_PACE,
        temperature: Double = SarvamConfig.NARRATION_TTS_TEMPERATURE,
    ): ByteArray {
        require(text.isNotBlank()) { "TTS text must not be blank" }
        require(text.length <= SarvamConfig.MAX_TTS_TEXT_CHARS) {
            "TTS text exceeds ${SarvamConfig.MAX_TTS_TEXT_CHARS} characters"
        }

        val request = TtsRequest(
            text = text,
            target_language_code = languageCode,
            speaker = speaker,
            model = SarvamConfig.MODEL_BULBUL,
            pace = pace,
            temperature = temperature,
        )
        Log.i(TAG, "TTS request object: $request")
        if (BuildConfig.DEBUG) {
            // Raw wire dump for voice debugging: every parameter the API
            // actually receives, with the narration text truncated so
            // logcat stays readable. Compare against a standalone script's
            // payload when a voice sounds different from the app's.
            val preview = request.copy(
                text = text.take(60) +
                    if (text.length > 60) "…(+${text.length - 60} chars)" else "",
            )
            Log.i(
                TAG,
                "TTS → POST ${SarvamConfig.BASE_URL}${SarvamConfig.PATH_TEXT_TO_SPEECH} " +
                    "body=${SarvamHttpClientFactory.json.encodeToString(preview)}",
            )
        }
        val parsed = postJsonAndDecode<TtsRequest, TtsResponse>(
            SarvamConfig.PATH_TEXT_TO_SPEECH,
            request,
            "text-to-speech",
        )

        if (parsed.audios.isEmpty()) {
            throw SarvamException.MalformedResponseException("text-to-speech returned zero audio chunks")
        }
        val joinedBase64 = parsed.audios.joinToString(separator = "")
        return try {
            Base64.getDecoder().decode(joinedBase64)
        } catch (e: IllegalArgumentException) {
            throw SarvamException.MalformedResponseException("audios contained invalid base64", e)
        }
    }

    // --- plumbing ------------------------------------------------------------------

    private suspend fun chatCompletion(
        model: String,
        systemPrompt: String,
        userPrompt: String,
    ): String = chatCompletion(
        model = model,
        messages = listOf(
            ChatMessage(role = "system", content = systemPrompt),
            ChatMessage(role = "user", content = userPrompt),
        ),
    )

    private suspend fun chatCompletion(
        model: String,
        messages: List<ChatMessage>,
    ): String {
        val request = ChatCompletionRequest(model = model, messages = messages)
        val parsed = postJsonAndDecode<ChatCompletionRequest, ChatCompletionResponse>(
            SarvamConfig.PATH_CHAT_COMPLETIONS,
            request,
            "chat/completions",
        )
        return parsed.choices.firstOrNull()?.message?.content?.takeIf { it.isNotBlank() }
            ?: throw SarvamException.MalformedResponseException(
                "chat/completions returned no message content " +
                    "(finish_reason=${parsed.choices.firstOrNull()?.finishReason})",
            )
    }

    private suspend inline fun <reified T : Any> postJson(path: String, body: T): HttpResponse {
        checkApiKey()
        return transportCall(path) {
            httpClient.post {
                url("${SarvamConfig.BASE_URL}$path")
                method = HttpMethod.Post
                header(SarvamConfig.HEADER_API_KEY, apiKey)
                headers.append(HttpHeaders.Accept, "application/json")
                // Ktor 3.x ContentNegotiation only serializes a DTO body when the request
                // carries an explicit JSON Content-Type. Without it the raw DTO reaches
                // HttpSend unconverted ("Fail to prepare request body for sending").
                headers.append(HttpHeaders.ContentType, "application/json")
                setBody(body)
            }
        }
    }

    private suspend fun postForm(path: String, body: OutgoingContent): HttpResponse {
        checkApiKey()
        return transportCall(path) {
            httpClient.post {
                url("${SarvamConfig.BASE_URL}$path")
                method = HttpMethod.Post
                header(SarvamConfig.HEADER_API_KEY, apiKey)
                headers.append(HttpHeaders.Accept, "application/json")
                setBody(body)
            }
        }
    }

    /**
     * POST a JSON body and decode the reply, with ONE bounded retry on
     * transient failures (network blips, 429/503 with a short Retry-After,
     * model overload, 5xx). The retry wraps post AND decode together: a 5xx
     * arrives as a normal [HttpResponse] and only throws inside [decodeJson]
     * via the error mapper, so retrying the request alone would miss it.
     * Everything else — bad key, exhausted quota, malformed body,
     * cancellation — rethrows immediately.
     *
     * Two reified parameters because the request DTO and the response DTO
     * are different types: [Req] flows into [postJson]'s serializer, [Res]
     * into [decodeJson]'s.
     */
    private suspend inline fun <reified Req : Any, reified Res : Any> postJsonAndDecode(
        path: String,
        body: Req,
        label: String,
    ): Res {
        var attempt = 0
        while (true) {
            try {
                return decodeJson<Res>(postJson(path, body), label)
            } catch (e: SarvamException) {
                val waitMs = retryDelayMs(e, attempt) ?: throw e
                Log.w(
                    TAG,
                    "$label attempt ${attempt + 1} failed " +
                        "(${e::class.java.simpleName}); retrying in ${waitMs}ms",
                )
                delay(waitMs)
                attempt += 1
            }
        }
    }

    /** Multipart twin of [postJsonAndDecode] — same retry policy, same reasons. */
    private suspend inline fun <reified T : Any> postFormAndDecode(
        path: String,
        body: OutgoingContent,
        label: String,
    ): T {
        var attempt = 0
        while (true) {
            try {
                return decodeJson<T>(postForm(path, body), label)
            } catch (e: SarvamException) {
                val waitMs = retryDelayMs(e, attempt) ?: throw e
                Log.w(
                    TAG,
                    "$label attempt ${attempt + 1} failed " +
                        "(${e::class.java.simpleName}); retrying in ${waitMs}ms",
                )
                delay(waitMs)
                attempt += 1
            }
        }
    }

    /**
     * How long to wait before the next attempt, or null to rethrow now.
     * Only transient classes retry, at most [MAX_ATTEMPTS] tries total. A
     * [SarvamException.RateLimitedException]'s server hint is honored only
     * when small ([MAX_RETRY_AFTER_SECONDS]) — a long wait means the quota
     * window is gone and stalling the turn is worse than failing it.
     */
    private fun retryDelayMs(e: SarvamException, attempt: Int): Long? {
        if (attempt + 1 >= MAX_ATTEMPTS) return null
        if (e is SarvamException.RateLimitedException) {
            val retryAfter = e.retryAfterSeconds
            if (retryAfter != null) {
                return if (retryAfter in 1..MAX_RETRY_AFTER_SECONDS) {
                    retryAfter * 1_000L
                } else {
                    null
                }
            }
        }
        val transient = e is SarvamException.NetworkException ||
            e is SarvamException.RateLimitedException ||
            e is SarvamException.ModelOverloadedException ||
            e is SarvamException.ServerException
        return if (transient) BASE_RETRY_DELAY_MS * (attempt + 1) else null
    }

    /**
     * Transport-level failures (timeout, DNS, connection reset, TLS hiccups)
     * surface as raw Ktor exceptions, which are NOT [SarvamException]s — left
     * unwrapped they would escape the orchestrator's typed catch and take the
     * calling coroutine down. Map them onto [SarvamException.NetworkException]
     * with the call's [label] so the failure is both typed and attributable.
     * Cancellation always passes through untouched.
     */
    private suspend fun <T> transportCall(label: String, block: suspend () -> T): T =
        try {
            block()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            throw SarvamException.NetworkException(
                "$label: ${e.message ?: e::class.java.simpleName}",
                e,
            )
        }

    private suspend inline fun <reified T : Any> decodeJson(
        response: HttpResponse,
        label: String,
    ): T {
        // Reading the body can drop mid-stream too; same mapping as the request.
        val text = transportCall(label) { response.bodyAsText() }
        SarvamErrorMapper.checkSuccess(response, text)?.let { throw it }
        return try {
            SarvamHttpClientFactory.json.decodeFromString<T>(text)
        } catch (e: Exception) {
            throw SarvamException.MalformedResponseException("$label: ${e.message}", e)
        }
    }

    private fun checkApiKey() {
        if (apiKey.isBlank()) throw SarvamException.MissingApiKeyException()
    }
}

/**
 * Best-effort container sniff for the recorded push-to-talk audio.
 *
 * [com.example.test1.ui.voice.MediaRecorderPttRecorder] emits WebM/Opus
 * (EBML magic `1A 45 DF A3`) or, on the rare device that rejects that
 * combination, MP4/AAC (ISO base-media `ftyp` box at offset 4). Both are in
 * Sarvam's STT allowlist, and so is the `application/octet-stream` fallback
 * used when the container is unrecognised — so the multipart part always
 * carries a Content-Type the server accepts instead of the bare "None" that
 * triggered a 400.
 */
internal fun sniffAudioMimeType(bytes: ByteArray): String {
    fun matchesAt(offset: Int, ascii: String): Boolean =
        bytes.size >= offset + ascii.length &&
            String(bytes, offset, ascii.length, Charsets.US_ASCII) == ascii

    // EBML / Matroska header — the WebM container Sarvam's docs recommend.
    if (bytes.size >= 4 &&
        bytes[0] == 0x1A.toByte() &&
        bytes[1] == 0x45.toByte() &&
        bytes[2] == 0xDF.toByte() &&
        bytes[3] == 0xA3.toByte()
    ) {
        return "audio/webm"
    }
    // ISO base-media container (MP4 / M4A) — the recorder's AAC fallback.
    if (matchesAt(4, "ftyp")) return "audio/mp4"
    // Ogg container (Opus/Vorbis).
    if (matchesAt(0, "OggS")) return "audio/ogg"
    // RIFF/WAVE.
    if (matchesAt(0, "RIFF") && matchesAt(8, "WAVE")) return "audio/wav"
    return "application/octet-stream"
}
