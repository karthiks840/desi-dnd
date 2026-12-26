package com.example.test1.data.remote

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression guards for the STT multipart wire shape.
 *
 * Two live 400s shaped these tests:
 *
 *  1. Ktor 3.6.3 auto-generates `form-data; name="<key>"` for every part and
 *     *appends* any custom `Content-Disposition` value for the same key onto
 *     that same line, joined with `"; "`. Passing the full disposition emitted
 *     a garbled duplicate (`form-data; name="file"; form-data; name="file"; …`)
 *     rejected with "the name must be provided".
 *
 *  2. Ktor emits no `Content-Type` for a raw ByteArray part, so Sarvam saw the
 *     file type as `None` and rejected it ("Invalid file type: None"). The part
 *     now carries an explicitly sniffed container type.
 *
 * These tests drive the real [SarvamApiClient.transcribe] path through a
 * [MockEngine], serialise the captured request body back to raw bytes, and
 * assert each part's disposition is well-formed and the file part declares a
 * Content-Type. Any regression fails here instead of surfacing as a live 400.
 */
class TranscribeMultipartRegressionTest {

    private val testKey = "test-key-123"

    /** WebM/Matroska EBML magic followed by a little payload. */
    private val webmBytes = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0x01, 0x02, 0x03)

    /** Serialise an outgoing multipart body back to its raw wire text. */
    private suspend fun wireTextOf(body: Any): String = coroutineScope {
        val multipart = body as? MultiPartFormDataContent
            ?: error("expected MultiPartFormDataContent, got ${body::class.simpleName}")
        val channel = ByteChannel(autoFlush = true)
        val lines = StringBuilder()
        val collector = launch {
            while (true) {
                val line = channel.readUTF8Line() ?: break
                lines.append(line).append('\n')
            }
        }
        multipart.writeTo(channel)
        channel.close()
        collector.join()
        lines.toString()
    }

    private suspend fun captureWire(audio: ByteArray): String {
        var capturedBody: Any? = null
        val http = SarvamHttpClientFactory.buildWithEngine(
            MockEngine.create {
                addHandler { request: HttpRequestData ->
                    capturedBody = request.body
                    respond(
                        content = """{"request_id":"r1","transcript":"ok","language_code":"hi-IN"}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            }
        )
        SarvamApiClient(http, testKey).transcribe(audio)
        return wireTextOf(requireNotNull(capturedBody) { "request body was not captured" })
    }

    @Test
    fun `transcribe sends a single well-formed disposition per part`() = runBlocking {
        val wire = captureWire(webmBytes)

        // The file part must carry exactly one disposition, naming the file.
        assertTrue(
            "file part disposition must be present and well-formed:\n$wire",
            wire.contains("Content-Disposition: form-data; name=\"file\"; filename=\"audio.webm\""),
        )
        // The regression signature: a duplicated/garbled disposition line.
        assertTrue(
            "disposition must not be duplicated or garbled:\n$wire",
            !wire.contains("form-data; name=\"file\"; form-data"),
        )
        // Every Content-Disposition line must be a single, clean
        // `form-data; name=…` (optionally with filename=…) — no stray fragments.
        val dispositions = wire.lineSequence()
            .filter { it.startsWith("Content-Disposition:") }
            .toList()
        assertEquals("expected 4 parts (file/model/mode/language_code), got ${dispositions.size}", 4, dispositions.size)
        for (line in dispositions) {
            assertTrue(
                "malformed disposition: $line",
                line.matches(Regex("Content-Disposition: form-data; name=\"[a-z_]+\"(; filename=\"[^\"]*\")?")),
            )
        }
    }

    @Test
    fun `transcribe declares a sniffed content-type on the file part`() = runBlocking {
        val wire = captureWire(webmBytes)
        assertTrue(
            "file part must carry an explicit Content-Type:\n$wire",
            wire.contains("Content-Type: audio/webm"),
        )
    }

    @Test
    fun `sniffAudioMimeType recognises the containers Sarvam accepts`() {
        assertEquals("audio/webm", sniffAudioMimeType(webmBytes))
        // ISO base media: 4 size bytes then the 'ftyp' major-brand box.
        assertEquals("audio/mp4", sniffAudioMimeType(byteArrayOf(0, 0, 0, 0x20, 0x66, 0x74, 0x79, 0x70)))
        assertEquals("audio/ogg", sniffAudioMimeType("OggS".toByteArray(Charsets.US_ASCII)))
        // RIFF chunk: "RIFF" + 4-byte size + "WAVE" (WAVE lands at offset 8).
        val wav = "RIFF".toByteArray(Charsets.US_ASCII) +
            byteArrayOf(0, 0, 0, 0) +
            "WAVE".toByteArray(Charsets.US_ASCII)
        assertEquals("audio/wav", sniffAudioMimeType(wav))
        // Unrecognised / empty → the server-allowed generic fallback.
        assertEquals("application/octet-stream", sniffAudioMimeType(byteArrayOf(1, 2, 3, 4)))
        assertEquals("application/octet-stream", sniffAudioMimeType(ByteArray(0)))
    }
}
