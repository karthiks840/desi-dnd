package com.example.test1.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.test1.model.ItemType

/** A discoverable item tied to a story node. */
@Entity(
    tableName = "treasures",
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
            childColumns = ["node_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("story_id"), Index("node_id")],
)
data class Treasure(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "story_id") val storyId: Long,
    @ColumnInfo(name = "node_id") val nodeId: Long,
    val name: String,
    val description: String = "",
    @ColumnInfo(name = "item_type") val itemType: ItemType = ItemType.ARTIFACT,
    /** JSON object describing the effect; parsed by the game engine when equipped/used. */
    @ColumnInfo(name = "effect_json") val effectJson: String = "{}",
)