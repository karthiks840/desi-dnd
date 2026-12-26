package com.example.test1.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.test1.model.RuleType
import com.example.test1.model.StatType

/**
 * A directed edge between two story nodes, optionally reached through a [NodeExit].
 * When an exit clears, Kotlin evaluates the linked pathway's [ruleType] (if not NONE).
 */
@Entity(
    tableName = "pathways",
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
            childColumns = ["from_node_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = StoryNode::class,
            parentColumns = ["id"],
            childColumns = ["to_node_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = NodeExit::class,
            parentColumns = ["id"],
            childColumns = ["exit_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = Obstacle::class,
            parentColumns = ["id"],
            childColumns = ["obstacle_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index("story_id"),
        Index("from_node_id"),
        Index("to_node_id"),
        Index("exit_id"),
        Index("obstacle_id"),
    ],
)
data class Pathway(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "story_id") val storyId: Long,
    @ColumnInfo(name = "from_node_id") val fromNodeId: Long,
    @ColumnInfo(name = "to_node_id") val toNodeId: Long,
    /** Exit that leads onto this pathway; null for direct spine links. */
    @ColumnInfo(name = "exit_id") val exitId: Long? = null,
    val description: String = "",
    @ColumnInfo(name = "obstacle_id") val obstacleId: Long? = null,
    @ColumnInfo(name = "rule_type") val ruleType: RuleType = RuleType.NONE,
    @ColumnInfo(name = "stat_used") val statUsed: StatType? = null,
    @ColumnInfo(name = "target_value") val targetValue: Int? = null,
    @ColumnInfo(name = "attempts_required") val attemptsRequired: Int = 1,
    @ColumnInfo(name = "damage_formula") val damageFormula: String? = null,
    @ColumnInfo(name = "on_fail_behavior") val onFailBehavior: String? = null,
)