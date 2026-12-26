package com.example.test1.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.example.test1.data.local.entity.StoryNode
import com.example.test1.model.GenStatus
import com.example.test1.model.NodeTier
import kotlinx.coroutines.flow.Flow

@Dao
interface StoryNodeDao {

    @Query("SELECT * FROM story_nodes WHERE story_id = :storyId AND node_tier = :nodeTier ORDER BY sequence_order, id")
    suspend fun getNodes(storyId: Long, nodeTier: NodeTier): List<StoryNode>

    @Query("SELECT * FROM story_nodes WHERE id = :nodeId")
    suspend fun getById(nodeId: Long): StoryNode?

    @Query("SELECT * FROM story_nodes WHERE id = :nodeId")
    fun observeById(nodeId: Long): Flow<StoryNode?>

    @Query("SELECT * FROM story_nodes WHERE story_id = :storyId ORDER BY sequence_order, id")
    fun observeAllByStory(storyId: Long): Flow<List<StoryNode>>

    @Query("SELECT COUNT(*) FROM story_nodes WHERE story_id = :storyId AND node_tier = 'MAIN'")
    suspend fun countMainNodes(storyId: Long): Int

    @Query("SELECT * FROM story_nodes WHERE story_id = :storyId AND gen_status = :genStatus ORDER BY sequence_order, id")
    suspend fun getNodesByGenStatus(storyId: Long, genStatus: GenStatus): List<StoryNode>

    @Insert
    suspend fun insert(node: StoryNode): Long

    @Insert
    suspend fun insertAll(nodes: List<StoryNode>)

    @Update
    suspend fun update(node: StoryNode)

    @Query("UPDATE story_nodes SET gen_status = :genStatus WHERE id = :nodeId")
    suspend fun updateGenStatus(nodeId: Long, genStatus: GenStatus)
}