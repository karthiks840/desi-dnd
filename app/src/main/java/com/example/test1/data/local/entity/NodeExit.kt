package com.example.test1.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.test1.model.RuleType
import com.example.test1.model.StatType

/**
 * A labeled way out of a [StoryNode] scene. Players match spoken speech to an
 * exit via `sarvam-prism`; Kotlin then evaluates [ruleType] deterministically.
 *
 * Sparse hazards: most exits are [RuleType.NONE] by design.
 */
@Entity(
    tableName = "node_exits",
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
        ForeignKey(
            entity = Obstacle::class,
            parentColumns = ["id"],
            childColumns = ["obstacle_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("story_id"), Index("node_id"), Index("obstacle_id")],
)
data class NodeExit(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "story_id") val storyId: Long,
    @ColumnInfo(name = "node_id") val nodeId: Long,
    /** Short label shown to the DM / used for narration callbacks. */
    val label: String,
    /** Physical action hint spoken by the narrator ("push the gate", "crawl through the drain"). */
    @ColumnInfo(name = "physical_cue") val physicalCue: String = "",
    /** Words the intent router (sarvam-prism) should map to this exit. */
    @ColumnInfo(name = "trigger_keywords") val triggerKeywords: List<String> = emptyList(),
    @ColumnInfo(name = "obstacle_id") val obstacleId: Long? = null,
    @ColumnInfo(name = "rule_type") val ruleType: RuleType = RuleType.NONE,
    @ColumnInfo(name = "stat_used") val statUsed: StatType? = null,
    @ColumnInfo(name = "target_value") val targetValue: Int? = null,
    /** For COUNTDOWN_THRESHOLD: how many players must pass before the hazard clears. */
    @ColumnInfo(name = "attempts_required") val attemptsRequired: Int = 1,
    /** Free-form formula id, e.g. DamageFormulas.DIFF_FROM_TARGET. */
    @ColumnInfo(name = "damage_formula") val damageFormula: String? = null,
    /** Free-form behavior id, e.g. OnFailBehaviors.DAMAGE / BLOCK / PROCEED. */
    @ColumnInfo(name = "on_fail_behavior") val onFailBehavior: String? = null,
)