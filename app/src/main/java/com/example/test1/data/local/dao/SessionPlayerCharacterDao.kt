package com.example.test1.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.test1.data.local.entity.SessionPlayerCharacter
import kotlinx.coroutines.flow.Flow

/**
 * Live hero state for one playthrough. All mutations happen inside the
 * TurnOrchestrator transaction; targeted queries keep deltas atomic.
 */
@Dao
interface SessionPlayerCharacterDao {

    @Query("SELECT * FROM session_player_characters WHERE session_id = :sessionId")
    suspend fun getForSession(sessionId: Long): List<SessionPlayerCharacter>

    @Query("SELECT * FROM session_player_characters WHERE session_id = :sessionId")
    fun observeForSession(sessionId: Long): Flow<List<SessionPlayerCharacter>>

    @Query("SELECT * FROM session_player_characters WHERE session_id = :sessionId AND player_id = :playerId")
    suspend fun getBySessionAndPlayer(sessionId: Long, playerId: Long): SessionPlayerCharacter?

    @Query("SELECT * FROM session_player_characters WHERE session_id = :sessionId AND is_alive = 1")
    suspend fun getAliveCharacters(sessionId: Long): List<SessionPlayerCharacter>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(character: SessionPlayerCharacter)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(characters: List<SessionPlayerCharacter>)

    @Query("UPDATE session_player_characters SET hp = :hp WHERE session_id = :sessionId AND player_id = :playerId")
    suspend fun updateHp(sessionId: Long, playerId: Long, hp: Int)

    @Query(
        """
        UPDATE session_player_characters
        SET karma = karma + :delta
        WHERE session_id = :sessionId AND player_id = :playerId
        """
    )
    suspend fun addKarma(sessionId: Long, playerId: Long, delta: Int)

    @Query(
        """
        UPDATE session_player_characters
        SET ability_uses_left = ability_uses_left - 1
        WHERE session_id = :sessionId AND player_id = :playerId AND ability_uses_left > 0
        """
    )
    suspend fun consumeAbilityUse(sessionId: Long, playerId: Long)

    @Query(
        """
        UPDATE session_player_characters
        SET is_alive = :isAlive
        WHERE session_id = :sessionId AND player_id = :playerId
        """
    )
    suspend fun updateAlive(sessionId: Long, playerId: Long, isAlive: Boolean)
}