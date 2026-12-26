package com.example.test1.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.example.test1.data.local.entity.TurnHistory
import kotlinx.coroutines.flow.Flow

/**
 * Immutable audit trail: one row per turn, written inside the orchestrator
 * transaction. The unique (session_id, turn_number) index makes double-writes
 * impossible by construction.
 */
@Dao
interface TurnHistoryDao {

    @Insert
    suspend fun insert(turn: TurnHistory)

    @Query("SELECT COUNT(*) FROM turn_history WHERE session_id = :sessionId")
    suspend fun countTurns(sessionId: Long): Int

    @Query("SELECT * FROM turn_history WHERE session_id = :sessionId ORDER BY turn_number DESC LIMIT :limit")
    suspend fun getRecentTurns(sessionId: Long, limit: Int): List<TurnHistory>

    @Query("SELECT * FROM turn_history WHERE session_id = :sessionId ORDER BY turn_number")
    fun observeAll(sessionId: Long): Flow<List<TurnHistory>>
}