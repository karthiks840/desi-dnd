package com.jt.dnd.ui.play

import android.Manifest
import android.os.VibrationEffect
import android.os.VibratorManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jt.dnd.BuildConfig
import com.jt.dnd.R
import com.jt.dnd.ui.AppGraph
import com.jt.dnd.ui.diagnostics.Diagnostics
import com.jt.dnd.ui.model.DiceRollRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.round
import kotlin.random.Random
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAB_CHALLENGE = 0
private const val TAB_STATS = 1
private const val TAB_POWERS = 2
private const val TAB_MAP = 3

/**
 * PTT anti-accidental-touch gate: a player card arms the mic only after
 * this deliberate hold. Releasing earlier cancels silently; the vibration at
 * the 2 s mark is the "recording is live" cue.
 */
private const val HOLD_TO_RECORD_MS = 2_000L

/** Length of the arm vibration — long enough to feel, short enough not to annoy. */
private const val ARM_VIBRATION_MS = 80L

/** Short tick when the dice settle — the moment to feel, not to stare. */
private const val DICE_SETTLE_VIBRATION_MS = 30L

/** Short tick for a phase the table must not be missed by ear alone. */
private const val PHASE_TICK_VIBRATION_MS = 25L

/** How many lines of narration are visible at once (the roll-over window). */
private const val NARRATION_VISIBLE_LINES = 5

/** Milliseconds of the smooth teleprompter roll between two narration lines. */
private const val NARRATION_ROLL_MS = 320

/**
 * Sliver of the next line left visible after a roll — a quiet nudge that
 * more words are coming.
 */
private const val NARRATION_ROLL_PEEK_DP = 8

/**
 * How much the remembered narration dims while the mic is armed or the turn
 * is weighed — present but unmistakably past tense. The dim is purely visual
 * (alpha never affects layout), so the zone keeps its exact height and the
 * player cards never slide out from under a finger that is still holding.
 */
private const val SNAPSHOT_DIM_ALPHA = 0.45f

/**
 * The Play Table — D6's three zones, laid out as ONE globally scrollable
 * page (a long narration or tall panel can never strand a zone off-screen):
 *
 *  TOP     Sutradhar narration + compact English subtitle + dice/hazard card.
 *  MIDDLE  player cards side by side; each card is that player's push-to-talk
 *          (plus a typed-fallback field for silent tables).
 *  BOTTOM  focus panel with horizontal tabs (Challenge | Stats | Powers | Map).
 *
 * No numbered exit menus: ways forward are prose in the Challenge tab, and
 * the hazard rule card appears ONLY when sarvam-prism resolved an exit whose
 * ruleType != NONE (the ViewModel gates this — see [PlayTableViewModel]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayTableScreen(
    modifier: Modifier = Modifier,
    viewModel: PlayTableViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val typedDraft by viewModel.typedDraft.collectAsState()

    val context = LocalContext.current

    var micGranted by remember { mutableStateOf(false) }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> micGranted = granted }
    LaunchedEffect(Unit) {
        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    // One camera target at a time; the captured Bitmap lands in the
    // ViewModel's UI-only avatar map (never the DB). The capture sheet
    // never requests permission itself — CAMERA is asked for here, on the
    // first tap of a portrait; already-granted launches call back at once.
    var cameraTargetPlayerId by remember { mutableStateOf<Long?>(null) }
    var showCameraCapture by remember { mutableStateOf(false) }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            showCameraCapture = true
        } else {
            cameraTargetPlayerId = null
            Toast.makeText(
                context,
                "Camera permission is needed for a selfie avatar",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    // Haptic ticks for the moments the table must not be missed by ear
    // alone: the roll prompt, the verdict (narration), a failure. The 2 s
    // PTT arm keeps its own deliberate buzz (see PlayerCard), so Listening
    // is intentionally not ticked here.
    val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    var lastHapticPhase by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.phase) {
        val key = when (state.phase) {
            is TurnPhase.AwaitingRoll -> "awaiting-roll"
            is TurnPhase.Spoken -> "spoken"
            is TurnPhase.Failed -> "failed"
            else -> null
        }
        val previous = lastHapticPhase
        lastHapticPhase = key ?: previous
        if (key != null && previous != key) {
            vibrator?.vibrate(
                VibrationEffect.createOneShot(PHASE_TICK_VIBRATION_MS, VibrationEffect.DEFAULT_AMPLITUDE),
            )
        }
    }

    // Debug-only drawer over the failure journal (top-bar action toggles it).
    var showDiagnostics by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        state.sessionName.ifBlank { "Play Table" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    // Debug builds only: the failure journal drawer. Release
                    // builds never see this action — Sarvam/Gemini failures
                    // stay silent on the UI by design, but diagnosable.
                    if (BuildConfig.DEBUG) {
                        TextButton(onClick = { showDiagnostics = !showDiagnostics }) {
                            Text("Diagnostics", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 12.dp)
                // Global scroll: one big scrollable page, so a long
                // narration or a tall focus panel can never strand the
                // player cards or the tabs off-screen again.
                .verticalScroll(rememberScrollState()),
        ) {
            // Debug-only failure journal: the swallowed Sarvam/Gemini
            // failures the table never shows, plus both image caches'
            // on-disk footprint.
            if (BuildConfig.DEBUG && showDiagnostics) {
                DiagnosticsPanel(onClose = { showDiagnostics = false })
                Spacer(Modifier.height(8.dp))
            }

            // ------------------------------------------------- TOP zone
            NarrationZone(
                state = state,
                onReplayNarration = viewModel::replayNarration,
                onDiceSettled = viewModel::onDiceSettled,
                modifier = Modifier.fillMaxWidth(),
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            // Session-start blur gate: while the campaign intro is still on
            // its way, everything below the DM narration is blurred behind a
            // dim scrim — the Sutradhar speaks first, and the very first
            // spoken word lifts the gate (PlayTableViewModel.onFirstNarrationWord).
            // A plain wrapper, no weight: the page keeps its single-global-scroll
            // behaviour, and the scrim simply covers the blurred content.
            Box {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (state.awaitingFirstWord) Modifier.blur(22.dp) else Modifier,
                        ),
                ) {
                    // --------------------------------------------- MIDDLE zone
                    // The first turn of a saga deserves a nudge: the hold-to-talk
                    // gate is new here, and the tale is already underway. Raised by
                    // the ViewModel when the first narration is spoken; one tap
                    // lowers it for good (this saga never shows it again).
                    if (state.showFirstTurnBanner) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                            ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "Your first turn — hold a card for 2 s, then speak your deed.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = viewModel::dismissFirstTurnBanner) {
                                    Text("Got it", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(
                        "Push to talk — hold a card for 2 s, then speak your deed · tap a portrait for a selfie",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        state.cards.forEach { card ->
                            PlayerCard(
                                modifier = Modifier.weight(1f),
                                card = card,
                                isActive = card.playerId == state.activePlayerId,
                                busy = state.phase is TurnPhase.Listening ||
                                    state.phase is TurnPhase.Processing,
                                micGranted = micGranted,
                                onPress = { viewModel.startListening(card.playerId) },
                                onRelease = { viewModel.stopListening() },
                                onCancel = { viewModel.cancelListening() },
                                onCamera = {
                                    cameraTargetPlayerId = card.playerId
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                },
                            )
                        }
                    }

                    // Typed fallback: same pipeline, STT hop skipped.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = typedDraft,
                            onValueChange = viewModel::onTypedDraftChange,
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("…or type your deed", style = MaterialTheme.typography.bodySmall) },
                            singleLine = true,
                        )
                        Button(
                            onClick = {
                                val target = state.activePlayerId ?: state.cards.firstOrNull()?.playerId
                                if (target != null) viewModel.submitTypedAction(target)
                            },
                            enabled = typedDraft.isNotBlank() &&
                                state.phase !is TurnPhase.Processing,
                        ) {
                            Text("Send", style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    // --------------------------------------------- BOTTOM zone
                    // No weight: the page scrolls as a whole now, so the panel
                    // simply takes the height its content needs.
                    FocusPanel(state = state, modifier = Modifier.fillMaxWidth())
                }

                if (state.awaitingFirstWord) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.55f))
                            .pointerInput(Unit) {
                                // Swallow taps while the gate is up — the
                                // table below is blurred, not playable yet.
                                detectTapGestures(onTap = {}, onLongPress = {})
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                "The Sutradhar speaks first…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "The rest of the table unlocks when the tale begins.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    // The in-app front-camera capture sheet — opened by tapping a portrait
    // (CAMERA permission already granted; the sheet never asks again).
    if (showCameraCapture) {
        FrontCameraCapture(
            onPhoto = { bitmap ->
                showCameraCapture = false
                val target = cameraTargetPlayerId
                cameraTargetPlayerId = null
                if (target != null) viewModel.setAvatar(target, bitmap)
            },
            onDismiss = {
                showCameraCapture = false
                cameraTargetPlayerId = null
            },
        )
    }
}

// --------------------------------------------------------------- TOP zone

@Composable
private fun NarrationZone(
    state: PlayTableUiState,
    onReplayNarration: (String, Int?) -> Unit,
    onDiceSettled: (List<Int>) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // The wide scene banner — the place the tale stands: a generated
            // painting once it lands on disk, bundled art for demo slots,
            // an atmospheric gradient otherwise.
            SceneBanner(
                title = state.sceneTitle,
                storyId = state.storyId,
                nodeId = state.currentNodeId,
                artReady = state.currentNodeId?.let { state.readyImageIds.contains(it) } == true,
                responseArtKey = state.responseArtKey,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // The Sutradhar speaks from here: his face lives with the
                // table — the mouth moves with the real narration audio,
                // the expression follows the turn. Bigger now, so the
                // little "thinking" spinner perched on his shoulder reads.
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(contentAlignment = Alignment.TopEnd) {
                        DmFace(
                            phase = state.phase,
                            speaking = state.narrationPlayback != null,
                            mouthAmplitude = state.narrationPlayback?.mouthAmplitude ?: 0f,
                            size = 76.dp,
                        )
                        // The DM is thinking / his voice is on its way:
                        // a small loading spinner at the top-right of the
                        // face, raised the moment the turn pipeline starts
                        // and lowered the instant the first word is heard.
                        if (state.dmBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .padding(2.dp)
                                    .size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Text(
                        "Sutradhar",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // The narration itself — what the Sutradhar speaks, with an
                // explicit replay cue and a waveform that breathes with it.
                Card(
                    modifier = Modifier.weight(1f),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        when (val phase = state.phase) {
                            is TurnPhase.Idle -> Text(
                                "The Sutradhar awaits a deed…",
                                style = MaterialTheme.typography.bodyLarge,
                                fontStyle = FontStyle.Italic,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            is TurnPhase.Listening, is TurnPhase.Processing -> {
                                // While the mic is armed or the turn is
                                // weighed, keep the last narration on the
                                // board — dimmed — instead of collapsing: a
                                // shrinking zone would slide the player cards
                                // out from under a finger that is still
                                // holding, and the armed hold would be
                                // cancelled. Same call site (same slot) as
                                // the Spoken branch below, so the crest's
                                // expand/collapse state and the zone's exact
                                // height survive the switch. The very first
                                // turn has nothing to remember yet: the plain
                                // listening row.
                                val snapshot = state.lastSpoken
                                if (snapshot != null) {
                                    SpokenNarration(
                                        spoken = snapshot,
                                        lastRoll = state.lastRoll,
                                        playback = state.narrationPlayback,
                                        onReplayNarration = onReplayNarration,
                                        status = if (phase is TurnPhase.Listening) {
                                            "Listening…"
                                        } else {
                                            "The Sutradhar weighs your words…"
                                        },
                                        modifier = Modifier.alpha(SNAPSHOT_DIM_ALPHA),
                                    )
                                } else {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        Text(
                                            if (phase is TurnPhase.Listening) "Listening…"
                                            else "The Sutradhar weighs your words…",
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                    }
                                }
                            }

                            is TurnPhase.AwaitingRoll -> Text(
                                phase.prompt,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )

                            is TurnPhase.Reprompt -> Text(
                                phase.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.tertiary,
                            )

                            is TurnPhase.Failed -> Text(
                                phase.message + if (phase.fatal) " — check the Sarvam API key." else "",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )

                            is TurnPhase.Spoken -> {
                                SpokenNarration(
                                    spoken = phase,
                                    lastRoll = state.lastRoll,
                                    playback = state.narrationPlayback,
                                    onReplayNarration = onReplayNarration,
                                )
                            }
                        }
                    }
                }
            }

            // The table's own dice, front and centre — live only while a real
            // rule has stopped the turn and a genuine roll is pending. The
            // spoken roll reminder is shown here too; hold the seal and the
            // randomizer tumbles two real dice until they settle.
            (state.phase as? TurnPhase.AwaitingRoll)?.let { roll ->
                DiceWidgetCard(
                    prompt = roll.prompt,
                    targetValue = roll.targetValue,
                    onSettled = onDiceSettled,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // "Echoes of the road": the archive of every narration line the
            // table has heard. Tap a line to replay it. Some lines resonate
            // (✦) — and one easter egg is planted here on purpose.
            if (state.echoes.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                EchoArchive(
                    echoes = state.echoes,
                    onReplay = { echo -> onReplayNarration(echo.text, echo.turnNumber) },
                )
            }
        }
    }
}

/**
 * The narration the Sutradhar has spoken — the five-line viewport, the
 * subtitle, the replay cue, the round's retained roll, and any hazard
 * warning. Drawn by the [TurnPhase.Spoken] branch and — dimmed, with the
 * live status in the replay row — by the Listening/Processing branches from
 * the ViewModel's snapshot, so the zone never collapses its height under a
 * finger that is still holding a card (see [PlayTableUiState.lastSpoken]).
 *
 * @param status non-null while the mic is armed or the turn is weighed: the
 *   replay row carries the live status in place of the replay cue (same row,
 *   same height) and replay is muted so no clip competes with the mic.
 */
@Composable
private fun SpokenNarration(
    spoken: TurnPhase.Spoken,
    lastRoll: DiceRollRecord?,
    playback: NarrationPlaybackUi?,
    onReplayNarration: (String, Int?) -> Unit,
    status: String? = null,
    modifier: Modifier = Modifier,
) {
    // While a clip plays (or an echo replays), the playback text takes over
    // the narration slot with the word being spoken highlighted; otherwise
    // plain narration.
    val narrationLine = playback?.text ?: spoken.narration
    val narrationTurn = playback?.turnNumber ?: spoken.turnNumber
    NarrationText(
        text = narrationLine,
        playback = playback,
        onReplay = { if (status == null) onReplayNarration(it, narrationTurn) },
    )
    if (spoken.subtitle.isNotBlank() && playback?.turnNumber == null) {
        Text(
            spoken.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    // The explicit replay cue: replay icon + label. While the snapshot is
    // dimmed the label carries the live status instead and the icon is
    // disabled — same row, no height change.
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        IconButton(
            onClick = { onReplayNarration(narrationLine, narrationTurn) },
            enabled = status == null,
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_replay),
                contentDescription = "Replay narration",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            status
                ?: playback?.turnNumber?.let { "An echo from turn $it — tap to hear it again" }
                ?: "Replay narration (tap to hear)",
            style = MaterialTheme.typography.labelSmall,
            fontStyle = FontStyle.Italic,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
    // The round's retained roll: the two genuine faces stay readable through
    // the verdict — and the crest toggle collapses/re-opens the card — until
    // the next turn begins.
    lastRoll?.let { roll ->
        RetainedRollCard(
            roll = roll,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    spoken.hazard?.let { hazard ->
        HazardCard(hazard)
    }
}

/**
 * The narration viewport: five lines at a time, never more — a long
 * response can no longer push the table's controls off-screen.
 *
 * While a clip plays, the line being spoken stays in view: the moment the
 * voice crosses into a visual line that has fallen below the fold, the text
 * rolls up smoothly (like a teleprompter), so "five lines at a time" rolls
 * over exactly as each line is finished being read. Tap the text to hear it
 * again — cached audio makes replays free.
 */
@Composable
private fun NarrationText(
    text: String,
    playback: NarrationPlaybackUi?,
    onReplay: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val words = remember(text, playback?.totalMs) {
        if (playback == null || playback.totalMs <= 0) {
            emptyList()
        } else {
            NarrationTimeline.words(text, playback.totalMs.toLong())
        }
    }
    val activeIndex = remember(words, playback?.positionMs) {
        val positionMs = playback?.positionMs
        when {
            words.isEmpty() || positionMs == null -> -1
            else -> NarrationTimeline.activeWordIndex(words, positionMs.toLong())
        }
    }
    // MaterialTheme is a composable call — capture the color before the
    // (non-composable) remember lambda below.
    val highlight = MaterialTheme.colorScheme.primary
    val styled = remember(text, words, activeIndex, highlight) {
        buildAnnotatedString {
            if (activeIndex in words.indices) {
                val word = words[activeIndex]
                append(text.substring(0, word.startChar))
                withStyle(SpanStyle(color = highlight, fontWeight = FontWeight.Bold)) {
                    append(text.substring(word.startChar, word.endChar))
                }
                append(text.substring(word.endChar))
            } else {
                append(text)
            }
        }
    }

    // The viewport is five lines of body text tall, scaled with the system
    // font size (Sp → Dp is just value × fontScale).
    val density = LocalDensity.current
    val bodyStyle = MaterialTheme.typography.bodyLarge
    val lineHeight = (bodyStyle.lineHeight ?: bodyStyle.fontSize * 1.5f).value * density.fontScale
    val viewportHeight = (lineHeight * NARRATION_VISIBLE_LINES).dp
    val viewportHeightPx = with(density) { viewportHeight.toPx() }
    val peekPx = with(density) { NARRATION_ROLL_PEEK_DP.dp.toPx() }

    val scrollState = rememberScrollState()
    val layoutResult = remember { mutableStateOf<TextLayoutResult?>(null) }

    // Every new clip (narration or echo replay) starts from the top. Ending
    // a clip (clipId → null) deliberately keeps the last lines on screen.
    val clipId = playback?.clipId
    LaunchedEffect(clipId) {
        if (clipId != null) scrollState.scrollTo(0)
    }

    // The visual line the voice is currently on (null when silent or when
    // the layout is not known yet).
    val activeLine = remember(words, activeIndex, layoutResult.value) {
        val layout = layoutResult.value ?: return@remember null
        if (activeIndex !in words.indices) return@remember null
        layout.getLineForOffset(words[activeIndex].startChar)
            .takeIf { it in 0 until layout.lineCount }
    }

    // Teleprompter roll: when the spoken line drops below the five-line
    // fold, scroll just far enough to bring it back into view — with a
    // sliver of the next line peeking — smoothly, as the voice moves on.
    LaunchedEffect(activeLine, viewportHeightPx) {
        val layout = layoutResult.value ?: return@LaunchedEffect
        val line = activeLine ?: return@LaunchedEffect
        val fold = scrollState.value + viewportHeightPx
        val lineBottom = layout.getLineBottom(line)
        if (lineBottom > fold) {
            scrollState.animateScrollBy(
                value = lineBottom - fold + peekPx,
                animationSpec = tween(durationMillis = NARRATION_ROLL_MS, easing = FastOutSlowInEasing),
            )
        }
    }

    Text(
        text = styled,
        style = bodyStyle,
        onTextLayout = { layoutResult.value = it },
        modifier = modifier
            .heightIn(max = viewportHeight)
            .clip(MaterialTheme.shapes.small)
            .verticalScroll(scrollState)
            .clickable { onReplay(text) },
    )
}

/**
 * "Echoes of the road" — the collapsible archive of past narration lines.
 * Resonant lines carry a ✦; the secret sigil line (the planted easter egg)
 * gets its own container once turn seven has been spoken.
 */
@Composable
private fun EchoArchive(
    echoes: List<EchoUi>,
    onReplay: (EchoUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val marked = echoes.count { it.resonant || it.secret }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .clickable { expanded = !expanded }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                "Echoes of the road",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                if (expanded) "▾" else "▸",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (marked > 0) {
                Text(
                    "✦ $marked",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
        }
        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 180.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                echoes.forEach { echo ->
                    EchoRow(echo = echo, onReplay = { onReplay(echo) })
                }
            }
        }
    }
}

@Composable
private fun EchoRow(
    echo: EchoUi,
    onReplay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(
                if (echo.secret) {
                    MaterialTheme.colorScheme.tertiaryContainer
                } else {
                    Color.Transparent
                },
            )
            .clickable { onReplay() }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            when {
                echo.secret -> "✦✦"
                echo.resonant -> "✦"
                else -> "·"
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.tertiary,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                echo.text,
                style = MaterialTheme.typography.bodySmall,
                fontStyle = if (echo.secret) FontStyle.Italic else FontStyle.Normal,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (echo.turnNumber != null) {
                Text(
                    "turn ${echo.turnNumber}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * The table's own dice, front and centre: two physical dice that tumble,
 * scatter and settle above a golden d20 crest, with the live total and the
 * challenge's target beneath them. The roll reminder — who rolls what,
 * against which target — is spoken by the narrator and shown here. Hold the
 * seal and the randomizer keeps tumbling; on release the dice coast for
 * 3–4 s before settling on the numbers shown. Every face is a genuine
 * re-roll — the animation only ever converges on the number the randomizer
 * actually produced — and on settle both genuine faces are handed to the
 * ViewModel, which judges exactly those values (it never re-rolls).
 */
@Composable
private fun DiceWidgetCard(
    prompt: String,
    targetValue: Int?,
    onSettled: (List<Int>) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Face values 1–6; 0 means "no roll yet" (faded outline). Saved so a
    // rotation never clears the last result off the table.
    var faceA by rememberSaveable { mutableIntStateOf(0) }
    var faceB by rememberSaveable { mutableIntStateOf(0) }
    var tumbling by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    // Bumped on every press; the roll coroutine below is keyed on it, so a
    // stale coast from an earlier press is cancelled the moment a newer
    // press starts — the guard is structural, no stale freeze is possible.
    var rollId by remember { mutableIntStateOf(0) }

    // Per-die motion: rotation °, scatter offset, landing hop (dp).
    val rotA = remember { mutableFloatStateOf(0f) }
    val rotB = remember { mutableFloatStateOf(0f) }
    val driftA = remember { mutableStateOf(Offset.Zero) }
    val driftB = remember { mutableStateOf(Offset.Zero) }
    val hopA = remember { mutableFloatStateOf(0f) }
    val hopB = remember { mutableFloatStateOf(0f) }

    // The settle tick: a short buzz as the dice land — the one moment the
    // roll is felt as much as seen. minSdk 34 ≥ API 31, always available.
    val vibrator = LocalContext.current.getSystemService(VibratorManager::class.java)?.defaultVibrator

    // The whole roll lives in ONE coroutine keyed on rollId: hold → coast
    // (90 ms face flicker, the locked randomizer cadence) → decelerate →
    // land. A new press cancels this coroutine and starts a fresh one.
    LaunchedEffect(rollId) {
        if (rollId == 0) return@LaunchedEffect

        // Per-roll personality: rest tilts (∓3°, so dice never look
        // stamped) and the spot each die finally settles on.
        val tiltA = Random.nextFloat() * 6f - 3f
        val tiltB = Random.nextFloat() * 6f - 3f
        val restA = Offset(Random.nextFloat() * 4f - 2f, Random.nextFloat() * 4f - 2f)
        val restB = Offset(Random.nextFloat() * 4f - 2f, Random.nextFloat() * 4f - 2f)

        tumbling = true

        // HOLD — slow tumble (~120°/s), tight ±2 dp drift, faces flicker
        // every 90 ms (the locked cadence).
        while (pressed) {
            faceA = Random.nextInt(1, 7)
            faceB = Random.nextInt(1, 7)
            rotA.value += 10.8f
            rotB.value -= 10.8f
            driftA.value = Offset(Random.nextFloat() * 4f - 2f, Random.nextFloat() * 4f - 2f)
            driftB.value = Offset(Random.nextFloat() * 4f - 2f, Random.nextFloat() * 4f - 2f)
            delay(90)
        }

        // COAST — release: full tumble (~360°/s, dice counter-rotate),
        // wide ±6 dp scatter. 2.4–3.4 s so release→settle lands at 3–4 s.
        val coastMs = Random.nextLong(2_400L, 3_401L)
        var coasted = 0L
        while (coasted < coastMs) {
            faceA = Random.nextInt(1, 7)
            faceB = Random.nextInt(1, 7)
            rotA.value += 32.4f
            rotB.value -= 32.4f
            driftA.value = Offset(Random.nextFloat() * 12f - 6f, Random.nextFloat() * 12f - 6f)
            driftB.value = Offset(Random.nextFloat() * 12f - 6f, Random.nextFloat() * 12f - 6f)
            delay(90)
            coasted += 90
        }

        // DECELERATE — last 600 ms: spin eases to rest (cubic ease-out),
        // scatter converges on each die's resting spot, and the face
        // cadence stretches 90→140→200 ms. The final re-roll fires at
        // t=430 ms and holds 170 ms — readable before the dice settle.
        val decelStartA = rotA.value
        val decelStartB = rotB.value
        // Nearest 90° multiple + rest tilt: the die lands flat-ish on the table.
        val settleA = tiltA + 90f * round((decelStartA - tiltA) / 90f)
        val settleB = tiltB + 90f * round((decelStartB - tiltB) / 90f)
        val faceSchedule = intArrayOf(0, 90, 230, 430)
        var faceIndex = 0
        var t = 0
        while (t < 600) {
            val p = t / 600f
            val eased = 1f - (1f - p) * (1f - p) * (1f - p)
            rotA.value = decelStartA + (settleA - decelStartA) * eased
            rotB.value = decelStartB + (settleB - decelStartB) * eased
            driftA.value = Offset(
                driftA.value.x + (restA.x - driftA.value.x) * 0.12f,
                driftA.value.y + (restA.y - driftA.value.y) * 0.12f,
            )
            driftB.value = Offset(
                driftB.value.x + (restB.x - driftB.value.x) * 0.12f,
                driftB.value.y + (restB.y - driftB.value.y) * 0.12f,
            )
            if (faceIndex < faceSchedule.size && t >= faceSchedule[faceIndex]) {
                faceA = Random.nextInt(1, 7)
                faceB = Random.nextInt(1, 7)
                faceIndex++
            }
            delay(30)
            t += 30
        }

        // LAND — one bounce hop; rotation and scatter snap to their rest
        // values, the shadow contracts under the die, then the ring rests.
        rotA.value = settleA
        rotB.value = settleB
        driftA.value = restA
        driftB.value = restB
        val hopCurve = floatArrayOf(-9f, -5f, -1.5f, 1f, 0f)
        for (hop in hopCurve) {
            hopA.value = hop
            hopB.value = hop * 0.7f
            delay(50)
        }
        hopA.value = 0f
        hopB.value = 0f
        tumbling = false
        // The dice have landed on the numbers the randomizer actually
        // produced: hand both genuine faces to the table. The ViewModel
        // judges exactly these values — it never re-rolls.
        vibrator?.vibrate(
            VibrationEffect.createOneShot(DICE_SETTLE_VIBRATION_MS, VibrationEffect.DEFAULT_AMPLITUDE),
        )
        onSettled(listOf(faceA, faceB))
    }

    // A gold ring breathes around the seal while the dice tumble — the
    // widget is live, the table is watching.
    val pulse = rememberInfiniteTransition(label = "dice-pulse")
    val ringScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 420),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dice-ring-scale",
    )

    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_d20),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(34.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        "The Dice of Fate",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        if (tumbling) "Rolling…" else "Hold the seal, release to settle",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val ringColor = MaterialTheme.colorScheme.primary
                Box(contentAlignment = Alignment.Center) {
                    Canvas(modifier = Modifier.size(76.dp)) {
                        drawCircle(
                            color = ringColor.copy(
                                alpha = if (tumbling) 0.6f else 0.2f,
                            ),
                            radius = size.minDimension / 2f * ringScale,
                            style = Stroke(width = 2.dp.toPx()),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(
                                if (tumbling) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer
                                },
                            )
                            .border(
                                width = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                                shape = CircleShape,
                            )
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onPress = {
                                        // Bump rollId: cancels any in-flight roll
                                        // (the coroutine keyed on it dies) and
                                        // starts a fresh one. The coroutine owns
                                        // the 3–4 s coast and the settle.
                                        rollId += 1
                                        pressed = true
                                        tryAwaitRelease()
                                        pressed = false
                                        true
                                    },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (tumbling) "ROLLING" else "HOLD TO\nROLL",
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (tumbling) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            },
                        )
                    }
                }
            }

            // The roll reminder — spoken by the narrator and shown here:
            // who rolls what, against which target.
            Text(
                prompt,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )

            // The dice stage: two physical dice with room to scatter and
            // hop above their contact shadows.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    TumbleDie(
                        face = faceA,
                        rotation = rotA.value,
                        drift = driftA.value,
                        hop = hopA.value,
                    )
                    TumbleDie(
                        face = faceB,
                        rotation = rotB.value,
                        drift = driftB.value,
                        hop = hopB.value,
                    )
                }
            }

            // The result line: live total in gold, target chip on the right.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    if (faceA == 0 || faceB == 0) {
                        "—"
                    } else {
                        "$faceA + $faceB = ${faceA + faceB}"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (targetValue != null) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                ) {
                    Text(
                        targetValue?.let { "Target $it" } ?: "Target —",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (targetValue != null) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

/** Classic d6 pip layouts as fractions of the face (x, y). */
private val DICE_PIPS: Map<Int, List<Pair<Float, Float>>> = mapOf(
    1 to listOf(0.5f to 0.5f),
    2 to listOf(0.3f to 0.3f, 0.7f to 0.7f),
    3 to listOf(0.3f to 0.3f, 0.5f to 0.5f, 0.7f to 0.7f),
    4 to listOf(0.3f to 0.3f, 0.7f to 0.3f, 0.3f to 0.7f, 0.7f to 0.7f),
    5 to listOf(0.3f to 0.3f, 0.7f to 0.3f, 0.5f to 0.5f, 0.3f to 0.7f, 0.7f to 0.7f),
    6 to listOf(
        0.32f to 0.24f, 0.68f to 0.24f,
        0.32f to 0.5f, 0.68f to 0.5f,
        0.32f to 0.76f, 0.68f to 0.76f,
    ),
)

/**
 * One physical die: a charcoal rounded square with gold pips, rotated and
 * scattered by the roll coroutine, above a contact shadow that contracts as
 * the die hops. face == 0 draws a faded outline — no roll yet.
 */
@Composable
private fun TumbleDie(
    face: Int,
    rotation: Float,
    drift: Offset,
    hop: Float,
    modifier: Modifier = Modifier,
) {
    val faceColor = MaterialTheme.colorScheme.surface
    val pipColor = MaterialTheme.colorScheme.primary
    val borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)

    Box(
        modifier = modifier.size(72.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Contact shadow — stays on the table, contracts and fades as the
        // die lifts on its landing hop.
        Canvas(modifier = Modifier.fillMaxSize()) {
            val lift = (-hop / 9f).coerceIn(0f, 1f)
            val shadowWidth = size.width * (0.5f - 0.08f * lift)
            val shadowHeight = size.width * 0.11f
            drawOval(
                color = Color.Black.copy(alpha = 0.3f * (1f - 0.45f * lift)),
                topLeft = Offset(
                    (size.width - shadowWidth) / 2f,
                    size.height - shadowHeight - 1.dp.toPx(),
                ),
                size = Size(shadowWidth, shadowHeight),
            )
        }
        // The die itself — rotation, scatter and hop in one graphics layer.
        Box(
            modifier = Modifier
                .size(56.dp)
                .graphicsLayer {
                    rotationZ = rotation
                    translationX = drift.x.dp.toPx()
                    translationY = (drift.y + hop).dp.toPx()
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val stroke = 1.5.dp.toPx()
                val corner = 10.dp.toPx()
                val radius = CornerRadius(corner)
                val idle = face == 0
                val alpha = if (idle) 0.25f else 1f
                drawRoundRect(
                    color = faceColor.copy(alpha = alpha),
                    cornerRadius = radius,
                    size = Size(w, h),
                )
                drawRoundRect(
                    color = borderColor.copy(alpha = alpha),
                    topLeft = Offset(stroke / 2f, stroke / 2f),
                    size = Size(w - stroke, h - stroke),
                    cornerRadius = CornerRadius(corner - stroke / 2f),
                    style = Stroke(width = stroke),
                )
                if (!idle) {
                    val pipRadius = w * 0.085f
                    DICE_PIPS[face].orEmpty().forEach { (fx, fy) ->
                        drawCircle(
                            color = pipColor.copy(alpha = alpha),
                            radius = pipRadius,
                            center = Offset(fx * w, fy * h),
                        )
                    }
                }
            }
        }
    }
}

/**
 * The round's retained roll — the dice block that survives the verdict.
 * Two static physical dice (the genuine faces exactly as they settled —
 * the dice honesty rule holds for the record too: nothing re-rolls here),
 * the check line beneath them, and a crest toggle that collapses the card
 * down to its one-line summary and back. Keyed on the challenge id, so a
 * fresh roll always arrives expanded.
 */
@Composable
private fun RetainedRollCard(
    roll: DiceRollRecord,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable(roll.challengeId) { mutableStateOf(true) }
    val (faceA, faceB) = roll.faces
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                shape = RoundedCornerShape(10.dp),
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_d20),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                "${roll.statLabel} check vs ${roll.targetValue}",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = { expanded = !expanded },
                modifier = Modifier.size(32.dp),
            ) {
                Text(
                    if (expanded) "▾" else "▸",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (expanded) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // The settled faces, at rest — no tumble state, no re-roll.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TumbleDie(
                        face = faceA,
                        rotation = 0f,
                        drift = Offset.Zero,
                        hop = 0f,
                    )
                    TumbleDie(
                        face = faceB,
                        rotation = 0f,
                        drift = Offset.Zero,
                        hop = 0f,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "$faceA + $faceB = ${faceA + faceB}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        "+ ${roll.statLabel} ${roll.statValue} = ${roll.total}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        "vs target ${roll.targetValue}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun HazardCard(hazard: HazardUi) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                hazard.label,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            if (hazard.description.isNotBlank()) {
                Text(
                    hazard.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            val details = buildString {
                append(hazard.ruleTypeName.replaceFirstChar { it.uppercase() })
                hazard.statUsed?.let { append(" · $it check") }
                hazard.targetValue?.let { append(" · target $it") }
                if (hazard.attemptsRequired > 1) append(" · ${hazard.attemptsRequired} attempts")
            }
            Text(
                details,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}

// ----------------------------------------------------------- MIDDLE zone

@Composable
private fun PlayerCard(
    modifier: Modifier = Modifier,
    card: PlayerCardUi,
    isActive: Boolean,
    busy: Boolean,
    micGranted: Boolean,
    onPress: () -> Unit,
    onRelease: () -> Unit,
    onCancel: () -> Unit,
    onCamera: () -> Unit,
) {
    val canSpeak = card.isAlive && !busy
    // The press itself flips the phase to Listening (then Processing), which
    // flips busy — but only after the 2 s arm hold (see HOLD_TO_RECORD_MS);
    // an early release never reaches the ViewModel. Detaching this card's
    // pointerInput while a press is in flight would cancel the suspended
    // tryAwaitRelease() so onRelease() never fires — the recording would run
    // forever. The modifier therefore stays attached to every living card and
    // the *start* of a press is gated on this live value instead.
    val currentCanSpeak by rememberUpdatedState(canSpeak)
    // LocalHapticFeedback's LongPress maps to a system-managed haptic that
    // some devices (MIUI included) render too subtly to notice. Drive the
    // vibrator directly with an explicit one-shot effect so the "recording
    // is live" cue is unambiguous. minSdk 34 ≥ API 31, so VibratorManager
    // is always available.
    val vibrator = LocalContext.current.getSystemService(VibratorManager::class.java)?.defaultVibrator

    // The hold-progress sweep: a gold ring climbs around the avatar as the
    // deliberate 2 s press matures into an armed mic — the visual half of
    // the anti-accidental-touch gate.
    var holding by remember { mutableStateOf(false) }
    val holdProgress by animateFloatAsState(
        targetValue = if (holding) 1f else 0f,
        animationSpec = tween(durationMillis = HOLD_TO_RECORD_MS.toInt()),
        label = "hold-progress",
    )

    val container = if (isActive) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }

    Card(
        modifier = modifier
            .then(
                if (card.isAlive) {
                    Modifier.pointerInput(card.playerId, micGranted) {
                        detectTapGestures(
                            onPress = {
                                holding = true
                                try {
                                    if (micGranted && currentCanSpeak) {
                                        // Anti-accidental-touch gate: the mic arms
                                        // only after a deliberate 2 s hold. A
                                        // release before that cancels silently;
                                        // the vibration at the 2 s mark tells the
                                        // player recording is live. PointerInputScope
                                        // is no longer a CoroutineScope, so the
                                        // watchdog runs in an explicit coroutineScope;
                                        // onPress is suspend, tryAwaitRelease still
                                        // resolves on the outer AwaitRelease receiver.
                                        // The watchdog is cancelled and joined before
                                        // the outcome is dispatched, so `armed` never
                                        // races the commit.
                                        var armed = false
                                        var releasedInBounds = false
                                        coroutineScope {
                                            val armJob = launch {
                                                delay(HOLD_TO_RECORD_MS)
                                                armed = true
                                                vibrator?.vibrate(
                                                    VibrationEffect.createOneShot(
                                                        ARM_VIBRATION_MS,
                                                        VibrationEffect.DEFAULT_AMPLITUDE,
                                                    ),
                                                )
                                                onPress()
                                            }
                                            // Released inside the card → commit the
                                            // turn; dragged away/cancelled → abandon.
                                            releasedInBounds = tryAwaitRelease()
                                            armJob.cancel()
                                            armJob.join()
                                        }
                                        if (armed) {
                                            if (releasedInBounds) onRelease() else onCancel()
                                        }
                                    }
                                } finally {
                                    holding = false
                                }
                                false
                            },
                        )
                    }
                } else {
                    Modifier
                },
            )
            .border(
                width = if (isActive) 2.dp else 0.dp,
                color = if (isActive) MaterialTheme.colorScheme.primary else Color.Transparent,
                shape = MaterialTheme.shapes.medium,
            )
            // The active speaker glows: a gold shadow around the card.
            .then(
                if (isActive) {
                    Modifier.shadow(
                        elevation = 10.dp,
                        shape = MaterialTheme.shapes.medium,
                        ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                        spotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                    )
                } else {
                    Modifier
                },
            ),
        colors = CardDefaults.cardColors(containerColor = container),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            AvatarBadge(
                card = card,
                onCamera = onCamera,
                holdProgress = holdProgress,
            )
            Text(
                card.displayName,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${card.heroName} · ${card.className}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (card.isAlive) {
                Text(
                    "HP ${card.hp}/${card.maxHp} · karma ${card.karma}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                // A styled chip instead of a skull emoji — the table knows.
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        "FALLEN",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun AvatarBadge(
    card: PlayerCardUi,
    onCamera: () -> Unit,
    holdProgress: Float,
) {
    // Quick tap on the photo opens the front-camera capture sheet. The
    // gesture cannot fight the card's 2 s hold-to-talk gate: this detector
    // consumes the down in the Main pass (child → parent), so the card's
    // awaitFirstDown(requireUnconsumed) simply skips it — a tap never arms
    // the mic, and a hold on the card (outside the photo) still does.
    val latestOnCamera by rememberUpdatedState(onCamera)
    val tapLabel = "${card.displayName}'s photo — tap to take a selfie or change it"

    Box(modifier = Modifier.size(54.dp), contentAlignment = Alignment.Center) {
        // The hold-progress ring: gold sweeps around the avatar across the
        // 2 s arm window, then falls away the moment the press ends.
        if (holdProgress > 0f) {
            val ringColor = MaterialTheme.colorScheme.primary
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawArc(
                    color = ringColor,
                    startAngle = -90f,
                    sweepAngle = 360f * holdProgress,
                    useCenter = false,
                    topLeft = Offset(2.dp.toPx(), 2.dp.toPx()),
                    size = Size(size.width - 4.dp.toPx(), size.height - 4.dp.toPx()),
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription = tapLabel
                    // semantics onClick reports whether it consumed the
                    // action; the tap detector below is the real gesture.
                    onClick(label = "Take a selfie avatar") { latestOnCamera(); true }
                }
                .pointerInput(card.playerId) {
                    detectTapGestures(onTap = { latestOnCamera() })
                },
            // Centered like the ring above — otherwise the 42 dp avatar
            // sits at this 54 dp box's TopStart corner and the hold ring
            // sweeps around empty space instead of around the face.
            contentAlignment = Alignment.Center,
        ) {
            CircularAvatar(
                bitmap = card.avatar,
                artName = card.className,
                initials = card.heroName.firstOrNull()?.toString()
                    ?: card.displayName.firstOrNull()?.toString()
                    ?: "?",
                size = 42.dp,
                // The tap Box above carries the description + action; the
                // image itself stays decorative so TalkBack reads it once.
                contentDescription = null,
            )
        }
        // The pencil badge: the quiet hint that the portrait is editable —
        // tap it (or the photo) to take a selfie. Drawn last so it sits on
        // the avatar's bottom-right corner, over the hold ring's sweep; it
        // carries no pointer input, so taps fall through to the photo's
        // tap detector beneath.
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(18.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_edit),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(11.dp),
            )
        }
    }
}

// ----------------------------------------------------------- BOTTOM zone

@Composable
private fun FocusPanel(
    state: PlayTableUiState,
    modifier: Modifier = Modifier,
) {
    var tab by remember { mutableIntStateOf(TAB_CHALLENGE) }

    Column(modifier = modifier) {
        ScrollableTabRow(
            selectedTabIndex = tab,
            edgePadding = 0.dp,
        ) {
            Tab(selected = tab == TAB_CHALLENGE, onClick = { tab = TAB_CHALLENGE }) {
                Text("Challenge", modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
            }
            Tab(selected = tab == TAB_STATS, onClick = { tab = TAB_STATS }) {
                Text("Stats", modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
            }
            Tab(selected = tab == TAB_POWERS, onClick = { tab = TAB_POWERS }) {
                Text("Powers", modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
            }
            Tab(selected = tab == TAB_MAP, onClick = { tab = TAB_MAP }) {
                Text("Map", modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
            }
        }

        Box(modifier = Modifier.fillMaxWidth()) {
            when (tab) {
                TAB_CHALLENGE -> ChallengeTab(state)
                TAB_STATS -> StatsTab(state)
                TAB_POWERS -> PowersTab(state)
                TAB_MAP -> MapTab(state)
            }
        }
    }
}

@Composable
private fun ChallengeTab(state: PlayTableUiState) {
    // Plain Column (no internal scroll): the page scrolls as a whole now.
    // Exits stay diegetic — they live in the narration, not in a numbered
    // menu. This tab is the room summary plus the current hazard, if any.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (state.sceneTitle.isNotBlank()) {
            Text(
                state.sceneTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (state.sceneDescription.isNotBlank()) {
            Text(
                state.sceneDescription,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val hazard = (state.phase as? TurnPhase.Spoken)?.hazard
        if (hazard != null) {
            HazardCard(hazard)
        } else {
            Text(
                "Speak what you do — the tale will answer.",
                style = MaterialTheme.typography.bodySmall,
                fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StatsTab(state: PlayTableUiState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.cards.forEach { card ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        "${card.heroName} (${card.displayName})",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        "HP ${card.hp}/${card.maxHp}   karma ${card.karma}   " +
                            "strength ${card.strength}   wisdom ${card.wisdom}   " +
                            "charisma ${card.charisma}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun PowersTab(state: PlayTableUiState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.cards.forEach { card ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        "${card.abilityName.ifBlank { "Signature ability" }} · ${card.displayName}",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (card.abilityDescription.isNotBlank()) {
                        Text(
                            card.abilityDescription,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        "Uses left this session: ${card.abilityUsesLeft}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun MapTab(state: PlayTableUiState) {
    // The map as a drawn artifact: aged parchment, curved dashed trails,
    // a pulsing pin on the current scene, inked checks on walked ground,
    // fogged locks over the uncharted.
    VisualMap(
        nodes = state.mapNodes,
        pathways = state.pathways,
        hazardLabel = (state.phase as? TurnPhase.Spoken)?.hazard?.label,
        storyId = state.storyId,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    )
}

/**
 * Debug-only failure journal drawer. Lists every swallowed Sarvam/Gemini
 * failure the table never shows on the UI, plus both image caches'
 * on-disk footprint. Nothing here ships in release builds — the top-bar
 * action that opens it is gated on [BuildConfig.DEBUG].
 */
@Composable
private fun DiagnosticsPanel(onClose: () -> Unit) {
    val entries by Diagnostics.entries.collectAsState()
    val timeFormat = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    var storyCacheStats by remember { mutableStateOf<Pair<Int, Long>?>(null) }
    var responseCacheStats by remember { mutableStateOf<Pair<Int, Long>?>(null) }

    // Cache stats live on disk (IO); refresh whenever the journal grows so
    // a freshly recorded failure is always seen next to a fresh footprint.
    LaunchedEffect(entries.size) {
        storyCacheStats = AppGraph.imageCache.diskStats()
        responseCacheStats = AppGraph.responseImageCache.diskStats()
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Diagnostics",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    Diagnostics.clear()
                    storyCacheStats = null
                    responseCacheStats = null
                }) {
                    Text("Clear")
                }
                TextButton(onClick = onClose) {
                    Text("Close")
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Story art cache: ${formatCacheStats(storyCacheStats)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Response art cache: ${formatCacheStats(responseCacheStats)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            if (entries.isEmpty()) {
                Text(
                    "No failures recorded — the table is healthy.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    entries.forEach { entry ->
                        Text(
                            "${timeFormat.format(Date(entry.timestampMs))}  " +
                                "[${entry.source}] ${entry.message}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** Human-readable cache footprint for the drawer's stat lines. */
private fun formatCacheStats(stats: Pair<Int, Long>?): String {
    if (stats == null) return "reading…"
    val (count, bytes) = stats
    val kb = bytes / 1024
    return if (kb >= 1024) {
        "$count files · ${kb / 1024} MB"
    } else {
        "$count files · ${kb} KB"
    }
}