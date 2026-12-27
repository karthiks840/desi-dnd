package com.example.test1.game.engine

import kotlin.random.Random

/**
 * The check dice shared by all rule types: two six-sided dice (classic DnD
 * style, 2d6 + stat vs DC). Damage dice are chosen by the rule's
 * `damage_formula` — see [com.example.test1.model.DamageFormulas].
 */
const val CHECK_DIE_SIDES = 6
const val CHECK_DIE_COUNT = 2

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
