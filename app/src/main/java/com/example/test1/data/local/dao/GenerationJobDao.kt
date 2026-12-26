package com.example.test1.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.example.test1.data.local.entity.GenerationJob
import com.example.test1.model.GenStatus
import com.example.test1.model.JobType
import kotlinx.coroutines.flow.Flow

/** Work queue for StoryGeneratorWorker (SPINE_KICKOFF + NODE_FILL jobs). */
@Dao
interface GenerationJobDao {

    @Query("SELECT * FROM generation_jobs WHERE status = :status ORDER BY updated_at ASC")
    suspend fun getJobsByStatus(status: GenStatus): List<GenerationJob>

    @Query("SELECT * FROM generation_jobs WHERE status = :status ORDER BY updated_at ASC")
    fun observeJobsByStatus(status: GenStatus): Flow<List<GenerationJob>>

    /** D6 progress screens: every job, newest update first. */
    @Query("SELECT * FROM generation_jobs ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<GenerationJob>>

    @Query("SELECT * FROM generation_jobs WHERE story_id = :storyId ORDER BY updated_at ASC")
    fun observeJobsForStory(storyId: Long): Flow<List<GenerationJob>>

    @Query(
        """
        SELECT * FROM generation_jobs
        WHERE story_id = :storyId AND job_type = :jobType AND status IN ('PENDING', 'IN_PROGRESS')
        LIMIT 1
        """
    )
    suspend fun getActiveJob(storyId: Long, jobType: JobType): GenerationJob?

    @Insert
    suspend fun insert(job: GenerationJob): Long

    /**
     * Dedupe guard for scene-art jobs: how many PENDING/IN_PROGRESS
     * FILL_NODE_IMAGE jobs already target [nodeId] in this story. The turn
     * pipeline checks this before enqueueing so re-visits never queue
     * duplicates (the handler's cache check is the second line of defence).
     */
    @Query(
        """
        SELECT COUNT(*) FROM generation_jobs
        WHERE story_id = :storyId AND job_type = 'FILL_NODE_IMAGE'
          AND from_main_node_id = :nodeId AND status IN ('PENDING', 'IN_PROGRESS')
        """
    )
    suspend fun countActiveImageJobs(storyId: Long, nodeId: Long): Int

    @Query("UPDATE generation_jobs SET status = :status, updated_at = :updatedAt WHERE id = :jobId")
    suspend fun updateStatus(jobId: Long, status: GenStatus, updatedAt: Long)

    @Query(
        """
        UPDATE generation_jobs
        SET retry_count = retry_count + 1, status = :status, error_message = :errorMessage, updated_at = :updatedAt
        WHERE id = :jobId
        """
    )
    suspend fun markFailed(jobId: Long, status: GenStatus, errorMessage: String?, updatedAt: Long)

    @Query("DELETE FROM generation_jobs WHERE story_id = :storyId AND status = 'READY'")
    suspend fun deleteReadyJobsForStory(storyId: Long)
}