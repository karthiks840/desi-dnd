package com.example.test1.ui.play

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import com.example.test1.data.local.entity.Pathway
import com.example.test1.ui.AppGraph
import com.example.test1.ui.theme.Gold
import com.example.test1.ui.theme.HazardAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.random.Random

// The map reads as a physical artifact dropped on the table: aged parchment
// under ink-brown trails and antique gold.
private val ParchmentTop = Color(0xFFE8D9B5)
private val ParchmentMid = Color(0xFFDCC99B)
private val ParchmentBottom = Color(0xFFC9B183)
private val InkBrown = Color(0xFF3A2E1B)
private val InkFaint = Color(0x993A2E1B)
private val TrailGold = Color(0xFF8A6D1F)
private val TrailFaint = Color(0x593A2E1B)
private val FogGrey = Color(0x8AF0EAD8)

/**
 * Deterministic scatter: each node lands in a loose grid cell, jittered by
 * a hash of its id — the same story always draws the same map, and nodes
 * never collide.
 */
private fun scatterPositions(
    nodes: List<MapNodeUi>,
    widthPx: Float,
    heightPx: Float,
): Map<Long, Offset> {
    if (nodes.isEmpty() || widthPx <= 0f || heightPx <= 0f) return emptyMap()
    val columns = 3
    val rows = ceil(nodes.size / columns.toFloat()).toInt().coerceAtLeast(1)
    val cellW = widthPx / columns
    val cellH = heightPx / rows
    val jitterX = cellW * 0.22f
    val jitterY = cellH * 0.2f
    val result = HashMap<Long, Offset>(nodes.size)
    nodes.forEachIndexed { index, node ->
        val rnd = Random(node.id)
        val col = index % columns
        val row = index / columns
        result[node.id] = Offset(
            x = (col + 0.5f) * cellW + (rnd.nextFloat() - 0.5f) * 2f * jitterX,
            y = (row + 0.5f) * cellH + (rnd.nextFloat() - 0.5f) * 2f * jitterY,
        )
    }
    return result
}

/**
 * A gently curved trail between two nodes — a quadratic Bézier bowed away
 * from the straight line, with the bow's side chosen from the edge's own
 * hash so a fan of trails never folds onto itself.
 */
private fun trailPath(from: Offset, to: Offset): Path {
    val dx = to.x - from.x
    val dy = to.y - from.y
    val len = hypot(dx, dy).coerceAtLeast(1f)
    val mid = Offset((from.x + to.x) / 2f, (from.y + to.y) / 2f)
    val bow = 0.16f * len * (if ((from.x * 7f + to.y * 13f).toInt() % 2 == 0) 1f else -1f)
    val control = Offset(mid.x - dy / len * bow, mid.y + dx / len * bow)
    return Path().apply {
        moveTo(from.x, from.y)
        quadraticTo(control.x, control.y, to.x, to.y)
    }
}

/**
 * The Map tab as a drawn artifact: aged parchment, curved dashed trails,
 * a pulsing gold pin on the current scene (thumbnail + hazard label),
 * inked check-marks on walked ground, and fogged locks over the uncharted.
 */
@Composable
fun VisualMap(
    nodes: List<MapNodeUi>,
    pathways: List<Pathway>,
    hazardLabel: String?,
    storyId: Long? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(430.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(
                    Brush.verticalGradient(listOf(ParchmentTop, ParchmentMid, ParchmentBottom)),
                )
                .border(1.dp, TrailGold.copy(alpha = 0.55f), RoundedCornerShape(18.dp)),
        ) {
            if (nodes.isEmpty()) {
                Text(
                    "The tale has not drawn this map yet…",
                    style = MaterialTheme.typography.bodyMedium,
                    fontStyle = FontStyle.Italic,
                    color = InkFaint,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 32.dp),
                )
            } else {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val widthPx = constraints.maxWidth.toFloat()
                    val heightPx = constraints.maxHeight.toFloat()
                    val halfMarkerPx = with(LocalDensity.current) { 48.dp.toPx() }
                    val positions = remember(nodes, widthPx, heightPx) {
                        scatterPositions(nodes, widthPx, heightPx)
                    }

                    // Trails first — the nodes sit on top of the ink.
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 9f), 0f)
                        pathways.forEach { edge ->
                            val from = positions[edge.fromNodeId] ?: return@forEach
                            val to = positions[edge.toNodeId] ?: return@forEach
                            val walked = nodes.any { it.id == edge.fromNodeId && it.visited } &&
                                nodes.any { it.id == edge.toNodeId && it.visited }
                            drawPath(
                                path = trailPath(from, to),
                                color = if (walked) TrailGold else TrailFaint,
                                style = Stroke(
                                    width = if (walked) 2.6.dp.toPx() else 1.8.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    pathEffect = dash,
                                ),
                            )
                        }
                    }

                    // Nodes on top, positioned by their scattered offsets.
                    nodes.forEach { node ->
                        val pos = positions[node.id] ?: return@forEach
                        Box(
                            modifier = Modifier.offset {
                                IntOffset(
                                    x = (pos.x - halfMarkerPx).toInt(),
                                    y = (pos.y - halfMarkerPx).toInt(),
                                )
                            },
                        ) {
                            MapNodeMarker(
                                node = node,
                                storyId = storyId,
                                hazardLabel = if (node.isCurrent) hazardLabel else null,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * One node on the parchment: a pulsing gold pin with a scene thumbnail and
 * hazard label when current, an inked check on walked ground, a fogged lock
 * over the uncharted. The 96.dp box leaves room for the pulse ring to
 * expand past the marker itself.
 */
@Composable
private fun MapNodeMarker(
    node: MapNodeUi,
    storyId: Long?,
    hazardLabel: String?,
) {
    Column(
        modifier = Modifier.size(96.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(72.dp),
            contentAlignment = Alignment.Center,
        ) {
            when {
                node.isCurrent -> CurrentNodeMarker(node = node, storyId = storyId)
                node.visited -> VisitedNodeMarker()
                else -> UnvisitedNodeMarker()
            }
        }
        Text(
            text = if (node.visited) node.title else "uncharted",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (node.isCurrent) FontWeight.Bold else FontWeight.Normal,
            fontStyle = if (node.visited) FontStyle.Normal else FontStyle.Italic,
            color = if (node.visited) InkBrown else InkFaint,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        if (node.isCurrent && !hazardLabel.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(HazardAmber.copy(alpha = 0.85f))
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            ) {
                Text(
                    hazardLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = InkBrown,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
    }
}

/** The current scene: gold thumbnail disc inside a pulsing ring. */
@Composable
private fun CurrentNodeMarker(node: MapNodeUi, storyId: Long?) {
    val title = node.title
    val transition = rememberInfiniteTransition(label = "map-pin-pulse")
    val ringScale by transition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(animation = tween(durationMillis = 1700)),
        label = "pin-ring-scale",
    )
    val ringAlpha by transition.animateFloat(
        initialValue = 0.65f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(animation = tween(durationMillis = 1700)),
        label = "pin-ring-alpha",
    )

    // Generated painting for this node, faded in the moment it lands on disk.
    var cachedArt by remember(storyId, node.id, node.artReady) {
        mutableStateOf<Bitmap?>(null)
    }
    LaunchedEffect(storyId, node.id, node.artReady) {
        cachedArt = if (node.artReady && storyId != null) {
            withContext(Dispatchers.IO) {
                AppGraph.imageCache.read(storyId, node.id)?.let { bytes ->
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
        label = "map-art-fade",
    )

    Box(contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                color = Gold.copy(alpha = ringAlpha),
                radius = size.minDimension / 2f * ringScale,
                style = Stroke(width = 3.dp.toPx()),
            )
        }
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .border(2.5.dp, Gold, CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            val painter = scenePainterOrNull(title)
            when {
                cachedArt != null -> Image(
                    bitmap = cachedArt!!.asImageBitmap(),
                    contentDescription = "Generated scene art for $title",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .alpha(artAlpha),
                )

                painter != null -> Image(
                    painter = painter,
                    contentDescription = "Scene art for $title",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape),
                )

                else -> Canvas(modifier = Modifier.fillMaxSize()) {
                    // A gold map-pin glyph: disc + stem.
                    val w = size.width
                    val h = size.height
                    drawCircle(
                        color = Gold,
                        radius = w * 0.18f,
                        center = Offset(w / 2f, h * 0.4f),
                    )
                    val stem = Path().apply {
                        moveTo(w * 0.5f, h * 0.82f)
                        lineTo(w * 0.36f, h * 0.46f)
                        lineTo(w * 0.64f, h * 0.46f)
                        close()
                    }
                    drawPath(stem, color = Gold)
                }
            }
        }
    }
}

/** Walked ground: a slate disc with an inked gold check-mark. */
@Composable
private fun VisitedNodeMarker() {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .border(1.5.dp, TrailGold, CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val check = Path().apply {
                moveTo(w * 0.26f, h * 0.54f)
                lineTo(w * 0.44f, h * 0.72f)
                lineTo(w * 0.76f, h * 0.30f)
            }
            drawPath(
                path = check,
                color = Gold,
                style = Stroke(
                    width = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
    }
}

/** The uncharted: a fogged disc with a small padlock. */
@Composable
private fun UnvisitedNodeMarker() {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .border(1.dp, InkFaint.copy(alpha = 0.35f), CircleShape)
            .background(FogGrey),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // Shackle.
            drawArc(
                color = InkFaint,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = Offset(w * 0.36f, h * 0.24f),
                size = Size(w * 0.28f, h * 0.34f),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
            )
            // Body.
            drawRoundRect(
                color = InkFaint,
                topLeft = Offset(w * 0.30f, h * 0.46f),
                size = Size(w * 0.40f, h * 0.30f),
                cornerRadius = CornerRadius(w * 0.06f, h * 0.06f),
            )
        }
    }
}
