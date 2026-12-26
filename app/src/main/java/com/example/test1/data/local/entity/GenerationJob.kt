package com.example.test1.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.test1.model.GenStatus
import com.example.test1.model.JobType

/**
 * Background world-generation work queue. Processed by StoryGeneratorWorker:
 * PENDING -> IN_PROGRESS -> READY, or FAILED (retry_count tracks attempts).
 */
@Entity(
    tableName = "generation_jobs",
    foreignKeys = [
        ForeignKey(
            entity = Story::class,
            parentColumns = ["id"],
            childColumns = ["story_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("story_id"), Index("status")],
)
data class GenerationJob(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "story_id") val storyId: Long,
    @ColumnInfo(name = "job_type") val jobType: JobType,
    /** For NODE_FILL: spine segment start. */
    @ColumnInfo(name = "from_main_node_id") val fromMainNodeId: Long? = null,
    /** For NODE_FILL: spine segment end. */
    @ColumnInfo(name = "to_main_node_id") val toMainNodeId: Long? = null,
    val status: GenStatus = GenStatus.PENDING,
    @ColumnInfo(name = "retry_count") val retryCount: Int = 0,
    @ColumnInfo(name = "error_message") val errorMessage: String? = null,
    @ColumnInfo(name = "updated_at") val updatedAt: Long = System.currentTimeMillis(),
)