package com.example.test1.ui.library

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.test1.data.local.entity.GenerationJob
import com.example.test1.data.local.entity.Story
import com.example.test1.model.GenStatus
import com.example.test1.model.JobType
import com.example.test1.ui.AppGraph
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn

data class GenerationProgressUiState(
    val story: Story? = null,
    val jobs: List<GenerationJob> = emptyList(),
    val isReady: Boolean = false,
    val hasFailure: Boolean = false,
    val headline: String = "The Sutradhar is weaving…",
)

/**
 * Watches one story's generation: the story row plus every job queued for it.
 * When the spine (and fills) reach READY the screen unlocks the Setup button;
 * the app's worker loop (D5) does the actual generation in the background.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GenerationProgressViewModel(
    application: Application,
    savedStateHandle: SavedStateHandle,
) : AndroidViewModel(application) {

    private val storyId: Long = checkNotNull(savedStateHandle[STORY_ID_KEY])

    val uiState: StateFlow<GenerationProgressUiState> =
        database.storyDao().observeById(storyId).flatMapLatest { story ->
            if (story == null) {
                flowOf(GenerationProgressUiState())
            } else {
                database.generationJobDao().observeJobsForStory(storyId)
                    .combine(flowOf(story)) { jobs, storyRow ->
                        GenerationProgressUiState(
                            story = storyRow,
                            jobs = jobs,
                            isReady = storyRow.genStatus == GenStatus.READY,
                            hasFailure = jobs.any { it.status == GenStatus.FAILED } ||
                                storyRow.genStatus == GenStatus.FAILED,
                            headline = headlineFor(storyRow, jobs),
                        )
                    }
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = GenerationProgressUiState(),
        )

    private val database get() = AppGraph.database

    companion object {
        const val STORY_ID_KEY = "storyId"

        /** Pure headline mapping for the progress screen. */
        fun headlineFor(story: Story, jobs: List<GenerationJob>): String = when {
            story.genStatus == GenStatus.READY -> "The world is ready"
            story.genStatus == GenStatus.FAILED -> "The weave failed"
            jobs.any { it.status == GenStatus.FAILED } -> "A thread snapped — retrying may help"
            jobs.isEmpty() -> "Waiting for the loom…"
            jobs.any { it.status == GenStatus.IN_PROGRESS && it.jobType == JobType.SPINE_KICKOFF } ->
                "Weaving the spine of the tale…"
            jobs.any { it.status == GenStatus.IN_PROGRESS } -> "Carving sub-scenes…"
            else -> "Queued — the Sutradhar will begin shortly"
        }
    }
}