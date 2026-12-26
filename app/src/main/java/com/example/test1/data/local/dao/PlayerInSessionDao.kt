package com.example.test1.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import com.example.test1.data.local.entity.Player
import com.example.test1.data.local.entity.PlayerInSession
import kotlinx.coroutines.flow.Flow

@Dao
interface PlayerInSessionDao {

    /**
     * Seat order for the pass-and-play cycle: JOIN through players so the
     * orchestrator can pick the next speaker without a second query.
     */
    @Query(
        """
        SELECT p.* FROM player_in_session pis
        INNER JOIN players p ON p.id = pis.player_id
        WHERE pis.session_id = :sessionId
        ORDER BY pis.turn_order
        """
    )
    suspend fun getPlayersInOrder(sessionId: Long): List<Player>

    @Query(
        """
        SELECT p.* FROM player_in_session pis
        INNER JOIN players p ON p.id = pis.player_id
        WHERE pis.session_id = :sessionId
        ORDER BY pis.turn_order
        """
    )
    fun observePlayersInOrder(sessionId: Long): Flow<List<Player>>

    @Query("SELECT COUNT(*) FROM player_in_session WHERE session_id = :sessionId")
    suspend fun countMembers(sessionId: Long): Int

    @Insert
    suspend fun insert(membership: PlayerInSession)

    @Delete
    suspend fun delete(membership: PlayerInSession)

    @Query("DELETE FROM player_in_session WHERE session_id = :sessionId")
    suspend fun clearSession(sessionId: Long)
}