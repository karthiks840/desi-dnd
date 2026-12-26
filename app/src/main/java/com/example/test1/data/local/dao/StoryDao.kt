package com.example.test1.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.example.test1.data.local.entity.Story
import com.example.test1.model.GenStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface StoryDao {

    @Query("SELECT * FROM stories ORDER BY created_at DESC")
    fun observeAll(): Flow<List<Story>>

    @Query("SELECT * FROM stories WHERE id = :storyId")
    suspend fun getById(storyId: Long): Story?

    @Query("SELECT * FROM stories WHERE id = :storyId")
    fun observeById(storyId: Long): Flow<Story?>

    @Query("SELECT * FROM stories WHERE is_custom_remix = 1 ORDER BY created_at DESC")
    fun observeRemixes(): Flow<List<Story>>

    @Query("SELECT COUNT(*) FROM stories")
    suspend fun countStories(): Int

    @Insert
    suspend fun insert(story: Story): Long

    @Update
    suspend fun update(story: Story)

    /** Called by the SPINE_KICKOFF job once the first MAIN node exists. */
    @Query("UPDATE stories SET start_node_id = :startNodeId, gen_status = :genStatus WHERE id = :storyId")
    suspend fun updateSpineReady(storyId: Long, startNodeId: Long, genStatus: GenStatus)

    @Query("UPDATE stories SET gen_status = :genStatus WHERE id = :storyId")
    suspend fun updateGenStatus(storyId: Long, genStatus: GenStatus)

    @Query("UPDATE stories SET rating = :rating WHERE id = :storyId")
    suspend fun updateRating(storyId: Long, rating: Float)

    /** Clone fix-up: points the copied story at its copied first MAIN node. */
    @Query("UPDATE stories SET start_node_id = :startNodeId WHERE id = :storyId")
    suspend fun updateStartNodeId(storyId: Long, startNodeId: Long)
}