package com.example.test1.ui.model

/**
 * A retained snapshot of one player dice roll — what was rolled and what
 * it was rolled against — so the dice block can be kept on screen after
 * the verdict lands, and re-opened by hand at any time during the round.
 *
 * Produced by [com.example.test1.ui.play.PlayTableViewModel] from the
 * challenge awaiting the roll plus the faces the two dice actually
 * showed; never recomputed or re-rolled for display.
 */
data class DiceRollRecord(
    /**
     * The turn this roll belongs to — the record dies with the next turn.
     * Null from the moment the dice settle until the turn commits: the
     * turn number is assigned inside the turn transaction, after the roll.
     */
    val turnNumber: Int?,
    /** The pending check's id (Room challenge id) — unique per roll. */
    val challengeId: Long,
    /** The player stat the roll added — e.g. `martial prowess`. */
    val statLabel: String,
    /** The stat modifier the roll added. */
    val statValue: Int,
    /** The two genuine d6 faces the dice showed. */
    val faces: Pair<Int, Int>,
    /** The difficulty the total had to beat. */
    val targetValue: Int,
) {
    /** The total as the app judges it: d1 + d2 + stat modifier. */
    val total: Int get() = faces.first + faces.second + statValue
}