package com.jt.dnd.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.jt.dnd.data.local.entity.Treasure

@Dao
interface TreasureDao {

    @Query("SELECT * FROM treasures WHERE id = :treasureId")
    suspend fun getById(treasureId: Long): Treasure?

    @Query("SELECT * FROM treasures WHERE node_id = :nodeId ORDER BY id")
    suspend fun getForNode(nodeId: Long): List<Treasure>

    @Query("SELECT * FROM treasures WHERE story_id = :storyId ORDER BY id")
    suspend fun getAllForStory(storyId: Long): List<Treasure>

    @Insert
    suspend fun insert(treasure: Treasure): Long

    @Insert
    suspend fun insertAll(treasures: List<Treasure>)
}