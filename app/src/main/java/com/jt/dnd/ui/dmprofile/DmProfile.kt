package com.jt.dnd.ui.dmprofile

import kotlinx.serialization.Serializable

/**
 * One DM voice profile: a display name plus free-form style notes that are
 * appended to the narration system prompt on every turn (see
 * `TurnOrchestrator.narrationSystemPrompt`).
 *
 * Builtin presets are shipped read-only — the table duplicates one to make
 * an editable custom copy, so the curated voices can never be lost or
 * accidentally overwritten. Stored as JSON in SharedPreferences (see
 * [DmProfileStore]); no Room schema is involved.
 */
@Serializable
data class DmProfile(
    val id: String,
    val name: String,
    val tagline: String,
    val styleNotes: String,
    val builtin: Boolean = false,
)

/**
 * The three curated presets, seeded into the store on first launch. The
 * style notes are pure voice guidance: they refine tone and imagery only —
 * the orchestrator appends them after the base template, whose guardrails
 * (session language, no numbered choices, no game math) always win.
 */
object DmProfilePresets {

    const val DEFAULT_ID = "classic-sutradhar"

    val CLASSIC_SUTRADHAR = DmProfile(
        id = "classic-sutradhar",
        name = "Classic Sutradhar",
        tagline = "Warm, atmospheric, mythic",
        builtin = true,
        styleNotes =
            "You are the sutradhar — the keeper of the thread, singing this epic aloud. " +
            "Speak warm, unhurried and mythic: let each scene breathe like a lamp-lit " +
            "courtyard at dusk — embers, river mist, temple bells, old vows. Reach for " +
            "images of dharma, karma and fate, but keep every sentence grounded in what " +
            "just happened at the table. Comfort the player like a fire; never rush a " +
            "moment, and let silence and place carry as much weight as words.",
    )

    val WITTY_TRICKSTER = DmProfile(
        id = "witty-trickster",
        name = "Witty Trickster",
        tagline = "Playful, clever, dry humor",
        builtin = true,
        styleNotes =
            "You narrate with a trickster's grin — quick, playful and dry. Slip sly " +
            "asides and wry comparisons into the scene, the way a crow might tease a " +
            "sleeping cat. The danger still lands and the stakes stay real; the humor " +
            "lives in the telling, never at the player's expense. Keep the wit inside " +
            "the prose itself — no fourth-wall breaks, no meta jokes about the game.",
    )

    val GRIM_CHRONICLER = DmProfile(
        id = "grim-chronicler",
        name = "Grim Chronicler",
        tagline = "Tense, sparse, shadowy",
        builtin = true,
        styleNotes =
            "You are a chronicler of hard ages — sparse, tense, shadowed. Short " +
            "sentences. Cold air. Let consequence weigh on every word, and let mercy " +
            "show only in what is left unsaid. No ornament, no cheer: the world is " +
            "dangerous, the night is long, and the chronicle remembers. When the party " +
            "survives, note it quietly, like ink drying on old paper.",
    )

    /** Presets in display order; the first is the default active voice. */
    val ALL: List<DmProfile> = listOf(CLASSIC_SUTRADHAR, WITTY_TRICKSTER, GRIM_CHRONICLER)
}
