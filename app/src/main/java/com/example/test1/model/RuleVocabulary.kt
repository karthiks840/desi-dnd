package com.example.test1.model

/**
 * Fixed string vocabulary stored in the free-form `damage_formula` and
 * `on_fail_behavior` blueprint columns. Keeping these as constants (rather than
 * magic strings) lets [RuleType] evaluation in the DiceRuleEngine stay exhaustive.
 */
object DamageFormulas {
    /** CLOSEST_TO: damage = abs(roll - targetValue). */
    const val DIFF_FROM_TARGET = "DIFF_FROM_TARGET"

    /** THRESHOLD failure: fixed d6 damage. */
    const val FIXED_1D6 = "FIXED_1D6"

    /** THRESHOLD failure: fixed d8 damage. */
    const val FIXED_1D8 = "FIXED_1D8"

    /** THRESHOLD failure: fixed d12 damage. */
    const val FIXED_1D12 = "FIXED_1D12"
}

/** What happens to a player when they fail a rule. */
object OnFailBehaviors {
    /** Take the damage described by `damage_formula`, then proceed. */
    const val DAMAGE = "DAMAGE"

    /** Do not proceed through this exit/pathway this turn. */
    const val BLOCK = "BLOCK"

    /** Proceed anyway, no penalty (narrative-only failure). */
    const val PROCEED = "PROCEED"
}