package com.example.test1.ui.onboarding

import android.content.Context

/**
 * First-launch / first-campaign gates, persisted in one small
 * SharedPreferences file. No Room schema involved — these are pure UI
 * flags, so the database version never moves for them.
 */
object OnboardingStore {

    private const val PREFS = "dharma_dice_prefs"
    private const val KEY_ONBOARDING_DONE = "onboarding_done"
    private const val KEY_CAMPAIGN_INTROS = "campaign_intros_played"

    /** True once the welcome slides have been dismissed (ever). */
    fun isOnboardingDone(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ONBOARDING_DONE, false)

    fun markOnboardingDone(context: Context) {
        prefs(context).edit().putBoolean(KEY_ONBOARDING_DONE, true).apply()
    }

    /**
     * True when the campaign-start audio intro (Sarvam/Gemini mention +
     * campaign hook) has already played for this session id. Per-campaign:
     * resuming the same saga never replays it, a new campaign gets it once.
     */
    fun hasCampaignIntro(context: Context, sessionId: Long): Boolean =
        introSet(context).contains(sessionId.toString())

    fun markCampaignIntro(context: Context, sessionId: Long) {
        val updated = introSet(context).toMutableSet()
        updated += sessionId.toString()
        prefs(context).edit().putStringSet(KEY_CAMPAIGN_INTROS, updated).apply()
    }

    private fun introSet(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_CAMPAIGN_INTROS, emptySet()).orEmpty()

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}