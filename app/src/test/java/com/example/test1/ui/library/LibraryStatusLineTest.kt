package com.example.test1.ui.library

import com.example.test1.data.local.entity.GenerationJob
import com.example.test1.data.local.entity.Story
import com.example.test1.model.GenStatus
import com.example.test1.model.JobType
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Pure status-line / headline mapping for the library shelf and the
 * generation progress screen (companion helpers — no Android needed).
 */
class LibraryStatusLineTest {

    // id must match the jobs' storyId — statusLineFor filters jobs per story.
    private fun story(status: GenStatus) = Story(id = 1L, title = "T", genStatus = status)

    private fun job(
        status: GenStatus,
        type: JobType = JobType.SPINE_KICKOFF,
    ) = GenerationJob(storyId = 1L, jobType = type, status = status)

    @Test
    fun `ready stories say so`() {
        assertEquals(
            "Ready to play",
            LibraryViewModel.statusLineFor(story(GenStatus.READY), emptyList()),
        )
    }

    @Test
    fun `failed stories point at the failure`() {
        assertEquals(
            "The weave failed — try again",
            LibraryViewModel.statusLineFor(story(GenStatus.FAILED), emptyList()),
        )
    }

    @Test
    fun `pending without a job waits for the loom`() {
        assertEquals(
            "Waiting for the loom",
            LibraryViewModel.statusLineFor(story(GenStatus.PENDING), emptyList()),
        )
    }

    @Test
    fun `queued spine kickoff is described`() {
        assertEquals(
            "Queued — the Sutradhar is warming up",
            LibraryViewModel.statusLineFor(
                story(GenStatus.PENDING),
                listOf(job(GenStatus.PENDING, JobType.SPINE_KICKOFF)),
            ),
        )
    }

    @Test
    fun `in-progress spine kickoff is weaving`() {
        assertEquals(
            "Weaving the spine…",
            LibraryViewModel.statusLineFor(
                story(GenStatus.IN_PROGRESS),
                listOf(job(GenStatus.IN_PROGRESS, JobType.SPINE_KICKOFF)),
            ),
        )
    }

    @Test
    fun `in-progress node fill is carving scenes`() {
        assertEquals(
            "Carving sub-scenes…",
            LibraryViewModel.statusLineFor(
                story(GenStatus.IN_PROGRESS),
                listOf(job(GenStatus.IN_PROGRESS, JobType.NODE_FILL)),
            ),
        )
    }

    @Test
    fun `ready status wins over a stale in-progress job`() {
        // A remix clone can inherit PENDING rows while the story itself is READY.
        assertEquals(
            "Ready to play",
            LibraryViewModel.statusLineFor(
                story(GenStatus.READY),
                listOf(job(GenStatus.IN_PROGRESS, JobType.NODE_FILL)),
            ),
        )
    }
}

/** Headline mapping for the single-story progress screen. */
class GenerationHeadlineTest {

    // id must match the jobs' storyId — statusLineFor filters jobs per story.
    private fun story(status: GenStatus) = Story(id = 1L, title = "T", genStatus = status)

    @Test
    fun `ready headline`() {
        assertEquals(
            "The world is ready",
            GenerationProgressViewModel.headlineFor(story(GenStatus.READY), emptyList()),
        )
    }

    @Test
    fun `failed headline`() {
        assertEquals(
            "The weave failed",
            GenerationProgressViewModel.headlineFor(story(GenStatus.FAILED), emptyList()),
        )
    }

    @Test
    fun `in-progress spine headline`() {
        assertEquals(
            "Weaving the spine of the tale…",
            GenerationProgressViewModel.headlineFor(
                story(GenStatus.IN_PROGRESS),
                listOf(
                    GenerationJob(
                        storyId = 1L,
                        jobType = JobType.SPINE_KICKOFF,
                        status = GenStatus.IN_PROGRESS,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `empty job list waits`() {
        assertEquals(
            "Waiting for the loom…",
            GenerationProgressViewModel.headlineFor(story(GenStatus.PENDING), emptyList()),
        )
    }
}