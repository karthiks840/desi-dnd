package com.example.test1.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.example.test1.data.local.entity.Obstacle

@Dao
interface ObstacleDao {

    @Query("SELECT * FROM obstacles WHERE id = :obstacleId")
    suspend fun getById(obstacleId: Long): Obstacle?

    @Query("SELECT * FROM obstacles WHERE story_id = :storyId ORDER BY id")
    suspend fun getAllForStory(storyId: Long): List<Obstacle>

    @Insert
    suspend fun insert(obstacle: Obstacle): Long

    @Insert
    suspend fun insertAll(obstacles: List<Obstacle>)
}