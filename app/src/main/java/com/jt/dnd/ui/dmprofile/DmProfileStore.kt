package com.jt.dnd.ui.dmprofile

import android.content.Context
import java.util.UUID
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * The DM style-profile store: three curated presets plus user-created
 * variants, persisted as JSON in one SharedPreferences file. Like
 * [com.jt.dnd.ui.onboarding.OnboardingStore], no Room schema is involved —
 * these are pure UI preferences, so the database version never moves.
 *
 * Every read is defensive: a corrupt store re-seeds from the presets, and
 * [activeStyleNotes] never throws — the narration path must not fail over
 * a cosmetic preference.
 */
object DmProfileStore {

    private const val PREFS = "dharma_dice_dm_profiles"
    private const val KEY_PROFILES = "profiles_v1"
    private const val KEY_ACTIVE = "active_profile_v1"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** All profiles: presets first, then customs in creation order. */
    @Synchronized
    fun all(context: Context): List<DmProfile> {
        val raw = prefs(context).getString(KEY_PROFILES, null)
        if (raw == null) {
            save(context, KEY_PROFILES, encode(DmProfilePresets.ALL))
            prefs(context).edit().putString(KEY_ACTIVE, DmProfilePresets.DEFAULT_ID).apply()
            return DmProfilePresets.ALL
        }
        return try {
            json.decodeFromString<List<DmProfile>>(raw)
        } catch (_: Exception) {
            // Corrupt or stale shape — fall back to a clean seed rather than
            // losing the table's voice entirely.
            save(context, KEY_PROFILES, encode(DmProfilePresets.ALL))
            DmProfilePresets.ALL
        }
    }

    /** Id of the active profile, falling back to the default preset. */
    fun activeId(context: Context): String {
        val stored = prefs(context).getString(KEY_ACTIVE, null)
        val known = all(context).any { it.id == stored }
        return if (stored != null && known) stored else DmProfilePresets.DEFAULT_ID
    }

    /** The active profile; never null (defaults to Classic Sutradhar). */
    fun active(context: Context): DmProfile =
        all(context).firstOrNull { it.id == activeId(context) } ?: DmProfilePresets.CLASSIC_SUTRADHAR

    /** Make [id] the table's voice, if it exists. */
    fun setActive(context: Context, id: String) {
        if (all(context).any { it.id == id }) {
            prefs(context).edit().putString(KEY_ACTIVE, id).apply()
        }
    }

    /** Create a custom profile and return it (it is not auto-activated). */
    @Synchronized
    fun create(context: Context, name: String, styleNotes: String): DmProfile {
        val profile = DmProfile(
            id = newCustomId(),
            name = name.trim(),
            tagline = "",
            styleNotes = styleNotes.trim(),
        )
        val updated = all(context) + profile
        save(context, KEY_PROFILES, encode(updated))
        return profile
    }

    /** Copy any profile into an editable custom one; returns the copy. */
    @Synchronized
    fun duplicate(context: Context, id: String): DmProfile? {
        val source = all(context).firstOrNull { it.id == id } ?: return null
        val copy = source.copy(
            id = newCustomId(),
            name = "${source.name} (Copy)",
            builtin = false,
        )
        save(context, KEY_PROFILES, encode(all(context) + copy))
        return copy
    }

    /** Rename / re-edit a custom profile. Returns false for builtins. */
    @Synchronized
    fun updateCustom(context: Context, id: String, name: String, styleNotes: String): Boolean {
        val current = all(context)
        val index = current.indexOfFirst { it.id == id && !it.builtin }
        if (index < 0) return false
        val updated = current.toMutableList().apply {
            set(index, current[index].copy(name = name.trim(), styleNotes = styleNotes.trim()))
        }
        save(context, KEY_PROFILES, encode(updated))
        return true
    }

    /**
     * Delete a custom profile. Returns false when the id is unknown or a
     * builtin (presets are never deleted). If the deleted profile was
     * active, the default preset takes over.
     */
    @Synchronized
    fun deleteCustom(context: Context, id: String): Boolean {
        val current = all(context)
        val target = current.firstOrNull { it.id == id && !it.builtin } ?: return false
        save(context, KEY_PROFILES, encode(current - target))
        if (activeId(context) == id) {
            prefs(context).edit().putString(KEY_ACTIVE, DmProfilePresets.DEFAULT_ID).apply()
        }
        return true
    }

    /**
     * The active profile's style notes for the narrator, trimmed; "" when
     * nothing is set. Never throws — the turn pipeline treats this as
     * strictly additive seasoning.
     */
    fun activeStyleNotes(context: Context): String = try {
        active(context).styleNotes.trim()
    } catch (_: Exception) {
        ""
    }

    private fun newCustomId() = "custom-${UUID.randomUUID()}"

    private fun encode(profiles: List<DmProfile>): String = json.encodeToString(profiles)

    private fun save(context: Context, key: String, value: String) {
        prefs(context).edit().putString(key, value).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
