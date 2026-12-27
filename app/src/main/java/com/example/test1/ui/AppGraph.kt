package com.example.test1.ui

import com.example.test1.data.image.ResponseImageCache
import com.example.test1.data.image.StoryImageCache
import com.example.test1.data.local.AppDatabase
import com.example.test1.data.remote.GeminiImageClient
import com.example.test1.data.remote.SarvamApiClient
import com.example.test1.data.repository.RoomTurnStore
import com.example.test1.data.repository.SessionRepository
import com.example.test1.data.repository.StoryRepository
import com.example.test1.game.engine.DefaultDiceRoller
import com.example.test1.game.engine.DiceRuleEngine
import com.example.test1.game.prompts.PromptSource
import com.example.test1.game.turn.TurnOrchestrator

/**
 * Dependency locator for the D6 UI layer. Populated once from
 * [com.example.test1.DharmaDiceApp] in `MainActivity` before the nav host is
 * drawn; ViewModels pull their collaborators from here (no Hilt, no manual
 * factory plumbing).
 *
 * The Sarvam client and the turn orchestrator are lazy so a missing
 * `SARVAM_API_KEY` only fails when a turn is actually attempted — the UI
 * still loads, and [TurnOrchestrator] surfaces the failure diegetically
 * through `TurnResult.Failed`.
 */
object AppGraph {

    lateinit var database: AppDatabase

    /** Set from [com.example.test1.DharmaDiceApp] alongside [database]. */
    lateinit var promptSource: PromptSource

    /** Scene-art disk cache; UI reads generated paintings through this. */
    lateinit var imageCache: StoryImageCache

    /** Per-response banner-art disk cache; UI reads through this. */
    lateinit var responseImageCache: ResponseImageCache

    /**
     * Gemini image client for the per-response banner art. Lazy so a missing
     * `GEMINI_API_KEY` only fails art generation — the table never blocks.
     */
    val geminiImageClient: GeminiImageClient by lazy { GeminiImageClient.create() }

    val storyRepository: StoryRepository by lazy { StoryRepository(database) }

    val sessionRepository: SessionRepository by lazy { SessionRepository(database) }

    val sarvamApi: SarvamApiClient by lazy { SarvamApiClient.create() }

    /**
     * The single turn pipeline the Play Table drives: STT → prism →
     * Kotlin-owned dice → one transaction → narration → TTS.
     */
    val turnOrchestrator: TurnOrchestrator by lazy {
        TurnOrchestrator(
            api = sarvamApi,
            store = RoomTurnStore(database),
            engine = DiceRuleEngine(DefaultDiceRoller()),
            prompts = promptSource,
        )
    }
}