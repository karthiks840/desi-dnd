package com.example.test1.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.test1.data.local.entity.SessionInventory
import kotlinx.coroutines.flow.Flow

/** Loot carried in a session. Treasure blueprints are immutable; quantity/equipped live here. */
@Dao
interface SessionInventoryDao {

    @Query(
        """
        SELECT si.* FROM session_inventory si
        INNER JOIN treasures t ON t.id = si.treasure_id
        WHERE si.session_id = :sessionId AND si.player_id = :playerId
        """
    )
    suspend fun getForPlayer(sessionId: Long, playerId: Long): List<SessionInventory>

    @Query("SELECT * FROM session_inventory WHERE session_id = :sessionId AND player_id = :playerId")
    fun observeForPlayer(sessionId: Long, playerId: Long): Flow<List<SessionInventory>>

    @Query("SELECT * FROM session_inventory WHERE session_id = :sessionId")
    fun observeForSession(sessionId: Long): Flow<List<SessionInventory>>

    @Query(
        """
        SELECT * FROM session_inventory
        WHERE session_id = :sessionId AND player_id = :playerId AND treasure_id = :treasureId
        """
    )
    suspend fun getEntry(sessionId: Long, playerId: Long, treasureId: Long): SessionInventory?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: SessionInventory)

    @Query(
        """
        UPDATE session_inventory
        SET quantity = quantity + :delta
        WHERE session_id = :sessionId AND player_id = :playerId AND treasure_id = :treasureId
        """
    )
    suspend fun addQuantity(sessionId: Long, playerId: Long, treasureId: Long, delta: Int)

    @Query(
        """
        UPDATE session_inventory
        SET is_equipped = :isEquipped
        WHERE session_id = :sessionId AND player_id = :playerId AND treasure_id = :treasureId
        """
    )
    suspend fun setEquipped(sessionId: Long, playerId: Long, treasureId: Long, isEquipped: Boolean)
}