package com.example.test1.game.prompts

import android.content.res.AssetManager
import java.util.concurrent.ConcurrentHashMap

/**
 * Raw source for the tunable LLM prompt templates. Templates ship as
 * markdown files under `assets/prompts/` so they can be fine-tuned
 * without touching Kotlin code; [template] receives the file name
 * without the `.md` extension (e.g. `"narration-system"`).
 *
 * Implementations must return the template verbatim (trimming is the
 * loader's job). Unit tests substitute marker-returning fakes so the
 * wiring from file to wire is provable without the Android runtime.
 */
fun interface PromptSource {

    /** The raw markdown template for [name]. */
    fun template(name: String): String
}

/**
 * [PromptSource] backed by the app's bundled asset files. Each template
 * is read once and cached for the life of the process — assets never
 * change while it runs. A missing file surfaces as [java.io.FileNotFoundException]
 * from the caller's own error handling (generation jobs fail visibly,
 * turns fail diegetically).
 */
class AssetPromptSource(private val assets: AssetManager) : PromptSource {

    private val cache = ConcurrentHashMap<String, String>()

    override fun template(name: String): String = cache.getOrPut(name) {
        assets.open("$PROMPT_DIR/$name.md").bufferedReader().use { it.readText().trim() }
    }

    private companion object {
        const val PROMPT_DIR = "prompts"
    }
}