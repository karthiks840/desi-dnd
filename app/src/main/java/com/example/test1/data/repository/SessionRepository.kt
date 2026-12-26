package com.example.test1.data.repository

import androidx.room.withTransaction
import com.example.test1.data.local.AppDatabase
import com.example.test1.data.local.entity.CharacterClass
import com.example.test1.data.local.entity.Player
import com.example.test1.data.local.entity.PlayerInSession
import com.example.test1.data.local.entity.Session
import com.example.test1.data.local.entity.SessionPlayerCharacter
import com.example.test1.model.GenStatus
import com.example.test1.model.SessionStatus

/** One hero the table wants to field when a session is created. */
data class PlayerDraft(
    val displayName: String,
    val preferredLanguage: String = "en-IN",
    val classId: Long,
)

/**
 * Write side of the session layer for the D6 UI: creates a playthrough in a
 * single Room transaction — the session row (playhead pinned to the story's
 * first MAIN node), one [Player] + [PlayerInSession] seat per draft, and a
 * [SessionPlayerCharacter] built from the blueprint [CharacterClass] base
 * stats. Blueprint rows are only ever read here.
 */
class SessionRepository(private val database: AppDatabase) {

    /**
     * Returns the new session id, or null when the story cannot be played yet
     * (missing, not READY, no start node), the party size is out of bounds, or
     * a draft references an unknown class.
     */
    suspend fun createSession(
        storyId: Long,
        sessionName: String,
        languageCode: String,
        players: List<PlayerDraft>,
    ): Long? = database.withTransaction {
        val story = database.storyDao().getById(storyId) ?: return@withTransaction null
        val startNodeId = story.startNodeId
        if (story.genStatus != GenStatus.READY || startNodeId == null) return@withTransaction null
        if (players.size !in 2..4) return@withTransaction null

        // Resolve every class up front so a bad draft fails before any insert.
        val classes = players.map { draft ->
            database.characterClassDao().getById(draft.classId)
                ?: return@withTransaction null
        }

        val now = System.currentTimeMillis()
        val sessionId = database.sessionDao().insert(
            Session(
                storyId = storyId,
                sessionName = sessionName.trim().ifBlank { story.title },
                languageCode = languageCode,
                currentNodeId = startNodeId,
                status = SessionStatus.ACTIVE,
                createdAt = now,
                updatedAt = now,
            ),
        )
        players.forEachIndexed { index, draft ->
            val playerId = database.playerDao().insert(
                Player(
                    displayName = draft.displayName.trim(),
                    preferredLanguage = draft.preferredLanguage,
                    createdAt = now,
                ),
            )
            database.playerInSessionDao().insert(
                PlayerInSession(
                    sessionId = sessionId,
                    playerId = playerId,
                    turnOrder = index,
                    joinedAt = now,
                ),
            )
            database.sessionPlayerCharacterDao().upsert(
                buildHero(
                    sessionId = sessionId,
                    playerId = playerId,
                    klass = classes[index],
                    heroName = draft.displayName.trim(),
                ),
            )
        }
        sessionId
    }

    companion object {

        /**
         * Pure blueprint-class → hero mapping: fresh hero at full HP, class
         * base stats, zero karma, full ability uses. Unit-testable without a
         * database.
         */
        fun buildHero(
            sessionId: Long,
            playerId: Long,
            klass: CharacterClass,
            heroName: String = "",
        ): SessionPlayerCharacter = SessionPlayerCharacter(
            sessionId = sessionId,
            playerId = playerId,
            characterId = klass.id,
            heroName = heroName.ifBlank { klass.className },
            hp = klass.baseHp,
            maxHp = klass.baseHp,
            strength = klass.baseStrength,
            wisdom = klass.baseWisdom,
            charisma = klass.baseCharisma,
            karma = 0,
            abilityUsesLeft = klass.abilityUsesPerSession,
            isAlive = true,
        )
    }
}