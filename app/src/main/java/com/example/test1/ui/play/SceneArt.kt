package com.example.test1.ui.play

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.test1.ui.AppGraph
import com.example.test1.ui.theme.Gold
import com.example.test1.ui.theme.GoldDeep
import com.example.test1.ui.theme.Slate
import com.example.test1.ui.theme.SlateLight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Art-slot plumbing: maps story-node titles and hero class names onto
 * optional `res/drawable` resources (scene_crossroads_shrine,
 * avatar_sutradhar, avatar_warrior, …) with graceful gradient fallbacks,
 * so the UI lights up slot-by-slot as Gemini-generated assets land.
 */

/** lowercase, strip leading articles, collapse separators → "crossroads_shrine". */
internal fun slugify(raw: String): String {
    var s = raw.lowercase().trim()
    for (prefix in listOf("the ", "a ", "an ")) {
        if (s.startsWith(prefix)) s = s.removePrefix(prefix)
    }
    s = s.map { if (it.isLetterOrDigit()) it else '_' }.joinToString("")
    while (s.contains("__")) s = s.replace("__", "_")
    return s.trim('_')
}

/** Resolve `res/drawable/<name>` if bundled; 0 when the slot is still empty. */
@Composable
internal fun drawableResOrNull(name: String): Int {
    val context = LocalContext.current
    val id = context.resources.getIdentifier(name, "drawable", context.packageName)
    return if (id != 0) id else 0
}

/** Scene art slot: `scene_<slug-of-title>`, null when no drawable is bundled. */
@Composable
internal fun scenePainterOrNull(title: String): Painter? {
    val slug = slugify(title)
    if (slug.isEmpty()) return null
    return drawableResOrNull("scene_$slug").takeIf { it != 0 }?.let { painterResource(it) }
}

/** Avatar art slot: `avatar_<slug-of-class-or-name>`. */
@Composable
internal fun avatarPainterOrNull(name: String): Painter? {
    val slug = slugify(name)
    if (slug.isEmpty()) return null
    return drawableResOrNull("avatar_$slug").takeIf { it != 0 }?.let { painterResource(it) }
}

/** A dim gold-on-slate gradient — the stand-in art for every empty slot. */
private fun slotGradient(dark: Color = Slate, light: Color = SlateLight): Brush = Brush.linearGradient(
    colors = listOf(light, dark, Slate),
)

/**
 * The wide scene banner under the title bar. Three art tiers, best first:
 *  1. the Gemini painting cached on disk for this node (fades in the moment
 *     the worker lands it — [artReady] flips via the ReadyImages flow),
 *  2. a bundled `scene_<slug>` drawable for pre-seeded demo art,
 *  3. the atmospheric parchment-gold gradient with the title etched on it.
 * Never fails, never blocks the table.
 */
@Composable
fun SceneBanner(
    title: String,
    storyId: Long? = null,
    nodeId: Long? = null,
    artReady: Boolean = false,
    modifier: Modifier = Modifier,
    height: Dp = 148.dp,
) {
    val painter = scenePainterOrNull(title)

    // Tier 1: the generated painting, decoded off the main thread only when
    // the node is marked ready. Null art simply keeps the tier below visible.
    var cachedArt by remember(storyId, nodeId, artReady) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(storyId, nodeId, artReady) {
        cachedArt = if (artReady && storyId != null && nodeId != null) {
            withContext(Dispatchers.IO) {
                AppGraph.imageCache.read(storyId, nodeId)?.let { bytes ->
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            }
        } else {
            null
        }
    }
    val artAlpha by animateFloatAsState(
        targetValue = if (cachedArt != null) 1f else 0f,
        animationSpec = tween(durationMillis = 700),
        label = "scene-art-fade",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(18.dp))
            .then(
                if (painter != null || cachedArt != null) Modifier
                else Modifier.background(slotGradient()),
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (cachedArt != null) {
            Image(
                bitmap = cachedArt!!.asImageBitmap(),
                contentDescription = "Generated scene art for $title",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(artAlpha),
            )
        }
        if (painter != null && cachedArt == null) {
            Image(
                painter = painter,
                contentDescription = "Scene art for $title",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // A warm scrim so the title stays readable over bright art.
        if (painter != null || cachedArt != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f)),
                        ),
                    ),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}

/**
 * Circular avatar with three-tier fallback: live bitmap (UI-only selfie) →
 * bundled `avatar_*` drawable → initials on a gold-ringed parchment disc.
 */
@Composable
fun CircularAvatar(
    bitmap: Bitmap?,
    artName: String?,
    initials: String,
    size: Dp = 48.dp,
    ringColor: Color = MaterialTheme.colorScheme.primary,
    contentDescription: String? = null,
) {
    val artRes = artName?.let { drawableResOrNull("avatar_${slugify(it)}") } ?: 0
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .border(1.5.dp, ringColor, CircleShape)
            .background(Slate),
        contentAlignment = Alignment.Center,
    ) {
        when {
            bitmap != null -> Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )

            artRes != 0 -> Image(
                painter = painterResource(artRes),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )

            else -> Text(
                initials.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                style = MaterialTheme.typography.titleMedium,
                color = Gold,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * A small equalizer under the narration: gold bars that breathe while the
 * Sutradhar's clip plays and stand still when the table is silent — the
 * visual half of the "Replay Narration (Tap to hear)" cue.
 */
@Composable
fun WaveformBars(
    active: Boolean,
    modifier: Modifier = Modifier,
    barCount: Int = 5,
) {
    // Deterministic, slightly uneven heights read as a voice waveform.
    val baseHeights = remember(barCount) {
        List(barCount) { i -> (5 + (i * 7) % 10).dp }
    }
    val transition = rememberInfiniteTransition(label = "waveform")
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        repeat(barCount) { i ->
            val scale by transition.animateFloat(
                initialValue = 1f,
                targetValue = if (active) 1.85f else 1f,
                // Staggered durations keep the bars out of phase.
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 360 + i * 110),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "waveform-bar-$i",
            )
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(baseHeights[i] * scale)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (active) Gold else GoldDeep),
            )
        }
    }
}
