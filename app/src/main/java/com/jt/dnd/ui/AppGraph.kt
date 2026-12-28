package com.jt.dnd.ui

import android.content.Context
import com.jt.dnd.data.image.ResponseImageCache
import com.jt.dnd.data.image.StoryImageCache
import com.jt.dnd.data.local.AppDatabase
import com.jt.dnd.data.remote.GeminiImageClient
import com.jt.dnd.data.remote.SarvamApiClient
import com.jt.dnd.data.repository.RoomTurnStore
import com.jt.dnd.data.repository.SessionRepository
import com.jt.dnd.data.repository.StoryRepository
import com.jt.dnd.game.engine.DefaultDiceRoller
import com.jt.dnd.game.engine.DiceRuleEngine
import com.jt.dnd.game.prompts.PromptSource
import com.jt.dnd.game.turn.TurnOrchestrator
import com.jt.dnd.ui.dmprofile.DmProfileStore

/**
 * Dependency locator for the D6 UI layer. Populated once from
 * [com.jt.dnd.DharmaDiceApp] in `MainActivity` before the nav host is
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

    /** Set from [com.jt.dnd.DharmaDiceApp] alongside [database]. */
    lateinit var promptSource: PromptSource

    /**
     * Application context for the UI-preference stores (DM style profiles).
     * Set by [com.jt.dnd.MainActivity] before the first composition; null
     * until then — the turn pipeline reads a null context as "no notes".
     */
    var appContext: Context? = null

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
            styleNotes = { appContext?.let { DmProfileStore.activeStyleNotes(it) } ?: "" },
        )
    }
}