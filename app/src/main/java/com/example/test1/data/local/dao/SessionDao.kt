package com.example.test1.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.example.test1.data.local.entity.Session
import com.example.test1.model.SessionStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {

    @Query("SELECT * FROM sessions ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<Session>>

    @Query("SELECT * FROM sessions WHERE id = :sessionId")
    suspend fun getById(sessionId: Long): Session?

    @Query("SELECT * FROM sessions WHERE id = :sessionId")
    fun observeById(sessionId: Long): Flow<Session?>

    @Query("SELECT * FROM sessions WHERE status = :status ORDER BY updated_at DESC")
    fun observeByStatus(status: SessionStatus): Flow<List<Session>>

    @Insert
    suspend fun insert(session: Session): Long

    @Update
    suspend fun update(session: Session)

    /**
     * Advance the playhead. Called ONLY from inside the TurnOrchestrator transaction —
     * blueprint nodes are immutable, but `current_node_id` is session state.
     */
    @Query("UPDATE sessions SET current_node_id = :nodeId, updated_at = :updatedAt WHERE id = :sessionId")
    suspend fun updateCurrentNode(sessionId: Long, nodeId: Long, updatedAt: Long)

    @Query("UPDATE sessions SET rolling_summary = :summary, updated_at = :updatedAt WHERE id = :sessionId")
    suspend fun updateRollingSummary(sessionId: Long, summary: String, updatedAt: Long)

    @Query("UPDATE sessions SET status = :status, updated_at = :updatedAt WHERE id = :sessionId")
    suspend fun updateStatus(sessionId: Long, status: SessionStatus, updatedAt: Long)

    @Query("UPDATE sessions SET updated_at = :updatedAt WHERE id = :sessionId")
    suspend fun touch(sessionId: Long, updatedAt: Long)
}