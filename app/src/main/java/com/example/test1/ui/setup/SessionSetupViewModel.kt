package com.example.test1.ui.setup

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.test1.data.local.entity.CharacterClass
import com.example.test1.data.local.entity.Story
import com.example.test1.data.repository.PlayerDraft
import com.example.test1.ui.AppGraph
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One editable seat on the setup table. */
data class SeatUi(
    val name: String = "",
    val languageCode: String = "en-IN",
    val classId: Long? = null,
)

data class SessionSetupUiState(
    val story: Story? = null,
    val classes: List<CharacterClass> = emptyList(),
    val seats: List<SeatUi> = List(2) { SeatUi() },
    val languageCode: String = "en-IN",
    val sessionName: String = "",
    val busy: Boolean = false,
    /** Validation message shown above the Begin button; null = form is valid. */
    val error: String? = null,
)

/**
 * Session setup for one story: pick the table language, fill 2–4 seats
 * (name + hero class per player), then create the playthrough. The heavy
 * lifting lives in [com.example.test1.data.repository.SessionRepository]
 * (one transaction: session + seats + heroes).
 */
class SessionSetupViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle,
) : AndroidViewModel(application) {

    private val storyId: Long = checkNotNull(savedStateHandle[ARG_STORY_ID])

    private val database = AppGraph.database

    private val _events = MutableStateFlow<SessionSetupEvent?>(null)

    val events: StateFlow<SessionSetupEvent?> = _events.asStateFlow()

    private val uiStateInternal = MutableStateFlow(SessionSetupUiState())

    val uiState: StateFlow<SessionSetupUiState> = combineWithStory(
        uiStateInternal,
        database.storyDao().observeById(storyId),
    ).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SessionSetupUiState(),
    )

    init {
        viewModelScope.launch {
            val classes = database.characterClassDao().getAll()
            update { it.copy(classes = classes) }
        }
    }

    private fun update(block: (SessionSetupUiState) -> SessionSetupUiState) {
        uiStateInternal.value = block(uiStateInternal.value)
    }

    fun setSessionName(name: String) = update { it.copy(sessionName = name) }

    fun setLanguage(languageCode: String) = update { it.copy(languageCode = languageCode) }

    fun updateSeat(index: Int, seat: SeatUi) = update { state ->
        if (index !in state.seats.indices) return@update state
        state.copy(seats = state.seats.toMutableList().also { it[index] = seat })
    }

    fun addSeat() = update { state ->
        if (state.seats.size >= MAX_SEATS) return@update state
        state.copy(seats = state.seats + SeatUi(languageCode = state.languageCode))
    }

    fun removeSeat() = update { state ->
        if (state.seats.size <= MIN_SEATS) return@update state
        state.copy(seats = state.seats.dropLast(1))
    }

    fun createSession() {
        val state = uiStateInternal.value
        val validationError = validate(state)
        if (validationError != null) {
            update { it.copy(error = validationError) }
            return
        }
        update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            val sessionId = AppGraph.sessionRepository.createSession(
                storyId = storyId,
                sessionName = state.sessionName,
                languageCode = state.languageCode,
                players = state.seats.map { seat ->
                    PlayerDraft(
                        displayName = seat.name.trim(),
                        preferredLanguage = seat.languageCode,
                        classId = checkNotNull(seat.classId),
                    )
                },
            )
            update { it.copy(busy = false) }
            if (sessionId != null) {
                _events.value = SessionSetupEvent.SessionCreated(sessionId)
            } else {
                update { it.copy(error = "That story isn't ready to play yet.") }
            }
        }
    }

    fun consumeEvent() {
        _events.value = null
    }

    companion object {

        const val ARG_STORY_ID = "storyId"
        const val MIN_SEATS = 2
        const val MAX_SEATS = 4

        /** Table language options offered in the picker. */
        val LANGUAGE_OPTIONS = listOf(
            "en-IN" to "English (India)",
            "kn-IN" to "Kannada",
            "hi-IN" to "Hindi",
            "ta-IN" to "Tamil",
            "te-IN" to "Telugu",
            "bn-IN" to "Bengali",
            "mr-IN" to "Marathi",
            "ml-IN" to "Malayalam",
            "gu-IN" to "Gujarati",
            "pa-IN" to "Punjabi",
        )

        /**
         * Pure form validation — null when the form may be submitted. Kept
         * out of the ViewModel so it can be unit-tested without Android.
         */
        fun validate(state: SessionSetupUiState): String? = when {
            state.seats.size !in MIN_SEATS..MAX_SEATS ->
                "A table needs ${MIN_SEATS}–${MAX_SEATS} players."
            state.seats.any { it.name.isBlank() } ->
                "Every player needs a name."
            state.seats.any { it.classId == null } ->
                "Every player must choose a hero class."
            state.languageCode !in LANGUAGE_OPTIONS.map { it.first } ->
                "Pick a table language."
            else -> null
        }
    }
}

/** One-shot navigation intents emitted by [SessionSetupViewModel]. */
sealed interface SessionSetupEvent {
    data class SessionCreated(val sessionId: Long) : SessionSetupEvent
}

/** Merge the mutable form state with the reactive story row. */
private fun combineWithStory(
    form: StateFlow<SessionSetupUiState>,
    story: Flow<Story?>,
): Flow<SessionSetupUiState> =
    combine(form, story) { formState, storyRow ->
        formState.copy(
            story = storyRow,
            sessionName = formState.sessionName.ifBlank { storyRow?.title.orEmpty() },
        )
    }