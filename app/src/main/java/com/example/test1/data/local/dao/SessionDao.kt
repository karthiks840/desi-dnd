package com.example.test1.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.example.test1.data.local.entity.Session
import com.example.test1.model.SessionStatus
import kotlinx.coroutines.flow.Flow

/**
 * Read-only projection for the library's "Your Sagas" shelf: a session
 * joined with its story title and current scene title. A POJO — the schema
 * itself is untouched (no DB version bump).
 */
data class SagaRow(
    val sessionId: Long,
    val sessionName: String,
    val storyTitle: String,
    /** Title of the node the playhead currently sits on (null if unset). */
    val currentNodeTitle: String?,
    val updatedAt: Long,
    val status: SessionStatus,
)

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

    /**
     * "Your Sagas" shelf: sessions of one status, newest activity first,
     * capped at [limit] rows. INNER JOIN on stories keeps rows whose story
     * vanished out (cascade would have deleted them anyway); the node join
     * is LEFT because `current_node_id` may be null before the first turn.
     */
    @Query(
        """
        SELECT s.id AS sessionId,
               s.session_name AS sessionName,
               st.title AS storyTitle,
               n.title AS currentNodeTitle,
               s.updated_at AS updatedAt,
               s.status AS status
        FROM sessions s
        INNER JOIN stories st ON st.id = s.story_id
        LEFT JOIN story_nodes n ON n.id = s.current_node_id
        WHERE s.status = :status
        ORDER BY s.updated_at DESC
        LIMIT :limit
        """
    )
    fun observeSagaRows(status: SessionStatus, limit: Int): Flow<List<SagaRow>>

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