package com.example.test1.game.engine

import kotlin.random.Random

/**
 * The single check die shared by all rule types (a d6). Damage dice are chosen
 * by the rule's `damage_formula` — see [com.example.test1.model.DamageFormulas].
 */
const val CHECK_DIE_SIDES = 6

/**
 * Injectable randomness source so [DiceRuleEngine] can be unit-tested with
 * deterministic dice. Production code uses [DefaultDiceRoller].
 */
fun interface DiceRoller {
    /** Roll a fair die with the given number of sides, inclusive `1..sides`. */
    fun roll(sides: Int): Int
}

/** Production [DiceRoller] backed by [kotlin.random.Random.Default]. */
class DefaultDiceRoller(private val random: Random = Random.Default) : DiceRoller {
    override fun roll(sides: Int): Int = random.nextInt(1, sides + 1)
}
