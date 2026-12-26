package com.example.test1.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.test1.data.local.entity.SessionEntityState
import kotlinx.coroutines.flow.Flow

/**
 * Per-session mutable state of blueprint entities (obstacles, exits, nodes...).
 * Blueprint rows are never updated during play; this table is the only place
 * "the bridge is broken" or "the door needs 2 more pushes" lives.
 */
@Dao
interface SessionEntityStateDao {

    @Query(
        """
        SELECT * FROM session_entity_states
        WHERE session_id = :sessionId AND entity_type = :entityType AND entity_id = :entityId
        """
    )
    suspend fun get(sessionId: Long, entityType: String, entityId: Long): SessionEntityState?

    @Query("SELECT * FROM session_entity_states WHERE session_id = :sessionId")
    fun observeForSession(sessionId: Long): Flow<List<SessionEntityState>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: SessionEntityState)

    @Query(
        """
        UPDATE session_entity_states
        SET progress_count = :progressCount
        WHERE session_id = :sessionId AND entity_type = :entityType AND entity_id = :entityId
        """
    )
    suspend fun updateProgress(sessionId: Long, entityType: String, entityId: Long, progressCount: Int)

    @Query(
        """
        UPDATE session_entity_states
        SET state = :state
        WHERE session_id = :sessionId AND entity_type = :entityType AND entity_id = :entityId
        """
    )
    suspend fun updateState(sessionId: Long, entityType: String, entityId: Long, state: String)
}