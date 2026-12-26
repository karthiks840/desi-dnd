package com.example.test1.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.test1.model.GenStatus

/**
 * Blueprint layer: a story is NEVER mutated during gameplay.
 * Remixes are deep copies created via StoryRepository.cloneStory().
 */
@Entity(
    tableName = "stories",
    foreignKeys = [
        ForeignKey(
            entity = Story::class,
            parentColumns = ["id"],
            childColumns = ["parent_story_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("parent_story_id")],
)
data class Story(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    /** Set for remix stories; points at the original story being remixed. */
    @ColumnInfo(name = "parent_story_id") val parentStoryId: Long? = null,
    val title: String,
    val setting: String = "",
    val backstory: String = "",
    /** First MAIN spine node; null until the SPINE_KICKOFF job finishes. */
    @ColumnInfo(name = "start_node_id") val startNodeId: Long? = null,
    @ColumnInfo(name = "is_custom_remix") val isCustomRemix: Boolean = false,
    /** Player rating; null while unrated. */
    val rating: Float? = null,
    @ColumnInfo(name = "gen_status") val genStatus: GenStatus = GenStatus.PENDING,
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
)