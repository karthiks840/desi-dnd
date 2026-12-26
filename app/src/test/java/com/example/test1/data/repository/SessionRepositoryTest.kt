package com.example.test1.data.repository

import com.example.test1.data.local.entity.CharacterClass
import com.example.test1.model.StatType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * D6 tests for [SessionRepository.buildHero] — the pure part of session
 * creation. The transactional DB path is exercised through the app itself;
 * what matters in a unit test is that every hero starts with exactly the
 * blueprint's stats and zero karma (no Sanskrit-flavored or invented fields).
 */
class SessionRepositoryTest {

    private val warrior = CharacterClass(
        id = 7,
        className = "Warrior",
        description = "Steel before speech",
        baseHp = 30,
        baseStrength = 16,
        baseWisdom = 10,
        baseCharisma = 12,
        abilityName = "Shield Slam",
        abilityDescription = "Knock a foe off their feet.",
        abilityStat = StatType.STRENGTH,
        abilityUsesPerSession = 1,
    )

    @Test
    fun `hero starts at full blueprint hp and max hp`() {
        val hero = SessionRepository.buildHero(sessionId = 1, playerId = 2, klass = warrior)
        assertEquals(warrior.baseHp, hero.hp)
        assertEquals(warrior.baseHp, hero.maxHp)
        assertEquals(warrior.baseHp, hero.hp)
    }

    @Test
    fun `hero stats come from the blueprint, karma starts at zero`() {
        val hero = SessionRepository.buildHero(sessionId = 1, playerId = 2, klass = warrior)
        assertEquals(7L, hero.characterId)
        assertEquals(16, hero.strength)
        assertEquals(10, hero.wisdom)
        assertEquals(12, hero.charisma)
        assertEquals(0, hero.karma)
    }

    @Test
    fun `hero has full ability uses and is alive`() {
        val hero = SessionRepository.buildHero(sessionId = 1, playerId = 2, klass = warrior)
        assertEquals(warrior.abilityUsesPerSession, hero.abilityUsesLeft)
        assertTrue(hero.isAlive)
    }

    @Test
    fun `hero name falls back to the class name when blank`() {
        val named = SessionRepository.buildHero(1, 2, warrior, "Arjun")
        assertEquals("Arjun", named.heroName)
        val fallback = SessionRepository.buildHero(1, 2, warrior, "   ")
        assertEquals("Warrior", fallback.heroName)
    }

    @Test
    fun `hero is bound to the given session and player`() {
        val hero = SessionRepository.buildHero(sessionId = 42, playerId = 99, klass = warrior)
        assertEquals(42L, hero.sessionId)
        assertEquals(99L, hero.playerId)
    }

    @Test
    fun `healer and spy blueprints map through the same pure builder`() {
        val healer = warrior.copy(id = 8, className = "Healer", baseHp = 22)
        val hero = SessionRepository.buildHero(1, 3, healer, "Chitra")
        assertEquals(22, hero.hp)
        assertEquals(8L, hero.characterId)
        assertNotNull(hero.heroName)
    }
}