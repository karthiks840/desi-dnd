package com.example.test1.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.test1.model.SessionStatus

/**
 * A fresh playthrough of a story by a group of players.
 * `current_node_id` advances only inside turn transactions (TurnOrchestrator).
 */
@Entity(
    tableName = "sessions",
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
            childColumns = ["current_node_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("story_id"), Index("current_node_id"), Index("status")],
)
data class Session(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "story_id") val storyId: Long,
    @ColumnInfo(name = "session_name") val sessionName: String,
    /** Narration/TTS language for this table, e.g. "hi-IN". */
    @ColumnInfo(name = "language_code") val languageCode: String = "en-IN",
    @ColumnInfo(name = "current_node_id") val currentNodeId: Long? = null,
    /** Compressed running summary of what has happened, refreshed each turn. */
    @ColumnInfo(name = "rolling_summary") val rollingSummary: String = "",
    val status: SessionStatus = SessionStatus.ACTIVE,
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis(),
)