package com.jt.dnd.ui.play

import android.app.Application
import android.graphics.Bitmap
import android.media.AudioManager
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.jt.dnd.data.image.ReadyImages
import com.jt.dnd.data.image.ReadyResponseArt
import com.jt.dnd.data.image.ResponseImageCache
import com.jt.dnd.data.local.entity.CharacterClass
import com.jt.dnd.data.local.entity.NodeExit
import com.jt.dnd.data.local.entity.Pathway
import com.jt.dnd.data.local.entity.Player
import com.jt.dnd.data.local.entity.Session
import com.jt.dnd.data.local.entity.SessionPlayerCharacter
import com.jt.dnd.data.local.entity.TurnHistory
import com.jt.dnd.data.remote.GeminiImageClient
import com.jt.dnd.data.remote.SarvamConfig
import com.jt.dnd.data.remote.SarvamException
import com.jt.dnd.game.turn.RollStage
import com.jt.dnd.game.turn.TurnInput
import com.jt.dnd.game.turn.TurnResult
import com.jt.dnd.game.turn.TurnVerdict
import com.jt.dnd.model.RuleType
import com.jt.dnd.ui.AppGraph
import com.jt.dnd.ui.diagnostics.Diagnostics
import com.jt.dnd.ui.model.DiceRollRecord
import com.jt.dnd.ui.onboarding.OnboardingStore
import com.jt.dnd.ui.voice.MediaRecorderPttRecorder
import com.jt.dnd.ui.voice.NarrationAudioCache
import com.jt.dnd.ui.voice.VoiceRecorder
import com.jt.dnd.ui.voice.WavAudioPlayer
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One hero card in the middle zone. */
data class PlayerCardUi(
    val playerId: Long,
    val displayName: String,
    val heroName: String,
    val className: String,
    val tagline: String,
    val hp: Int,
    val maxHp: Int,
    val karma: Int,
    val isAlive: Boolean,
    val strength: Int,
    val wisdom: Int,
    val charisma: Int,
    val abilityName: String,
    val abilityDescription: String,
    val abilityUsesLeft: Int,
    /** UI-only avatar photo; never touches the DB schema. */
    val avatar: Bitmap? = null,
)

/** A way forward, shown as prose in the Challenge tab — never a numbered menu. */
data class ExitUi(
    val id: Long,
    val label: String,
    val physicalCue: String,
)

/** One node on the Map tab. */
data class MapNodeUi(
    val id: Long,
    val title: String,
    val visited: Boolean,
    val isCurrent: Boolean,
    /** True once Gemini art for this node is on disk — draws the thumbnail. */
    val artReady: Boolean = false,
)

/** The hazard card revealed after prism resolves an exit with a real rule. */
data class HazardUi(
    val label: String,
    val description: String,
    val ruleTypeName: String,
    val statUsed: String?,
    val targetValue: Int?,
    val attemptsRequired: Int,
)

/** Dice widget state in the top zone. */
data class DiceWidgetUi(
    val summary: String,
    val targetValue: Int?,
)

/** One replayable line in the "Echoes of the road" archive. */
data class EchoUi(
    val id: Long,
    val turnNumber: Int?,
    val text: String,
    /** A blessed word (dharma, karma, fate…) marks the line with a ✦. */
    val resonant: Boolean,
    /** The planted easter-egg whisper — never a real turn. */
    val secret: Boolean,
)

/** What is being spoken right now, for word-by-word highlighting. */
data class NarrationPlaybackUi(
    val clipId: Long,
    val text: String,
    /** Non-null when an archived echo (not the live narration) is replaying. */
    val turnNumber: Int?,
    val positionMs: Int,
    val totalMs: Int,
    /** Mouth energy (0..1) at the live playhead — drives the DM's lip-sync. */
    val mouthAmplitude: Float = 0f,
)

/** Where the table is in the turn lifecycle. */
sealed interface TurnPhase {
    data object Idle : TurnPhase
    data object Listening : TurnPhase
    data object Processing : TurnPhase

    /**
     * A real rule stopped the turn: the dice block is live, the roll reminder
     * is spoken by the narrator and shown on screen, and nothing commits
     * until the table's genuine dice settle ([PlayTableViewModel.onDiceSettled]).
     */
    data class AwaitingRoll(
        val challengeId: Long,
        val heroName: String,
        val statLabel: String,
        val statValue: Int,
        val targetValue: Int,
        val stage: RollStage,
        /** The spoken + shown roll reminder (templated, narrator-voiced). */
        val prompt: String,
    ) : TurnPhase

    data class Spoken(
        val narration: String,
        val subtitle: String,
        val dice: DiceWidgetUi?,
        val hazard: HazardUi?,
        val turnNumber: Int? = null,
    ) : TurnPhase

    data class Reprompt(val message: String) : TurnPhase

    data class Failed(val message: String, val fatal: Boolean) : TurnPhase
}

/** Everything the three zones draw. */
data class PlayTableUiState(
    val sessionName: String = "",
    val sceneTitle: String = "",
    val sceneDescription: String = "",
    val exits: List<ExitUi> = emptyList(),
    val cards: List<PlayerCardUi> = emptyList(),
    val activePlayerId: Long? = null,
    val phase: TurnPhase = TurnPhase.Idle,
    val mapNodes: List<MapNodeUi> = emptyList(),
    /** Story edges — drawn as curved trails on the Map tab. */
    val pathways: List<Pathway> = emptyList(),
    /** Word-by-word playback of the current narration (null when silent). */
    val narrationPlayback: NarrationPlaybackUi? = null,
    /** The archive: every past narration line, newest first, eggs included. */
    val echoes: List<EchoUi> = emptyList(),
    /** Story the session plays through — locates the scene-art cache. */
    val storyId: Long? = null,
    /** The node the hero stands on right now (null before the first turn). */
    val currentNodeId: Long? = null,
    /** Node ids with generated art on disk — drives the fade-in (see ReadyImages). */
    val readyImageIds: Set<Long> = emptySet(),
    /**
     * The round's retained dice roll — the settled faces stay readable
     * through the verdict (null before any roll, and from the next turn on).
     */
    val lastRoll: DiceRollRecord? = null,
    /**
     * Cache key of the Gemini art generated for THIS DM response (null
     * until it lands on disk) — the Scene Banner's top art tier.
     */
    val responseArtKey: String? = null,
    /**
     * First-turn banner: raised the moment turn 1 commits ("the saga has
     * begun"), dismissed by the player. One-shot per session.
     */
    val showFirstTurnBanner: Boolean = false,
    /**
     * Snapshot of the last narration the Sutradhar spoke. While the mic is
     * armed ([TurnPhase.Listening]) or the turn is being weighed
     * ([TurnPhase.Processing]), the narration zone keeps this on the board —
     * dimmed — instead of collapsing: a shrinking zone would slide the player
     * cards out from under a finger that is still holding the card, and the
     * armed hold would be cancelled.
     */
    val lastSpoken: TurnPhase.Spoken? = null,
    /**
     * The DM's voice is being synthesized (turn narration or the session
     * intro) — drives the small loading spinner beside the enlarged face,
     * shown until the first word of the narration is heard.
     */
    val dmBusy: Boolean = false,
    /**
     * Session-start blur gate: while true, everything except the DM zone is
     * blurred — the campaign intro is still on its way and the DM speaks
     * first. Lowered the moment the first spoken word lands.
     */
    val awaitingFirstWord: Boolean = false,
)

/**
 * The Play Table: one utterance in, one committed turn out.
 *
 * Zones (per the approved wireframe):
 *  - TOP: Sutradhar narration + subtitle + dice result; the hazard rule
 *    appears here ONLY when sarvam-prism resolved an exit whose
 *    `ruleType != NONE` (exit rule, then its linked pathway rule).
 *  - MIDDLE: player cards side by side; each card is that player's
 *    push-to-talk (plus a typed fallback for silent tables).
 *  - BOTTOM: focus panel with horizontal tabs (Challenge | Stats | Powers | Map).
 *
 * All math stays in Kotlin ([AppGraph.turnOrchestrator] → dice engine → one
 * transaction); the LLM only narrates and routes. Avatars live in UI state
 * only — the D1–D5 schemas are untouched.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayTableViewModel(
    application: Application,
    savedStateHandle: SavedStateHandle,
) : AndroidViewModel(application) {

    private val sessionId: Long = checkNotNull(savedStateHandle[ARG_SESSION_ID])

    private val database = AppGraph.database

    private val recorder: VoiceRecorder = MediaRecorderPttRecorder(application)

    /**
     * Narration player with transient audio focus: narration ducks whatever
     * the device was playing (music, another app) instead of fighting it.
     * The AudioManager is optional — unit tests construct the player without it.
     */
    private val audioPlayer = WavAudioPlayer(
        application.getSystemService(AudioManager::class.java),
        onFirstWord = { onFirstNarrationWord() },
    )

    /** Narration WAV cache (cacheDir only — the DB never holds audio). */
    private val narrationCache = NarrationAudioCache(application)

    /** Monotonic id per clip; ties [ActiveNarration] to the player's clip. */
    private var clipCounter = 0L

    /** Which narration text the current clip belongs to (null = silent). */
    private data class ActiveNarration(
        val clipId: Long,
        val text: String,
        val turnNumber: Int?,
    )

    private val _activeNarration = MutableStateFlow<ActiveNarration?>(null)

    /** UI-only avatar photos (playerId → captured Bitmap). Never persisted. */
    private val _avatars = MutableStateFlow<Map<Long, Bitmap>>(emptyMap())

    /**
     * The DM's mouth opens on the first spoken word. While the opening
     * intro is being synthesized the table is blurred (except the DM), so
     * the very first audible word is also what lifts the gate — one hook
     * covers both signals.
     */
    private fun onFirstNarrationWord() {
        _awaitingFirstWord.value = false
        _dmBusy.value = false
    }

    /**
     * The round's retained dice roll — the genuine faces exactly as they
     * settled, plus what they were rolled against. Stays on the board after
     * the verdict lands (and the toggle icon re-opens it any time) until the
     * next turn begins. The turn number is only filled in [onSpoken]: it is
     * assigned inside the turn transaction, after the roll.
     */
    private val _lastRoll = MutableStateFlow<DiceRollRecord?>(null)

    /** Which card holds the table (pass-and-play speaker). */
    private val _activePlayerId = MutableStateFlow<Long?>(null)

    /** Typed fallback draft, kept here so it survives rotation. */
    private val _typedDraft = MutableStateFlow("")

    private val _phase = MutableStateFlow<TurnPhase>(TurnPhase.Idle)

    /**
     * The last spoken narration, snapshotted the moment it lands — the
     * narration zone draws it (dimmed) through Listening/Processing so the
     * page height never collapses under a held finger. See
     * [PlayTableUiState.lastSpoken].
     */
    private val _lastSpoken = MutableStateFlow<TurnPhase.Spoken?>(null)

    /**
     * First-turn banner, one-shot per session: raised when turn 1 commits,
     * lowered by [dismissFirstTurnBanner] (and never re-raised — the saga
     * has begun, once is enough).
     */
    private val _showFirstTurnBanner = MutableStateFlow(false)

    /**
     * While the DM's own voice is being synthesized (turn narration or the
     * session intro) the table shows a small loading spinner beside the
     * enlarged face. Raised the moment the first word of the narration is
     * heard — before any video/image streams in.
     */
    private val _dmBusy = MutableStateFlow(false)

    /**
     * The session-start blur gate: raised while the campaign intro is being
     * composed/synthesized (so a fresh table opens with the DM speaking
     * first and everything else blurred), lowered the moment the first
     * spoken word lands. Resumed sessions with the intro already played
     * (flag set) never raise it.
     */
    private val _awaitingFirstWord = MutableStateFlow(false)

    /** Hard cap on one held utterance; the timer auto-commits past it. */
    private var autoCommitJob: Job? = null

    private var recordingJob: Job? = null

    init {
        // Campaign-start audio intro — once per session: names Sarvam
        // (voice) and Gemini (art), hooks the campaign, then the table is
        // handed back for the first challenge. Silent when the flag is
        // already set or the session is unreadable.
        viewModelScope.launch { maybePlayCampaignIntro() }
    }

    /**
     * Speaks the campaign intro when [OnboardingStore] has not seen this
     * session before. The flag is set BEFORE speaking so a failed TTS
     * (missing key, outage) can never loop the intro on every open — the
     * table simply starts quiet, and turns fail diegetically as usual.
     * While the intro is still on its way, the blur gate stays raised so
     * the table opens on a blurred board and the DM speaking first is
     * what unlocks it.
     */
    private suspend fun maybePlayCampaignIntro() {
        val app = getApplication<Application>()
        if (OnboardingStore.hasCampaignIntro(app, sessionId)) return
        OnboardingStore.markCampaignIntro(app, sessionId)
        _awaitingFirstWord.value = true
        val session = database.sessionDao().getById(sessionId)
        if (session == null) {
            // Unreadable session: nothing to say — lift the gate rather
            // than blur a table that will never hear the DM.
            _awaitingFirstWord.value = false
            return
        }
        val story = database.storyDao().getById(session.storyId)
        // backstory first, setting as fallback; campaignIntroText skips the
        // hook entirely when both end up blank.
        val storyContext = story?.let { s -> s.backstory.ifBlank { s.setting } }
        val text = PlayTableLogic.campaignIntroText(
            sessionName = session.sessionName,
            storyContext = storyContext,
        )
        replayNarration(text)
    }

    val typedDraft: StateFlow<String> = _typedDraft.asStateFlow()

    val uiState: StateFlow<PlayTableUiState> = buildUiState()

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun buildUiState(): StateFlow<PlayTableUiState> {
        // 1. Session + party rows → cards. Re-emits whenever HP, the playhead
        //    or a seat changes.
        val sessionAndParty: Flow<Pair<Session?, PlayTableUiState>> = combine(
            database.sessionDao().observeById(sessionId),
            database.playerInSessionDao().observePlayersInOrder(sessionId),
            database.sessionPlayerCharacterDao().observeForSession(sessionId),
            database.characterClassDao().observeAll(),
        ) { session, players, heroes, classes ->
            session to PlayTableUiState(
                sessionName = session?.sessionName.orEmpty(),
                cards = buildCards(players, heroes, classes),
            )
        }

        // 2. The playhead splices in the live scene (title/description +
        //    exits) and the Map tab (whole-story nodes, marked visited).
        val withSceneAndMap: Flow<PlayTableUiState> = sessionAndParty.flatMapLatest { (session, base) ->
            val currentNodeId = session?.currentNodeId
            val storyId = session?.storyId

            val scene: Flow<PlayTableUiState> = if (currentNodeId == null) {
                flowOf(base.copy(storyId = storyId))
            } else {
                database.storyNodeDao().observeById(currentNodeId)
                    .combine(database.nodeExitDao().observeExitsForNode(currentNodeId)) { node, exits ->
                        base.copy(
                            sceneTitle = node?.title.orEmpty(),
                            sceneDescription = node?.sceneDescription.orEmpty(),
                            exits = exits.map { ExitUi(it.id, it.label, it.physicalCue) },
                            storyId = storyId,
                            currentNodeId = currentNodeId,
                        )
                    }
            }

            val map: Flow<List<MapNodeUi>> = if (storyId == null) {
                flowOf(emptyList())
            } else {
                database.storyNodeDao().observeAllByStory(storyId)
                    .combine(database.turnHistoryDao().observeAll(sessionId)) { nodes, turns ->
                        val visitedIds = turns.mapNotNull { it.nodeId }.toSet()
                        nodes.map { node ->
                            MapNodeUi(
                                id = node.id,
                                title = node.title,
                                visited = node.id in visitedIds || node.id == currentNodeId,
                                isCurrent = node.id == currentNodeId,
                            )
                        }
                    }
            }

            val pathways: Flow<List<Pathway>> = if (storyId == null) {
                flowOf(emptyList())
            } else {
                database.pathwayDao().observeAllForStory(storyId)
            }

            scene.combine(map) { state, mapNodes -> state.copy(mapNodes = mapNodes) }
                .combine(pathways) { state, edges -> state.copy(pathways = edges) }
        }

        // 3. Avatars, active speaker and turn phase splice in last.
        return withSceneAndMap
            .combine(_avatars) { state, avatars ->
                state.copy(cards = state.cards.map { it.copy(avatar = avatars[it.playerId]) })
            }
            .combine(_activePlayerId) { state, active ->
                val aliveIds = state.cards.filter { it.isAlive }.map { it.playerId }
                state.copy(activePlayerId = active ?: PlayTableLogic.firstSpeaker(aliveIds))
            }
            .combine(_phase) { state, phase ->
                state.copy(phase = phase)
            }
            .combine(_lastSpoken) { state, spoken ->
                // The remembered narration — the zone keeps it on the board
                // (dimmed) while the mic is armed or the turn is weighed, so
                // the layout never collapses under a held finger.
                state.copy(lastSpoken = spoken)
            }
            .combine(
                // Narration playback: tie the active text to the player's
                // live clip. (Top-level 2-flow combine; the clipId tie keeps
                // a stale clip from ever highlighting the wrong line.)
                combine(_activeNarration, audioPlayer.clip) { active, clip ->
                    if (active == null || clip == null || active.clipId != clip.clipId) {
                        null
                    } else {
                        NarrationPlaybackUi(
                            clipId = clip.clipId,
                            text = active.text,
                            turnNumber = active.turnNumber,
                            positionMs = clip.positionMs,
                            totalMs = clip.totalMs,
                            // Real voice energy at the playhead — the
                            // Sutradhar's mouth opens and closes with it.
                            mouthAmplitude = clip.mouthAt(clip.positionMs),
                        )
                    }
                },
            ) { state, playback ->
                state.copy(narrationPlayback = playback)
            }
            .combine(database.turnHistoryDao().observeAll(sessionId)) { state, turns ->
                state.copy(echoes = buildEchoes(turns))
            }
            .combine(ReadyImages.readyNodeIds) { state, readyIds ->
                // The moment a painting lands on disk, the Scene Banner and
                // the Map thumbnail fade it in — no polling, no restart.
                state.copy(
                    readyImageIds = readyIds,
                    mapNodes = state.mapNodes.map { node ->
                        node.copy(artReady = readyIds.contains(node.id))
                    },
                )
            }
            .combine(ReadyResponseArt.readyKeys) { state, readyKeys ->
                // Response art for THIS DM response — a fresh painting every
                // turn — fades into the banner the moment its file lands.
                val turn = (state.phase as? TurnPhase.Spoken)?.turnNumber
                val key = turn?.let { ResponseImageCache.key(sessionId, it) }
                state.copy(responseArtKey = key?.takeIf { it in readyKeys })
            }
            .combine(_lastRoll) { state, roll ->
                // The round's retained roll — survives the verdict so the
                // table can still read what it rolled.
                state.copy(lastRoll = roll)
            }
            .combine(_showFirstTurnBanner) { state, show ->
                state.copy(showFirstTurnBanner = show)
            }
            .combine(_dmBusy) { state, busy ->
                state.copy(dmBusy = busy)
            }
            .combine(_awaitingFirstWord) { state, awaiting ->
                state.copy(awaitingFirstWord = awaiting)
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = PlayTableUiState(),
            )
    }

    // -------------------------------------------------------------
    // Push-to-talk (one utterance → one full turn)
    // -------------------------------------------------------------

    /** Press: begin capturing audio for [playerId]. */
    fun startListening(playerId: Long) {
        val phase = _phase.value
        if (phase is TurnPhase.Processing || phase is TurnPhase.Listening) return
        // Re-speaking while a roll is pending discards it — the pending check
        // dies with the new utterance (nothing durable is held for it).
        if (phase is TurnPhase.AwaitingRoll) AppGraph.turnOrchestrator.discardRoll(phase.challengeId)
        // Barge-in: the player's voice supersedes any narration still
        // playing (including the campaign intro) — cut it the instant the
        // card is held, never let the table talk over the table.
        audioPlayer.stop()
        _activePlayerId.value = playerId
        _phase.value = TurnPhase.Listening
        // Hard cap safety net: MediaRecorder already stops at 45s, but if
        // the player keeps holding past it, auto-commit what was captured
        // instead of trapping the table in Listening forever.
        autoCommitJob?.cancel()
        autoCommitJob = viewModelScope.launch {
            delay(PTT_MAX_UTTERANCE_MS)
            if (_phase.value is TurnPhase.Listening) stopListening()
        }
        recordingJob = viewModelScope.launch {
            val started = recorder.start()
            // Still the listening session? A drag-away cancel that landed
            // mid-start makes start() fail too — that one is intentional, so
            // only surface the failure while we're still listening.
            if (!started && _phase.value is TurnPhase.Listening) {
                _phase.value = TurnPhase.Reprompt(
                    "The table's microphone balked — try again, or type your deed.",
                )
            }
        }
    }

    /** Release: stop capturing and run the full turn pipeline. */
    fun stopListening() {
        val job = recordingJob
        recordingJob = null
        autoCommitJob?.cancel()
        autoCommitJob = null
        viewModelScope.launch {
            job?.join()
            val audio = recorder.stopAndReturnAudio()
            if (audio.isEmpty()) {
                _phase.value = TurnPhase.Reprompt(
                    "Silence, traveler. Hold the card and speak — or type your deed.",
                )
                return@launch
            }
            runTurn(TurnInput(sessionId, _activePlayerId.value ?: 0L, audio))
        }
    }

    fun cancelListening() {
        recordingJob = null
        autoCommitJob?.cancel()
        autoCommitJob = null
        recorder.cancel()
        if (_phase.value is TurnPhase.Listening) _phase.value = TurnPhase.Idle
    }

    override fun onCleared() {
        // Never leave the mic hot if the table is destroyed mid-utterance:
        // drop any in-flight start, then stop/cancel whatever was adopted.
        recordingJob?.cancel()
        recordingJob = null
        autoCommitJob?.cancel()
        autoCommitJob = null
        recorder.cancel()
        // And never leave narration audio playing into a dead screen.
        audioPlayer.stop()
        super.onCleared()
    }

    /** Typed fallback: same pipeline, STT hop skipped. */
    fun submitTypedAction(playerId: Long) {
        val text = _typedDraft.value.trim()
        if (text.isEmpty() || _phase.value is TurnPhase.Processing) return
        // A new deed while a roll is pending supersedes it — discard the
        // challenge so it can never be resolved after the fact.
        val phase = _phase.value
        if (phase is TurnPhase.AwaitingRoll) AppGraph.turnOrchestrator.discardRoll(phase.challengeId)
        _typedDraft.value = ""
        _activePlayerId.value = playerId
        viewModelScope.launch {
            runTurn(
                TurnInput(
                    sessionId = sessionId,
                    playerId = playerId,
                    audioBytes = ByteArray(0),
                    prefilledTranscript = text,
                ),
            )
        }
    }

    fun onTypedDraftChange(text: String) {
        _typedDraft.value = text
    }

    /** The player waved the first-turn banner away — once is enough. */
    fun dismissFirstTurnBanner() {
        _showFirstTurnBanner.value = false
    }

    // -------------------------------------------------------------
    // Narration replay ("echoes of the road")
    // -------------------------------------------------------------

    /**
     * Replay any narration line — the live one or an archived echo. Cached
     * audio plays instantly; a cache miss re-synthesizes once and stores the
     * result, so later replays of the same line are free.
     */
    fun replayNarration(text: String, turnNumber: Int? = null) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            // While the voice is fetched/synthesized the DM spinner is up;
            // the first spoken word (audioPlayer.play) lowers it.
            _dmBusy.value = true
            val wav = narrationCache.load(SarvamConfig.NARRATOR_SPEAKER, trimmed)
                ?: synthesize(trimmed)
            if (wav == null) {
                _dmBusy.value = false
                _awaitingFirstWord.value = false
                return@launch
            }
            val clipId = ++clipCounter
            _activeNarration.value = ActiveNarration(clipId, trimmed, turnNumber)
            narrationCache.store(SarvamConfig.NARRATOR_SPEAKER, trimmed, wav)
            audioPlayer.play(clipId, wav)
            _dmBusy.value = false
        }
    }

    /** On-demand TTS for an uncached echo; null on any API failure. */
    private suspend fun synthesize(text: String): ByteArray? {
        val languageCode = database.sessionDao().getById(sessionId)?.languageCode ?: return null
        return try {
            AppGraph.sarvamApi.synthesize(text, languageCode, SarvamConfig.NARRATOR_SPEAKER)
        } catch (e: SarvamException) {
            // Silent on the UI — the line simply stays text — but journaled
            // for the debug diagnostics drawer.
            Diagnostics.record("Sarvam TTS", e.message)
            null
        }
    }

    /**
     * The "Echoes of the road" archive: every persisted narration line,
     * newest first, plus the planted easter-egg whisper once the session
     * has outlived [PlayTableLogic.SECRET_ECHO_TURN] turns.
     */
    private fun buildEchoes(turns: List<TurnHistory>): List<EchoUi> {
        val echoes = turns.asReversed().mapNotNull { turn ->
            val text = turn.dmNarration?.trim().orEmpty()
            if (text.isEmpty()) return@mapNotNull null
            EchoUi(
                id = turn.id,
                turnNumber = turn.turnNumber,
                text = text,
                resonant = PlayTableLogic.isResonant(text),
                secret = false,
            )
        }
        val secret = PlayTableLogic.secretEchoFor(turns.maxOfOrNull { it.turnNumber } ?: 0)
            ?.let { EchoUi(id = -1L, turnNumber = null, text = it, resonant = true, secret = true) }
        return if (secret != null) listOf(secret) + echoes else echoes
    }

    // -------------------------------------------------------------
    // Avatars (UI-only; D1–D5 schemas stay untouched)
    // -------------------------------------------------------------

    fun setAvatar(playerId: Long, bitmap: Bitmap) {
        _avatars.value = _avatars.value + (playerId to bitmap)
    }

    // -------------------------------------------------------------
    // Turn execution
    // -------------------------------------------------------------

    private suspend fun runTurn(input: TurnInput) {
        // A new turn begins: the previous round's retained roll dies with it.
        _lastRoll.value = null
        _phase.value = TurnPhase.Processing
        // The DM spinner rides on the narration-synthesis window — raised
        // when the verdict arrives (onSpoken) and lowered the moment the
        // first spoken word lands (WavAudioPlayer.onFirstWord).
        when (val result = AppGraph.turnOrchestrator.runTurn(input)) {
            is TurnResult.Reprompt -> _phase.value = TurnPhase.Reprompt(result.message)

            is TurnResult.Failed -> failFrom(result)

            is TurnResult.AwaitingRoll -> onAwaitingRoll(result)

            is TurnResult.Spoken -> onSpoken(result)
        }
    }

    /** Shared failure mapping for both turn entry points. */
    private fun failFrom(result: TurnResult.Failed) {
        // Silent on the UI, but the debug diagnostics drawer keeps the
        // journal: every swallowed Sarvam failure stays diagnosable.
        (result.cause as? SarvamException)?.let {
            Diagnostics.record("Sarvam", it.message)
        }
        _phase.value = TurnPhase.Failed(
            message = result.message,
            fatal = result.cause is SarvamException.MissingApiKeyException ||
                result.cause is SarvamException.InvalidApiKeyException ||
                result.cause is SarvamException.InsufficientQuotaException,
        )
    }

    /**
     * A real rule stopped the turn before anything committed: surface the roll
     * reminder — spoken by the narrator (cached like any other clip) AND shown
     * on screen — and wait for the table's genuine dice.
     */
    private fun onAwaitingRoll(result: TurnResult.AwaitingRoll) {
        val prompt = PlayTableLogic.rollPrompt(
            heroName = result.heroName,
            statLabel = result.statLabel,
            targetValue = result.targetValue,
            stage = result.stage,
        )
        _phase.value = TurnPhase.AwaitingRoll(
            challengeId = result.challengeId,
            heroName = result.heroName,
            statLabel = result.statLabel,
            statValue = result.statValue,
            targetValue = result.targetValue,
            stage = result.stage,
            prompt = prompt,
        )
        replayNarration(prompt)
    }

    /**
     * The player's genuine dice have settled. Hand them to the orchestrator,
     * which judges exactly these values (it never re-rolls) and either commits
     * the turn or queues the linked pathway's roll.
     */
    fun onDiceSettled(dice: List<Int>) {
        val phase = _phase.value
        if (phase !is TurnPhase.AwaitingRoll) return
        // Retain exactly the faces shown — the retained display never
        // re-rolls (the dice honesty rule holds for the record too).
        if (dice.size == 2) {
            _lastRoll.value = DiceRollRecord(
                turnNumber = null,
                challengeId = phase.challengeId,
                statLabel = phase.statLabel,
                statValue = phase.statValue,
                faces = dice[0] to dice[1],
                targetValue = phase.targetValue,
            )
        }
        _phase.value = TurnPhase.Processing
        _dmBusy.value = true
        viewModelScope.launch {
            when (val result = AppGraph.turnOrchestrator.resolveRoll(phase.challengeId, dice)) {
                is TurnResult.Reprompt -> _phase.value = TurnPhase.Reprompt(result.message)
                is TurnResult.Failed -> failFrom(result)
                is TurnResult.AwaitingRoll -> onAwaitingRoll(result)
                is TurnResult.Spoken -> onSpoken(result)
            }
        }
    }

    private suspend fun onSpoken(result: TurnResult.Spoken) {
        // Voice the committed narration; a TTS failure leaves audio null but
        // the text is already on the board. The audio is cached, so replaying
        // this line later ("echoes of the road") costs zero API calls.
        result.audio?.let { audio ->
            // The verdict has landed and the voice is on its way — the DM
            // spinner rises now, until the first spoken word.
            _dmBusy.value = true
            val clipId = ++clipCounter
            _activeNarration.value = ActiveNarration(clipId, result.narration, result.turnNumber)
            audioPlayer.play(clipId, audio)
            narrationCache.store(SarvamConfig.NARRATOR_SPEAKER, result.narration, audio)
        }

        // Finalize the retained roll with the turn it belongs to — the turn
        // number is assigned inside the turn transaction, so only known now.
        _lastRoll.value = _lastRoll.value?.copy(turnNumber = result.turnNumber)

        // Banner art for THIS response: cache first, Gemini on a miss —
        // entirely in the background. Narration and TTS never wait for it,
        // and any failure leaves the banner on its node art / gradient.
        generateResponseArt(result.turnNumber, result.narration)

        // The hazard rule is revealed ONLY here, and only when prism resolved
        // an exit whose ruleType != NONE (exit rule, then its linked pathway).
        val hazard = if (result.verdict != TurnVerdict.INVESTIGATED) {
            revealHazardForLatestTurn()
        } else {
            null
        }

        val spoken = TurnPhase.Spoken(
            narration = result.narration,
            subtitle = PlayTableLogic.subtitleFor(result.narration),
            dice = result.diceRollSummary?.let { DiceWidgetUi(it, targetValue = null) },
            hazard = hazard,
            turnNumber = result.turnNumber,
        )
        _phase.value = spoken
        // Snapshot for the narration zone: through the next Listening /
        // Processing phases it keeps the board's height stable (dimmed),
        // so a held finger never loses its card mid-hold.
        _lastSpoken.value = spoken

        // The first turn itself carries the banner — the saga has begun,
        // and the table says so out loud (on screen) the moment it lands.
        if (result.turnNumber == 1) _showFirstTurnBanner.value = true

        // Pass-and-play: the next living speaker takes the table.
        val heroes = database.sessionPlayerCharacterDao().getForSession(sessionId)
        _activePlayerId.value = PlayTableLogic.nextSpeaker(
            _activePlayerId.value,
            heroes.filter { it.isAlive }.map { it.playerId },
        )
    }

    /**
     * Per-response banner art for the committed turn: check the disk cache
     * first, and on a miss ask Gemini for a painting of the narration
     * excerpt, then cache it and publish the key so the Scene Banner fades
     * it in. Pure garnish — every failure is swallowed and the banner simply
     * keeps whatever tier it already has; the table never waits for this.
     */
    private fun generateResponseArt(turnNumber: Int?, narration: String) {
        if (turnNumber == null) return
        val key = ResponseImageCache.key(sessionId, turnNumber)
        viewModelScope.launch {
            try {
                if (AppGraph.responseImageCache.hasCached(key)) return@launch
                val excerpt = narration.trim().take(RESPONSE_ART_PROMPT_CHARS)
                if (excerpt.isEmpty()) return@launch
                val bytes = AppGraph.geminiImageClient.generateImage(
                    GeminiImageClient.PROMPT_PREFIX + excerpt,
                )
                AppGraph.responseImageCache.write(key, bytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Garnish only — never surface, never block the table — but
                // leave a diagnostic line so a blocked key or an outage is
                // visible in logcat instead of silent.
                Log.w(TAG, "Response art for turn $turnNumber failed: ${e.message}")
                Diagnostics.record("Gemini art", e.message)
            }
        }
    }

    /**
     * Reads the just-committed turn row and walks its matched exit: if the
     * exit (or its linked pathway) carried a real rule, surface it; otherwise
     * no hazard card ever appears.
     */
    private suspend fun revealHazardForLatestTurn(): HazardUi? {
        val latest = database.turnHistoryDao().getRecentTurns(sessionId, limit = 1).firstOrNull()
        val exitId = latest?.matchedExitId ?: return null
        val exit: NodeExit = database.nodeExitDao().getById(exitId) ?: return null

        val pathway: Pathway? = database.pathwayDao().getByExitId(exitId)
        // Linked pathway rule wins over the exit's own rule when it's real.
        val effectiveRuleType = PlayTableLogic.hazardRuleType(exit.ruleType, pathway?.ruleType)
            ?: return null

        val rule: Any = if (pathway != null && effectiveRuleType == pathway.ruleType) pathway else exit
        val obstacleId = when (rule) {
            is Pathway -> rule.obstacleId
            else -> exit.obstacleId
        }
        val description = obstacleId?.let { database.obstacleDao().getById(it)?.description }.orEmpty()

        return when (rule) {
            is Pathway -> hazardFrom(
                exit.label, description, rule.ruleType,
                rule.statUsed?.name, rule.targetValue, rule.attemptsRequired,
            )
            is NodeExit -> hazardFrom(
                exit.label, description, rule.ruleType,
                rule.statUsed?.name, rule.targetValue, rule.attemptsRequired,
            )
            else -> null
        }
    }

    private fun hazardFrom(
        label: String,
        description: String,
        ruleType: RuleType,
        statUsed: String?,
        targetValue: Int?,
        attemptsRequired: Int,
    ) = HazardUi(
        label = label.ifBlank { "A hazard bars the way" },
        description = description,
        ruleTypeName = ruleType.name.lowercase().replace('_', ' '),
        statUsed = statUsed?.lowercase(),
        targetValue = targetValue,
        attemptsRequired = attemptsRequired,
        )

    // -------------------------------------------------------------
    // State assembly helpers
    // -------------------------------------------------------------

    private fun buildCards(
        players: List<Player>,
        heroes: List<SessionPlayerCharacter>,
        classes: List<CharacterClass>,
    ): List<PlayerCardUi> {
        val heroByPlayer = heroes.associateBy { it.playerId }
        val classById = classes.associateBy { it.id }
        return players.mapNotNull { player ->
            val hero = heroByPlayer[player.id] ?: return@mapNotNull null
            val klass: CharacterClass? = classById[hero.characterId]
            PlayerCardUi(
                playerId = player.id,
                displayName = player.displayName,
                heroName = hero.heroName,
                className = klass?.className.orEmpty(),
                tagline = klass?.description.orEmpty(),
                hp = hero.hp,
                maxHp = hero.maxHp,
                karma = hero.karma,
                isAlive = hero.isAlive,
                strength = hero.strength,
                wisdom = hero.wisdom,
                charisma = hero.charisma,
                abilityName = klass?.abilityName.orEmpty(),
                abilityDescription = klass?.abilityDescription.orEmpty(),
                abilityUsesLeft = hero.abilityUsesLeft,
            )
        }
    }

    companion object {
        private const val TAG = "PlayTableViewModel"

        const val ARG_SESSION_ID = "sessionId"

        /**
         * Narration excerpt length fed to the response-art prompt — enough
         * scene for the painting, short enough to keep the call cheap.
         */
        private const val RESPONSE_ART_PROMPT_CHARS = 600

        /**
         * Hard cap for one held utterance. MediaRecorder stops at the same
         * duration; this ViewModel-side timer auto-commits if the player
         * keeps holding past it.
         */
        private const val PTT_MAX_UTTERANCE_MS = 45_000L
    }
}