package com.example.test1.data.remote

/**
 * Fixed configuration for the Sarvam AI stack used by Dharma & Dice.
 *
 * Every endpoint, model id and vocabulary constant the app talks to lives
 * here so the rest of [SarvamApiClient] stays free of magic strings.
 * Model ids are case-sensitive; wrong casing returns `404 not_found_error`.
 */
object SarvamConfig {

    /** REST base URL for all Sarvam endpoints. */
    const val BASE_URL: String = "https://api.sarvam.ai"

    /** Auth header name carrying the API subscription key. */
    const val HEADER_API_KEY: String = "api-subscription-key"

    // --- Endpoints ---------------------------------------------------------

    /** Speech-to-text (multipart, max 30 seconds of audio per request). */
    const val PATH_SPEECH_TO_TEXT: String = "/speech-to-text"

    /** sarvam-prism intent routing (typed questions, probabilities, no text). */
    const val PATH_SYSTEM_ONE: String = "/v2/systemone"

    /** OpenAI-compatible chat completions (narration + world generation). */
    const val PATH_CHAT_COMPLETIONS: String = "/v2/chat/completions"

    /** Text-to-speech (JSON in, base64 `audios` out; WAV unless overridden). */
    const val PATH_TEXT_TO_SPEECH: String = "/text-to-speech"

    // --- Models ------------------------------------------------------------

    /** STT model: transcribe / translate / verbatim / translit / codemix. */
    const val MODEL_SAARAS: String = "saaras:v4"

    /** Intent router: choice/noul/score questions with calibrated probabilities. */
    const val MODEL_PRISM: String = "sarvam-prism"

    /** Flagship chat model used for structured world generation. */
    const val MODEL_WORLD_GEN: String = "sarvam-105b"

    /** Dialogue-tuned chat model used for in-fiction narration. */
    const val MODEL_NARRATION: String = "sarvam-105b-conversations"

    /** TTS model: 200+ personas; default speaker `shubh_enhi_ads`. */
    const val MODEL_BULBUL: String = "bulbul:v4-flash"

    /**
     * The narrator's bulbul persona, always passed explicitly — the v4-flash
     * default speaker can change between releases, and every voice in the
     * game (live turns + "echoes of the road" replays) must match.
     * Persona ids are `<name>_<language>_<style>`, case-sensitive.
     */
    const val NARRATOR_SPEAKER: String = "varun_en_suspense"

    /**
     * The narrator's speaking speed. Bulbul `pace` runs 0.5–2.0 (default 1.0);
     * below 1.0 is slower — a slightly slowed read lands as more epic.
     */
    const val NARRATION_PACE: Double = 0.85

    /**
     * The narrator's expressiveness. Bulbul `temperature` runs 0.01–1.0
     * (default 0.6); higher means more dynamic delivery. Bulbul has no
     * SSML/emotion tags, so pace + temperature (plus the punctuation the
     * narration model writes) are the modulation dials.
     */
    const val NARRATION_TTS_TEMPERATURE: Double = 0.75

    // --- Domain vocabulary -------------------------------------------------

    /**
     * Pseudo-exit offered to sarvam-prism alongside the real blueprint exits.
     * When it wins, the orchestrator asks the narration model to investigate
     * instead of moving the party through a linked pathway.
     */
    const val CUSTOM_INVESTIGATE_EXIT_ID: String = "CUSTOM_INVESTIGATE"

    /** Question id used for the single intent-routing question. */
    const val INTENT_QUESTION_ID: String = "intent"

    // --- Limits (enforced client-side before hitting the wire) -------------

    /** TTS `text` limit per request (characters). */
    const val MAX_TTS_TEXT_CHARS: Int = 2_500

    /** REST STT accepts audio up to 30 seconds. */
    const val STT_MAX_SECONDS: Int = 30

    /** prism `choice` accepts 2..255 options; one slot is CUSTOM_INVESTIGATE. */
    const val PRISM_MIN_REAL_EXITS: Int = 1
    const val PRISM_MAX_REAL_EXITS: Int = 254

    /** prism refuses generation knobs; we must never send them. */
    // (no temperature / stream / max_tokens on /v2/systemone — documented here
    //  so nobody "helpfully" adds them later)
}