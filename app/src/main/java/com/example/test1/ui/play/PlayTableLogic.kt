package com.example.test1.ui.play

import com.example.test1.game.turn.RollStage
import com.example.test1.model.RuleType

/**
 * Pure, UI-agnostic helpers for the Play Table, unit-testable without
 * Android or Room.
 */
object PlayTableLogic {

    /**
     * The effective rule behind a matched exit, or null when no hazard card
     * should appear. An exit with [RuleType.NONE] never reveals a hazard;
     * otherwise its linked pathway's rule wins when that pathway exists and
     * carries a real rule of its own (the linked-pathway rule), else the
     * exit's own rule applies.
     */
    fun hazardRuleType(exitRuleType: RuleType, pathwayRuleType: RuleType?): RuleType? {
        if (exitRuleType == RuleType.NONE) return null
        return if (pathwayRuleType != null && pathwayRuleType != RuleType.NONE) {
            pathwayRuleType
        } else {
            exitRuleType
        }
    }

    /**
     * Compact English subtitle line under the narration text: the first
     * sentence, trimmed to [maxChars]. The narration model writes short
     * in-fiction prose; surfacing its opening line keeps the subtitle
     * readable while the Sutradhar keeps speaking.
     */
    fun subtitleFor(narration: String, maxChars: Int = 110): String {
        val trimmed = narration.trim()
        if (trimmed.isEmpty()) return ""
        val sentenceEnd = trimmed.indexOfFirst { it == '.' || it == '!' || it == '?' }
        val firstSentence = if (sentenceEnd in 1 until trimmed.length) {
            trimmed.substring(0, sentenceEnd + 1)
        } else {
            trimmed
        }
        return if (firstSentence.length <= maxChars) {
            firstSentence
        } else {
            firstSentence.take(maxChars - 1).trimEnd() + "…"
        }
    }

    /**
     * Pass-and-play rotation: the next speaker after [currentPlayerId] among
     * [alivePlayerIds] (seat order), wrapping around. Unknown or dead current
     * players hand the table to the first living one. Returns null when the
     * party is empty.
     */
    fun nextSpeaker(currentPlayerId: Long?, alivePlayerIds: List<Long>): Long? {
        if (alivePlayerIds.isEmpty()) return null
        val currentIndex = alivePlayerIds.indexOf(currentPlayerId)
        val nextIndex = if (currentIndex < 0) 0 else (currentIndex + 1) % alivePlayerIds.size
        return alivePlayerIds[nextIndex]
    }

    /** The first living player, used to seed the table. */
    fun firstSpeaker(alivePlayerIds: List<Long>): Long? = alivePlayerIds.firstOrNull()

    // ------------------------------------------------------- echoes & eggs

    /**
     * Easter-egg trail: a narration line "resonates" when it carries one of
     * the words the old storytellers consider blessed. Resonant echoes are
     * marked with a ✦ in the archive so curious players can find them.
     */
    private val ResonancePattern = Regex(
        "\\b(dharma|karma|fate|destiny|providence|cosmic|sacred|eternal|om)\\b",
        RegexOption.IGNORE_CASE,
    )

    fun isResonant(narration: String): Boolean = ResonancePattern.containsMatchIn(narration)

    /**
     * The planted easter egg: once the session has outlived
     * [SECRET_ECHO_TURN] turns, the archive itself whispers a hidden line.
     * Pure Kotlin — no API call, no LLM; the egg is found by playing,
     * not by asking.
     */
    const val SECRET_ECHO_TURN = 7

    fun secretEchoFor(maxTurnNumber: Int): String? =
        if (maxTurnNumber >= SECRET_ECHO_TURN) {
            "The dice box remembers turn seven: a sigil glimmers for whoever " +
                "listens twice. Replay an echo beneath its light, and the " +
                "sigil will remember your name."
        } else {
            null
        }

    // ------------------------------------------------------- roll reminders

    /**
     * The roll reminder for a pending check — spoken aloud by the narrator
     * AND shown on screen. Templated, never LLM-written: instant, free, and
     * identical every time, e.g. "Arjun — Strength check, DC 15. Roll the
     * dice." The [RollStage.PATHWAY] beat warns that the trial lives on the
     * linked path rather than the exit just cleared.
     */
    fun rollPrompt(
        heroName: String,
        statLabel: String,
        targetValue: Int,
        stage: RollStage,
    ): String {
        val stat = statLabel.replaceFirstChar { it.uppercase() }
        val trial = when (stage) {
            RollStage.EXIT -> "$heroName — $stat check, DC $targetValue."
            RollStage.PATHWAY -> "$heroName — the path holds a trial: $stat check, DC $targetValue."
        }
        return "$trial Roll the dice."
    }

    // ------------------------------------------------- campaign start intro

    /**
     * The campaign-start audio intro — spoken once per session when the
     * table opens. It does three beats in order: names the two AIs sharing
     * the table (Sarvam = voice, Gemini = art), hooks the campaign with the
     * story's own opening line, then hands the table back to the players
     * for the first challenge. Templated, never LLM-written: free, instant
     * and identical every time (the TTS clip is cached like any other).
     *
     * [storyContext] is the story's backstory (or setting as fallback); only
     * its first sentence is used so the intro stays a brief hook.
     */
    fun campaignIntroText(sessionName: String, storyContext: String?): String {
        val hook = storyContext
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { context ->
                val sentenceEnd = context.indexOfFirst { it == '.' || it == '!' || it == '?' }
                val firstSentence = if (sentenceEnd > 0) {
                    context.substring(0, sentenceEnd + 1)
                } else {
                    context
                }
                val trimmed = if (firstSentence.length <= CAMPAIGN_HOOK_MAX_CHARS) {
                    firstSentence
                } else {
                    firstSentence.take(CAMPAIGN_HOOK_MAX_CHARS - 1).trimEnd() + "…"
                }
                " Now, the saga begins: $trimmed"
            }
            .orEmpty()
        return "Welcome, travelers, to $sessionName! " +
            "Two AIs share this table. Sarvam AI is the voice of the table — " +
            "it listens to your push-to-talk, routes your intents, and speaks " +
            "every outcome aloud. Gemini paints the scenes — fresh artwork " +
            "drawn for each moment you reach." +
            hook +
            " When you are ready, hold your card and speak your first deed — " +
            "the dice await."
    }

    /** Longest the story hook may run before it is trimmed. */
    private const val CAMPAIGN_HOOK_MAX_CHARS = 220
}