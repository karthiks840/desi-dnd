package com.example.test1.ui.library

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.test1.data.local.dao.SagaRow
import com.example.test1.data.local.entity.GenerationJob
import com.example.test1.data.local.entity.Story
import com.example.test1.model.GenStatus
import com.example.test1.model.JobType
import com.example.test1.model.SessionStatus
import com.example.test1.ui.AppGraph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One row of the story library shelf. */
data class LibraryEntry(
    val story: Story,
    /** Latest generation job for the story, if any (drives the progress chip). */
    val latestJob: GenerationJob?,
    /** Human line for the card: "Weaving the spine…" / "Ready to play" / … */
    val statusLine: String,
)

data class LibraryUiState(
    val entries: List<LibraryEntry> = emptyList(),
    /** Resumable campaigns for the "Your Sagas" shelf (newest first). */
    val sagas: List<SagaRow> = emptyList(),
    val loading: Boolean = true,
)

/**
 * Story library: every blueprint on the shelf with its generation status,
 * plus the two write actions the shelf offers — create a new story (queues
 * the spine kickoff the app's worker loop then drains) and deep-copy a
 * finished story into a remix.
 */
class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppGraph.database

    private val _events = MutableStateFlow<LibraryEvent?>(null)

    /** One-shot navigation events; the screen consumes and clears them. */
    val events: StateFlow<LibraryEvent?> = _events.asStateFlow()

    val uiState: StateFlow<LibraryUiState> =
        combine(
            database.storyDao().observeAll(),
            database.generationJobDao().observeAll(),
            database.sessionDao().observeSagaRows(
                SessionStatus.ACTIVE,
                SAGA_SHELF_LIMIT,
            ),
        ) { stories, jobs, sagas ->
            LibraryUiState(
                entries = stories.map { story ->
                    LibraryEntry(
                        story = story,
                        latestJob = jobs.firstOrNull { it.storyId == story.id },
                        statusLine = statusLineFor(story, jobs),
                    )
                },
                sagas = sagas,
                loading = false,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = LibraryUiState(),
        )

    fun createStory(title: String, setting: String, backstory: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            val storyId = AppGraph.storyRepository.createStory(title, setting, backstory)
            _events.value = LibraryEvent.StoryCreated(storyId)
        }
    }

    fun remixStory(storyId: Long, newTitle: String) {
        viewModelScope.launch {
            val cloneId = AppGraph.storyRepository.cloneStory(storyId, newTitle)
            if (cloneId != null) {
                _events.value = LibraryEvent.StoryCreated(cloneId)
            }
        }
    }

    fun rateStory(storyId: Long, rating: Float) {
        viewModelScope.launch { database.storyDao().updateRating(storyId, rating) }
    }

    /** Mark a saga finished from the shelf's long-press menu. */
    fun completeSaga(sessionId: Long) {
        viewModelScope.launch {
            database.sessionDao().updateStatus(
                sessionId,
                SessionStatus.COMPLETED,
                System.currentTimeMillis(),
            )
        }
    }

    /** Abandon a saga from the shelf's long-press menu. */
    fun abandonSaga(sessionId: Long) {
        viewModelScope.launch {
            database.sessionDao().updateStatus(
                sessionId,
                SessionStatus.ABANDONED,
                System.currentTimeMillis(),
            )
        }
    }

    fun consumeEvent() {
        _events.value = null
    }

    companion object {

        /** How many resumable sagas the shelf shows before capping. */
        const val SAGA_SHELF_LIMIT = 12

        /** Pure status-line mapping so the shelf copy is unit-testable. */
        fun statusLineFor(story: Story, jobs: List<GenerationJob>): String {
            if (story.genStatus == GenStatus.READY) return "Ready to play"
            val latest = jobs.firstOrNull { it.storyId == story.id }
            return when {
                story.genStatus == GenStatus.FAILED -> "The weave failed — try again"
                latest == null -> "Waiting for the loom"
                latest.status == GenStatus.PENDING ->
                    when (latest.jobType) {
                        JobType.SPINE_KICKOFF -> "Queued — the Sutradhar is warming up"
                        JobType.NODE_FILL -> "Queued — filling a scene"
                        JobType.FILL_NODE_IMAGE -> "Queued — painting the scene"
                    }
                latest.status == GenStatus.IN_PROGRESS ->
                    when (latest.jobType) {
                        JobType.SPINE_KICKOFF -> "Weaving the spine…"
                        JobType.NODE_FILL -> "Carving sub-scenes…"
                        JobType.FILL_NODE_IMAGE -> "Painting the scene…"
                    }
                else -> "In progress…"
            }
        }
    }
}

/** One-shot navigation intents emitted by [LibraryViewModel]. */
sealed interface LibraryEvent {
    /** A story was created (or remixed); go watch it generate. */
    data class StoryCreated(val storyId: Long) : LibraryEvent

    /** Tap a saga row; jump straight back into its Play Table. */
    data class ResumeSaga(val sessionId: Long) : LibraryEvent
}