package com.example.test1.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

/**
 * Builds the shared [HttpClient] used by [SarvamApiClient]: CIO engine,
 * tolerant-but-typed Json, and sane timeouts. Owns the single Json instance
 * so every DTO serializes identically everywhere.
 *
 * Tests must not share this client — pass a `MockEngine` instance to
 * [buildWithEngine] instead (ktor-client-mock lives on the test classpath).
 */
object SarvamHttpClientFactory {

    /** App-wide Json: unknown keys ignored (APIs evolve), nulls stay explicit. */
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = false
        explicitNulls = false
    }

    private val lock = Any()

    @Volatile
    private var instance: HttpClient? = null

    /** Process-wide client; created lazily, safe under concurrency. */
    fun shared(): HttpClient = instance ?: synchronized(lock) {
        instance ?: build().also { instance = it }
    }

    /** Fresh CIO-backed client with the standard configuration. */
    fun build(): HttpClient = HttpClient(CIO) { commonConfig() }

    /**
     * Build around a pre-created engine — the seam for unit tests, which
     * pass `MockEngine { addHandler { … } }` from the test classpath.
     * Timeouts still apply via the client-level HttpTimeout plugin.
     */
    fun buildWithEngine(engine: HttpClientEngine): HttpClient =
        HttpClient(engine) { commonConfig() }

    private fun io.ktor.client.HttpClientConfig<out HttpClientEngineConfig>.commonConfig() {
        // Status codes are mapped by SarvamErrorMapper, never auto-thrown.
        expectSuccess = false
        install(ContentNegotiation) {
            json(json)
        }
        install(HttpTimeout) {
            requestTimeoutMillis = 60_000L
            connectTimeoutMillis = 15_000L
            socketTimeoutMillis = 60_000L
        }
    }
}
