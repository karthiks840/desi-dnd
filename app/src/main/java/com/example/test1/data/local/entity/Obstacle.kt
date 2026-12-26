package com.example.test1.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.test1.model.ObstacleType

/** A named hazard that exits/pathways can reference. */
@Entity(
    tableName = "obstacles",
    foreignKeys = [
        ForeignKey(
            entity = Story::class,
            parentColumns = ["id"],
            childColumns = ["story_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("story_id")],
)
data class Obstacle(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "story_id") val storyId: Long,
    val name: String,
    val description: String = "",
    @ColumnInfo(name = "obstacle_type") val obstacleType: ObstacleType = ObstacleType.PHYSICAL,
)