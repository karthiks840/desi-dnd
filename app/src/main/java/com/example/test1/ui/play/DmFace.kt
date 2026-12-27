package com.example.test1.ui.play

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.test1.ui.theme.Gold
import com.example.test1.ui.theme.GoldBright
import com.example.test1.ui.theme.GoldContainer
import com.example.test1.ui.theme.GoldDeep
import com.example.test1.ui.theme.GoldGlow
import com.example.test1.ui.theme.Ink
import com.example.test1.ui.theme.MoonBlueText
import com.example.test1.ui.theme.Parchment
import com.example.test1.ui.theme.ParchmentDark
import com.example.test1.ui.theme.Slate
import com.example.test1.ui.theme.SlateLight
import kotlinx.coroutines.delay
import kotlin.math.sin
import kotlin.random.Random

/**
 * The Sutradhar's current expression, derived from the turn lifecycle by
 * [dmFaceState]. The face never decides anything on its own — it only
 * renders what the table already knows.
 */
enum class DmFaceState {
    /** The table waits: a gentle smile, an occasional blink. */
    Idle,

    /** The mic is armed: eyes widened, a gold ring breathing. */
    Listening,

    /** The dice are weighed / the roll awaits: gaze adrift, thought dots. */
    Thinking,

    /** The voice is out: the mouth moves with the real audio. */
    Speaking,

    /** A reprompt or a failure: worried brows, a frown. */
    Concerned,
}

/**
 * Which face the turn phase earns. While the voice is actually speaking
 * ([speaking] — a narration clip sits on the playhead), the face talks
 * regardless of the phase that spawned it: a roll prompt is spoken just
 * as much as the final narration. A worried face wins even over talking —
 * a reprompt or failure keeps its expression while the voice is out
 * (the amplitude still drives the mouth; only the brows stay furrowed).
 */
internal fun dmFaceState(phase: TurnPhase, speaking: Boolean): DmFaceState = when {
    phase is TurnPhase.Reprompt || phase is TurnPhase.Failed -> DmFaceState.Concerned
    speaking -> DmFaceState.Speaking
    phase is TurnPhase.Listening -> DmFaceState.Listening
    phase is TurnPhase.Processing || phase is TurnPhase.AwaitingRoll -> DmFaceState.Thinking
    else -> DmFaceState.Idle
}

/**
 * Mouth-opening target (0..1) for one RMS sample: a gain that lifts the
 * quiet hush of speech into a visible range, a floor that keeps true
 * silence shut, then a clamp. Tuned against bulbul's output (RMS ≈ 0.05–0.3).
 */
internal fun mouthTargetFor(amplitude: Float): Float =
    ((amplitude * MOUTH_GAIN) - MOUTH_FLOOR).coerceIn(0f, 1f)

private const val MOUTH_GAIN = 3.2f
private const val MOUTH_FLOOR = 0.10f

/** Fast attack, gentle release — the mouth snaps on a syllable, settles slow. */
private const val MOUTH_RELEASE_MS = 160

/** Hysteresis band so a hovering mouth never flickers between shapes. */
private const val MOUTH_WIDE_ON = 0.12f
private const val MOUTH_WIDE_OFF = 0.07f

/** How long one mood transition takes, in milliseconds. */
private const val MOOD_TRANSITION_MS = 280

/**
 * The Sutradhar: a small gold-storyteller face drawn in Compose, alive
 * with the table. The mouth opens with the real narration audio
 * ([mouthAmplitude] is the clip's RMS at the playhead — see
 * WavAudioPlayer.buildMouthEnvelope), the eyes blink on their own cycle,
 * and the expression follows [phase] through [dmFaceState].
 *
 * Pure rendering of data already in memory — it can never block a turn.
 */
@Composable
fun DmFace(
    phase: TurnPhase,
    speaking: Boolean,
    mouthAmplitude: Float,
    modifier: Modifier = Modifier,
    size: Dp = 60.dp,
    contentDescription: String = "The Sutradhar — the narrator of this tale",
) {
    val mood = dmFaceState(phase, speaking)

    // Inside the semantics lambda the parameter name shadows the receiver's
    // `contentDescription` property (captured names win over implicit-receiver
    // members), so the setter is `this.`-qualified and reads this alias.
    val faceDescription = contentDescription

    // --- mood targets: every parameter glides between expressions ---
    val eyeWide by animateFloatAsState(
        targetValue = when (mood) {
            DmFaceState.Listening -> 1.14f
            DmFaceState.Thinking -> 0.94f
            DmFaceState.Concerned -> 0.90f
            else -> 1f
        },
        animationSpec = tween(MOOD_TRANSITION_MS),
        label = "dmEyeWide",
    )
    val gazeX by animateFloatAsState(
        targetValue = if (mood == DmFaceState.Thinking) 2.5f else 0f,
        animationSpec = tween(MOOD_TRANSITION_MS),
        label = "dmGazeX",
    )
    val gazeY by animateFloatAsState(
        targetValue = when (mood) {
            DmFaceState.Thinking -> -2.5f  // adrift, up and to the side
            DmFaceState.Listening -> 1.2f  // dipped toward the mic
            DmFaceState.Concerned -> 0.5f
            else -> 0f
        },
        animationSpec = tween(MOOD_TRANSITION_MS),
        label = "dmGazeY",
    )
    val browRaiseL by animateFloatAsState(
        targetValue = when (mood) {
            DmFaceState.Listening -> -2.5f
            DmFaceState.Thinking -> -3.5f  // one brow raised, one lowered
            DmFaceState.Concerned -> 1.5f
            else -> 0f
        },
        animationSpec = tween(MOOD_TRANSITION_MS),
        label = "dmBrowRaiseL",
    )
    val browRaiseR by animateFloatAsState(
        targetValue = when (mood) {
            DmFaceState.Listening -> -2.5f
            DmFaceState.Thinking -> 1.5f
            DmFaceState.Concerned -> 1.5f
            else -> 0f
        },
        animationSpec = tween(MOOD_TRANSITION_MS),
        label = "dmBrowRaiseR",
    )
    val browTilt by animateFloatAsState(
        targetValue = when (mood) {
            DmFaceState.Idle -> 5f     // relaxed, outer ends lifted
            DmFaceState.Thinking -> 4f // skeptical inner dip on the left
            DmFaceState.Concerned -> 10f
            else -> 1f
        },
        animationSpec = tween(MOOD_TRANSITION_MS),
        label = "dmBrowTilt",
    )
    val headTilt by animateFloatAsState(
        targetValue = when (mood) {
            DmFaceState.Listening -> 4f  // leaning toward the table
            DmFaceState.Thinking -> -4f
            DmFaceState.Concerned -> -7f
            else -> 0f
        },
        animationSpec = tween(MOOD_TRANSITION_MS),
        label = "dmHeadTilt",
    )
    val mouthCurve by animateFloatAsState(
        targetValue = when (mood) {
            DmFaceState.Idle -> 0.55f
            DmFaceState.Listening -> 0.35f
            DmFaceState.Thinking -> 0.15f
            DmFaceState.Concerned -> -0.65f
            DmFaceState.Speaking -> 0.08f // shape comes from the audio
        },
        animationSpec = tween(MOOD_TRANSITION_MS),
        label = "dmMouthCurve",
    )

    // --- the mouth: fast attack, slow release, hysteresis on the shape ---
    val mouthOpen = remember { Animatable(0f) }
    var mouthWide by remember { mutableStateOf(false) }
    LaunchedEffect(mouthAmplitude) {
        val target = mouthTargetFor(mouthAmplitude)
        mouthWide = when {
            mouthOpen.value > MOUTH_WIDE_ON || target > MOUTH_WIDE_ON -> true
            mouthOpen.value < MOUTH_WIDE_OFF || target < MOUTH_WIDE_OFF -> false
            else -> mouthWide
        }
        if (target > mouthOpen.value) {
            mouthOpen.snapTo(target) // attack: instant, like a real jaw
        } else {
            mouthOpen.animateTo(target, tween(MOUTH_RELEASE_MS)) // release: gentle
        }
    }

    // --- an unscripted blink cycle: the face is never a statue ---
    val lid = remember { Animatable(0f) } // 0 open … 1 shut
    LaunchedEffect(Unit) {
        while (true) {
            delay(Random.nextLong(2400, 5600))
            lid.animateTo(1f, tween(80))
            lid.animateTo(0f, tween(140))
        }
    }

    // --- ambient pulses: the listening ring, the thought dots ---
    val pulse = rememberInfiniteTransition(label = "dmPulse")
    val ringAlpha by pulse.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(tween(950), RepeatMode.Reverse),
        label = "dmRingAlpha",
    )
    val dotPulse by pulse.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Restart),
        label = "dmDotPulse",
    )

    Canvas(
        modifier = modifier
            .size(size)
            .semantics { this.contentDescription = faceDescription },
    ) {
        val d = this.size.minDimension
        // Pivot at the origin: the design space is top-left based (0..100),
        // so scaling around the canvas centre would shove the whole face
        // up-left and let the edge clip it. The origin pivot fits it edge
        // to edge, full face inside the frame.
        scale(d / 100f, d / 100f, pivot = Offset.Zero) { // design space: 100 × 100 units

            // Backdrop: cool slate with a faint warm breath behind the head.
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(SlateLight, Slate),
                    center = Offset(50f, 40f),
                    radius = 62f,
                ),
                radius = 50f,
                center = Offset(50f, 50f),
            )

            // Shoulders in a deep-olive robe — the sage sits at the table too.
            // The robe runs past the frame, so it fades out toward the bottom
            // edge instead of ending in a hard cut.
            drawOval(
                brush = Brush.verticalGradient(
                    colors = listOf(GoldContainer, GoldContainer.copy(alpha = 0f)),
                    startY = 86f,
                    endY = 100f,
                ),
                topLeft = Offset(14f, 82f),
                size = Size(72f, 48f),
            )

            rotate(headTilt, pivot = Offset(50f, 82f)) {
                // Ears first: the head overlaps their inner halves.
                for (earX in listOf(18f, 82f)) {
                    drawCircle(color = Gold, radius = 4.5f, center = Offset(earX, 53f))
                    drawCircle(
                        color = GoldDeep,
                        radius = 4.5f,
                        center = Offset(earX, 53f),
                        style = DrawStroke(1f),
                    )
                }

                // The head: a warm gold disc — the storyteller's own light.
                drawCircle(
                    brush = Brush.verticalGradient(listOf(GoldBright, Gold)),
                    radius = 30f,
                    center = Offset(50f, 53f),
                )
                drawCircle(
                    color = GoldDeep,
                    radius = 30f,
                    center = Offset(50f, 53f),
                    style = DrawStroke(1.5f),
                )

                // A subtle nose between the eyes and the beard.
                drawLine(
                    color = GoldDeep.copy(alpha = 0.85f),
                    start = Offset(50f, 47f),
                    end = Offset(49f, 54f),
                    strokeWidth = 2.4f,
                    cap = StrokeCap.Round,
                )

                // The beard: a warm-white cascade over the lower face,
                // clipped to the head so the silhouette stays round.
                val headPath = Path().apply {
                    addOval(
                        androidx.compose.ui.geometry.Rect(20f, 23f, 80f, 83f),
                    )
                }
                clipPath(headPath) {
                    drawCircle(color = Parchment, radius = 25f, center = Offset(50f, 78f))
                }

                // The moustache: two swept ovals over the beard.
                drawOval(
                    color = ParchmentDark,
                    topLeft = Offset(35.5f, 60f),
                    size = Size(15f, 7.6f),
                )
                drawOval(
                    color = ParchmentDark,
                    topLeft = Offset(49.5f, 60f),
                    size = Size(15f, 7.6f),
                )

                // Brows: rounded strokes that carry the mood. The tilt lifts
                // each outer end (relief); with the inner ends sinking it
                // draws the worried arch of a failed turn.
                val browY = 35f
                drawLine(
                    color = Ink,
                    start = Offset(29f, browY + browRaiseL - browTilt * 0.6f),
                    end = Offset(44f, browY + browRaiseL),
                    strokeWidth = 3f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Ink,
                    start = Offset(56f, browY + browRaiseR),
                    end = Offset(71f, browY + browRaiseR - browTilt * 0.6f),
                    strokeWidth = 3f,
                    cap = StrokeCap.Round,
                )

                // Eyes: charcoal ovals with a glint of parchment light.
                val eyeRy = 4.8f * eyeWide * (1f - lid.value * 0.92f)
                for (eyeX in listOf(38f, 62f)) {
                    drawOval(
                        color = Ink,
                        topLeft = Offset(eyeX - 4.8f + gazeX, 45f - eyeRy + gazeY),
                        size = Size(9.6f, eyeRy * 2f),
                    )
                    if (lid.value < 0.5f) {
                        drawCircle(
                            color = Parchment.copy(alpha = 0.85f),
                            radius = 1.4f,
                            center = Offset(eyeX - 1.4f + gazeX, 45f - 1.4f + gazeY),
                        )
                    }
                }

                // The mouth: an arc at rest, an ellipse while the voice runs.
                // The upper lip stays pinned; the jaw drops with the amplitude.
                if (mouthWide) {
                    val open = mouthOpen.value
                    val halfW = 5.5f + open * 3f
                    val halfH = 1.0f + open * 6f
                    drawOval(
                        color = Ink,
                        topLeft = Offset(50f - halfW, 67.5f),
                        size = Size(halfW * 2f, halfH * 2f),
                    )
                } else {
                    val curve = mouthCurve
                    val mouthPath = Path().apply {
                        moveTo(41f, 68f)
                        quadraticBezierTo(50f, 68f + curve * 9f, 59f, 68f)
                    }
                    drawPath(
                        path = mouthPath,
                        color = Ink,
                        style = DrawStroke(3f, cap = StrokeCap.Round),
                    )
                }
            }

            // The listening ring: gold, breathing — the same pulse the
            // players' hold-to-talk ring wears.
            if (mood == DmFaceState.Listening) {
                drawCircle(
                    color = GoldGlow.copy(alpha = ringAlpha * 0.45f),
                    radius = 45.5f,
                    center = Offset(50f, 50f),
                    style = DrawStroke(7f),
                )
                drawCircle(
                    color = Gold.copy(alpha = ringAlpha),
                    radius = 45.5f,
                    center = Offset(50f, 50f),
                    style = DrawStroke(3f),
                )
            }

            // Thought dots: three moon-blue beads rising over the crown.
            if (mood == DmFaceState.Thinking) {
                val dots = listOf(
                    Triple(42f, 12f, 2.2f),
                    Triple(50f, 8f, 2.8f),
                    Triple(58f, 12f, 2.2f),
                )
                dots.forEachIndexed { i, (x, y, r) ->
                    val wave = (sin((dotPulse + i / 3f) * 2.0 * Math.PI).toFloat() + 1f) / 2f
                    drawCircle(
                        color = MoonBlueText.copy(alpha = 0.3f + 0.7f * wave),
                        radius = r,
                        center = Offset(x, y),
                    )
                }
            }
        }
    }
}