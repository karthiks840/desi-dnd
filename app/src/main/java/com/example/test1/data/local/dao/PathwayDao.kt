package com.example.test1.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.example.test1.data.local.entity.Pathway
import kotlinx.coroutines.flow.Flow

@Dao
interface PathwayDao {

    @Query("SELECT * FROM pathways WHERE exit_id = :exitId ORDER BY id LIMIT 1")
    suspend fun getByExitId(exitId: Long): Pathway?

    @Query("SELECT * FROM pathways WHERE from_node_id = :nodeId ORDER BY id")
    suspend fun getFromNode(nodeId: Long): List<Pathway>

    @Query("SELECT * FROM pathways WHERE story_id = :storyId ORDER BY id")
    suspend fun getAllForStory(storyId: Long): List<Pathway>

    /** Live edges for the Map tab's node graph. Read-only UI support. */
    @Query("SELECT * FROM pathways WHERE story_id = :storyId ORDER BY id")
    fun observeAllForStory(storyId: Long): Flow<List<Pathway>>

    @Insert
    suspend fun insert(pathway: Pathway): Long

    @Insert
    suspend fun insertAll(pathways: List<Pathway>)

    @Query("SELECT COUNT(*) FROM pathways WHERE story_id = :storyId")
    suspend fun countPathways(storyId: Long): Int

    /** Used by StoryGeneratorWorker to enforce hazard sparsity (~30-40% of pathways). */
    @Query("SELECT COUNT(*) FROM pathways WHERE story_id = :storyId AND rule_type != 'NONE'")
    suspend fun countHazardousPathways(storyId: Long): Int
}