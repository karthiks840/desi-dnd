package com.example.test1.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.test1.model.GenStatus
import com.example.test1.model.NodeTier
import com.example.test1.model.NodeType

/**
 * A scene in a story. MAIN nodes form the spine (generated at kickoff);
 * SUB nodes are background fill inserted by the background worker.
 */
@Entity(
    tableName = "story_nodes",
    foreignKeys = [
        ForeignKey(
            entity = Story::class,
            parentColumns = ["id"],
            childColumns = ["story_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = StoryNode::class,
            parentColumns = ["id"],
            childColumns = ["parent_main_node_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("story_id"), Index("parent_main_node_id")],
)
data class StoryNode(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "story_id") val storyId: Long,
    @ColumnInfo(name = "node_tier") val nodeTier: NodeTier = NodeTier.MAIN,
    /** MAIN node this SUB node hangs off of; null for MAIN nodes. */
    @ColumnInfo(name = "parent_main_node_id") val parentMainNodeId: Long? = null,
    /** Display/play order within the story (MAIN) or within its parent segment (SUB). */
    @ColumnInfo(name = "sequence_order") val sequenceOrder: Int = 0,
    val title: String,
    @ColumnInfo(name = "scene_description") val sceneDescription: String = "",
    @ColumnInfo(name = "node_type") val nodeType: NodeType = NodeType.CHALLENGE,
    @ColumnInfo(name = "gen_status") val genStatus: GenStatus = GenStatus.PENDING,
)