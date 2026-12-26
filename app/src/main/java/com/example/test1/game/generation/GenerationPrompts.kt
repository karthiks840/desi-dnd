package com.example.test1.game.generation

import com.example.test1.game.prompts.PromptSource

/**
 * Prompt builders for the world generator (sarvam-105b via
 * [com.example.test1.data.remote.SarvamApiClient.generateWorld]).
 *
 * The prompt text itself lives in tunable markdown files under
 * `assets/prompts/` (see [PromptSource]); this class only fills in the
 * per-story placeholders. Prompts remain deterministic (no
 * timestamps/randomness) so tests can pin them. They demand strict
 * JSON output and forbid the model from emitting any game math — dice,
 * stats, targets, HP or pass/fail rules are added by Kotlin
 * ([HazardPlanner]) after the structure is validated.
 */
class GenerationPrompts(private val prompts: PromptSource) {

    // -----------------------------------------------------------------------
    // SPINE_KICKOFF
    // -----------------------------------------------------------------------

    fun spineSystemPrompt(): String = prompts.template("world-spine-system")

    /**
     * Empty setting/backstory values fall back to "invent one"
     * instructions so the model always receives a usable line.
     */
    fun spineUserPrompt(storyTitle: String, setting: String, backstory: String): String {
        val settingLine = setting.trim().ifEmpty { "Invent a setting rooted in Indian epic or history." }
        val backstoryLine = backstory.trim().ifEmpty { "Invent the situation that leads into the first scene." }
        return prompts.template("world-spine-user")
            .replace("{title}", storyTitle)
            .replace("{setting}", settingLine)
            .replace("{backstory}", backstoryLine)
    }

    // -----------------------------------------------------------------------
    // NODE_FILL
    // -----------------------------------------------------------------------

    fun fillSystemPrompt(): String = prompts.template("world-fill-system")

    fun fillUserPrompt(storyTitle: String, fromSceneTitle: String, toSceneTitle: String): String =
        prompts.template("world-fill-user")
            .replace("{title}", storyTitle)
            .replace("{from}", fromSceneTitle)
            .replace("{to}", toSceneTitle)
}