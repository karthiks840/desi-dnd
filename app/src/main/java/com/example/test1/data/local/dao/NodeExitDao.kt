package com.example.test1.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.example.test1.data.local.entity.NodeExit
import kotlinx.coroutines.flow.Flow

@Dao
interface NodeExitDao {

    @Query("SELECT * FROM node_exits WHERE node_id = :nodeId ORDER BY id")
    suspend fun getExitsForNode(nodeId: Long): List<NodeExit>

    @Query("SELECT * FROM node_exits WHERE node_id = :nodeId ORDER BY id")
    fun observeExitsForNode(nodeId: Long): Flow<List<NodeExit>>

    @Query("SELECT * FROM node_exits WHERE id = :exitId")
    suspend fun getById(exitId: Long): NodeExit?

    @Query("SELECT * FROM node_exits WHERE story_id = :storyId ORDER BY id")
    suspend fun getAllForStory(storyId: Long): List<NodeExit>

    @Insert
    suspend fun insert(exit: NodeExit): Long

    @Insert
    suspend fun insertAll(exits: List<NodeExit>)

    @Query("SELECT COUNT(*) FROM node_exits WHERE story_id = :storyId")
    suspend fun countExits(storyId: Long): Int

    /** Used by StoryGeneratorWorker to enforce hazard sparsity (~25-30% of exits). */
    @Query("SELECT COUNT(*) FROM node_exits WHERE story_id = :storyId AND rule_type != 'NONE'")
    suspend fun countHazardousExits(storyId: Long): Int
}