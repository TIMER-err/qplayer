package dev.t1m3.qplayer.desktop.kmp.ai

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import kotlinx.coroutines.delay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import dev.t1m3.qplayer.app.claudeMonoFontFamily
import dev.t1m3.qplayer.app.components.CoverImage
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.BackPriority
import dev.t1m3.qplayer.app.shell.ShellBackHandler
import kotlinx.coroutines.launch
import kotlin.math.*

// =========================================================================
// VERBATIM ANTHROPIC DESIGN TOKENS (Light Ivory & Dark Charcoal)
// =========================================================================

internal data class AnthropicPalette(
    val bgPrimary: Color,
    val bgSecondary: Color,
    val bgTertiary: Color,
    val fgPrimary: Color,
    val fgSecondary: Color,
    val fgTertiary: Color,
    val fgQuaternary: Color,
    val borderPrimary: Color,
    val borderSecondary: Color,
    val borderTertiary: Color,
    val btnPrimaryBg: Color,
    val btnPrimaryFg: Color,
    val btnSecondaryBg: Color,
    val btnSecondaryFg: Color,
    val btnSecondaryBorder: Color,
    val btnTertiaryBg: Color,
    val btnTertiaryFg: Color,
    val btnTertiaryBorder: Color,
    val popoverBg: Color,
    val clay: Color,
)

@Composable
internal fun anthropicPalette(): AnthropicPalette {
    val dark = Ui.colors.dark
    return if (!dark) {
        AnthropicPalette(
            bgPrimary = Color(0xFFFAF9F5),
            bgSecondary = Color(0xFFF5F4ED),
            bgTertiary = Color(0xFFE8E6DC),
            fgPrimary = Color(0xFF141413),
            fgSecondary = Color(0xFF30302E),
            fgTertiary = Color(0xFF5E5D59),
            fgQuaternary = Color(0xFF87867F),
            borderPrimary = Color(0xFFC2C0B6),
            borderSecondary = Color(0xFFDEDCD1),
            borderTertiary = Color(0xFFF0EEE6),
            btnPrimaryBg = Color(0xFF141413),
            btnPrimaryFg = Color(0xFFFAF9F5),
            btnSecondaryBg = Color(0xFFE8E6DC),
            btnSecondaryFg = Color(0xFF30302E),
            btnSecondaryBorder = Color(0xFFDEDCD1),
            btnTertiaryBg = Color(0xFFF5F4ED),
            btnTertiaryFg = Color(0xFF3D3D3A),
            btnTertiaryBorder = Color(0xFFE8E6DC),
            popoverBg = Color(0xFFFFFFFF),
            clay = Color(0xFFD97757),
        )
    } else {
        AnthropicPalette(
            bgPrimary = Color(0xFF1F1E1B),
            bgSecondary = Color(0xFF282723),
            bgTertiary = Color(0xFF34332E),
            fgPrimary = Color(0xFFF4F2EC),
            fgSecondary = Color(0xFFD2D0C8),
            fgTertiary = Color(0xFFA09E95),
            fgQuaternary = Color(0xFF77756D),
            borderPrimary = Color(0xFF4C4B44),
            borderSecondary = Color(0xFF3B3A35),
            borderTertiary = Color(0xFF32312C),
            btnPrimaryBg = Color(0xFFF4F2EC),
            btnPrimaryFg = Color(0xFF141413),
            btnSecondaryBg = Color(0xFF34332E),
            btnSecondaryFg = Color(0xFFEAE8E0),
            btnSecondaryBorder = Color(0xFF44433D),
            btnTertiaryBg = Color(0xFF2A2925),
            btnTertiaryFg = Color(0xFFD2D0C8),
            btnTertiaryBorder = Color(0xFF3B3A35),
            popoverBg = Color(0xFF252420),
            clay = Color(0xFFE08667),
        )
    }
}

@Composable
internal fun anthropicMonoFont(): FontFamily = claudeMonoFontFamily()

// =========================================================================
// CONSTELLATION GRAPH MODEL & VERBATIM LAYOUT ALGORITHM (280 x 105)
// =========================================================================

internal data class ConstellationNode(
    val id: String,
    val imageUrl: String,
    val label: String,
    val eyebrow: String,
    val detail: String,
    val date: String = "",
    val fallbackInitial: String = "",
    val onClick: (() -> Unit)? = null,
)

internal data class ConstellationEdge(
    val from: String,
    val to: String,
    val similarity: Double = 0.9,
)

internal data class ConstellationGraphData(
    val currentId: String,
    val headline: String,
    val summary: String?, // null -> skip description (e.g. 私人雷达)
    val nodes: List<ConstellationNode>,
    val edges: List<ConstellationEdge>,
    val ctaLabel: String = "Play now",
    val loading: Boolean = false,
)

private data class PositionedNode(
    val node: ConstellationNode,
    val x: Float,
    val y: Float,
    val isCurrent: Boolean,
)

private data class PositionedEdge(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
)

private data class ConstellationLayout(
    val nodes: List<PositionedNode>,
    val edges: List<PositionedEdge>,
    val r: Float,
    val ringR: Float,
)

private const val GRAPH_W = 280f
private const val GRAPH_H = 105f

private fun computeConstellationLayout(graph: ConstellationGraphData): ConstellationLayout {
    val src = graph.nodes.take(6)
    if (src.isEmpty()) return ConstellationLayout(emptyList(), emptyList(), 12f, 14f)
    val n = src.size
    val idToIdx = src.withIndex().associate { it.value.id to it.index }

    val r = (24f / sqrt(n.toFloat())).coerceIn(10f, 16f)
    val w = r + 4f
    val ringR = r + 2.2f
    fun effRadius(idx: Int) = w + if (src[idx].id == graph.currentId) 2.5f else 0f

    // Kruskal Maximum-Similarity Spanning Tree
    val rawEdges = graph.edges
        .filter { it.from in idToIdx && it.to in idToIdx && it.from != it.to }
        .ifEmpty {
            // 默认链式连接，保证 DNA 链连通
            (0 until n - 1).map { i ->
                ConstellationEdge(src[i].id, src[i + 1].id, 0.95 - i * 0.05)
            }
        }
        .sortedByDescending { it.similarity }

    val parent = IntArray(n) { it }
    fun find(x: Int): Int {
        var cur = x
        while (parent[cur] != cur) {
            parent[cur] = parent[parent[cur]]
            cur = parent[cur]
        }
        return cur
    }

    val mst = mutableListOf<Pair<Int, Int>>()
    val adj = Array(n) { mutableListOf<Int>() }
    val connectedPairs = mutableSetOf<String>()
    for (edge in rawEdges) {
        val u = idToIdx[edge.from] ?: continue
        val v = idToIdx[edge.to] ?: continue
        val ru = find(u)
        val rv = find(v)
        if (ru != rv) {
            parent[ru] = rv
            mst += u to v
            adj[u] += v
            adj[v] += u
            connectedPairs += "${min(u, v)}-${max(u, v)}"
            if (mst.size == n - 1) break
        }
    }
    // 补全可能未连通的分量
    for (i in 0 until n - 1) {
        val ru = find(i)
        val rv = find(i + 1)
        if (ru != rv) {
            parent[ru] = rv
            mst += i to (i + 1)
            adj[i] += (i + 1)
            adj[i + 1] += i
            connectedPairs += "$i-${i + 1}"
        }
    }

    fun hashUnit(str: String): Float {
        var sum = 0
        for (i in str.indices) sum += str[i].code * (i + 1) * 37
        return ((sum % 10000 + 10000) % 10000) / 10000f
    }

    val seedId = src[0].id
    val slope = (hashUnit("${seedId}slope") - 0.5f) * 0.32f
    val phase = hashUnit("${seedId}phase") * (PI * 2.0).toFloat()
    val amp = 0.10f + 0.10f * hashUnit("${seedId}amp")
    val baseY = 0.5f + (hashUnit("${seedId}base") - 0.5f) * 0.06f

    fun bfsFarthest(start: Int): Pair<Int, IntArray> {
        val dist = IntArray(n) { -1 }
        val prev = IntArray(n) { -1 }
        val queue = ArrayDeque<Int>()
        dist[start] = 0
        queue.addLast(start)
        var far = start
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (dist[cur] > dist[far]) far = cur
            for (nxt in adj[cur]) {
                if (dist[nxt] == -1) {
                    dist[nxt] = dist[cur] + 1
                    prev[nxt] = cur
                    queue.addLast(nxt)
                }
            }
        }
        return far to prev
    }

    val px = FloatArray(n) { 0.5f }
    val py = FloatArray(n) { 0.5f }
    val placed = BooleanArray(n)

    val (firstFar, _) = bfsFarthest(0)
    val (secondFar, prev) = bfsFarthest(firstFar)
    val backbone = mutableListOf<Int>()
    var cur = secondFar
    while (cur != -1) {
        backbone += cur
        cur = prev[cur]
    }
    backbone.reverse()

    backbone.forEachIndexed { pos, idx ->
        val frac = if (backbone.size == 1) 0.5f else pos.toFloat() / (backbone.size - 1)
        val id = src[idx].id
        val jx = (hashUnit("${id}jx") - 0.5f) * 0.04f
        val jy = (hashUnit("${id}jy") - 0.5f) * 0.04f
        px[idx] = 0.1f + 0.8f * frac + jx
        py[idx] = baseY + slope * (frac - 0.5f) + sin(frac * PI.toFloat() + phase) * amp + jy
        placed[idx] = true
    }

    val frontier = ArrayDeque(backbone)
    while (frontier.isNotEmpty()) {
        val u = frontier.removeFirst()
        val children = adj[u].filter { !placed[it] }
        if (children.isEmpty()) continue
        val neighbor = adj[u].firstOrNull { placed[it] }
        var tx = 1f
        var ty = 0f
        if (neighbor != null) {
            val dx = px[u] - px[neighbor]
            val dy = py[u] - py[neighbor]
            val len = hypot(dx, dy).coerceAtLeast(0.001f)
            tx = dx / len
            ty = dy / len
        }
        val nx = -ty
        val ny = tx
        children.forEachIndexed { b, v ->
            val id = src[v].id
            val side = if (hashUnit("${id}side") > 0.5f) 1f else -1f
            val branchLen = 0.22f + 0.08f * hashUnit("${id}len")
            val spread = (hashUnit("${id}bias") - 0.5f) * 0.08f +
                0.18f * ceil((b + 1) / 2.0).toFloat() * (if ((b + 1) % 2 == 1) 1f else -1f)
            px[v] = px[u] + nx * side * branchLen + tx * spread
            py[v] = py[u] + ny * side * branchLen + ty * spread
            placed[v] = true
            frontier.addLast(v)
        }
    }

    val minX = px.minOrNull() ?: 0.5f
    val maxX = px.maxOrNull() ?: 0.5f
    val minY = py.minOrNull() ?: 0.5f
    val maxY = py.maxOrNull() ?: 0.5f
    val cxOff = 0.5f - (minX + maxX) / 2f
    val cyOff = 0.5f - (minY + maxY) / 2f
    for (i in 0 until n) {
        px[i] = (px[i] + cxOff).coerceIn(0.10f, 0.90f)
        py[i] = (py[i] + cyOff).coerceIn(0.16f, 0.84f)
    }

    // 20-iteration pairwise collision relaxation in 280x105 space
    repeat(20) {
        var moved = false
        for (a in 0 until n) {
            for (b in a + 1 until n) {
                val dx = (px[b] - px[a]) * GRAPH_W
                val dy = (py[b] - py[a]) * GRAPH_H
                val dist = hypot(dx, dy).coerceAtLeast(0.001f)
                val connected = "$a-$b" in connectedPairs
                val minDist = effRadius(a) + effRadius(b) + if (connected) 8f else 0f
                if (dist < minDist - 0.01f) {
                    val push = (minDist - dist) / 2f
                    val ux = dx / dist
                    val uy = dy / dist
                    px[a] = (px[a] - (ux * push) / GRAPH_W).coerceIn(0.10f, 0.90f)
                    py[a] = (py[a] - (uy * push) / GRAPH_H).coerceIn(0.16f, 0.84f)
                    px[b] = (px[b] + (ux * push) / GRAPH_W).coerceIn(0.10f, 0.90f)
                    py[b] = (py[b] + (uy * push) / GRAPH_H).coerceIn(0.16f, 0.84f)
                    moved = true
                }
            }
        }
        if (!moved) return@repeat
    }

    val positionedNodes = src.mapIndexed { idx, node ->
        PositionedNode(
            node = node,
            x = px[idx] * GRAPH_W,
            y = py[idx] * GRAPH_H,
            isCurrent = node.id == graph.currentId,
        )
    }
    val positionedEdges = mst.map { (u, v) ->
        val a = positionedNodes[u]
        val b = positionedNodes[v]
        val dx = b.x - a.x
        val dy = b.y - a.y
        val dist = hypot(dx, dy).coerceAtLeast(1f)
        val ux = dx / dist
        val uy = dy / dist
        val s = effRadius(u)
        val o = effRadius(v)
        PositionedEdge(
            x1 = a.x + ux * s,
            y1 = a.y + uy * s,
            x2 = b.x - ux * o,
            y2 = b.y - uy * o,
        )
    }
    return ConstellationLayout(positionedNodes, positionedEdges, r, ringR)
}

// =========================================================================
// SHARED TINY-MORE BUTTON (.hN4zBq_tiny-more-button: 36x18 pill, ... <-> x)
// =========================================================================

@Composable
internal fun AnthropicTinyMoreButton(
    open: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onHoverChanged: ((Boolean) -> Unit)? = null,
) {
    val p = anthropicPalette()
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    LaunchedEffect(hovered) { onHoverChanged?.invoke(hovered) }

    // 1:1 复刻 .hN4zBq_tiny-more-button: 250ms 背景/边框/前景平滑过渡 + .hN4zBq_icon scale(0.25 <-> 1) 交叉形变
    val targetBg = when {
        open -> p.btnPrimaryBg
        hovered -> p.btnSecondaryBorder
        else -> p.btnSecondaryBg
    }
    val targetBorder = if (open) p.btnPrimaryBg else p.btnSecondaryBorder
    val targetFg = if (open) p.btnPrimaryFg else p.btnSecondaryFg

    val bg by animateColorAsState(targetBg, tween(250, easing = FastOutSlowInEasing))
    val border by animateColorAsState(targetBorder, tween(250, easing = FastOutSlowInEasing))
    val fg by animateColorAsState(targetFg, tween(250, easing = FastOutSlowInEasing))
    val openT by animateFloatAsState(if (open) 1f else 0f, tween(250, easing = FastOutSlowInEasing))

    val dotsAlpha = (1f - openT).coerceIn(0f, 1f)
    val dotsScale = 0.25f + 0.75f * dotsAlpha
    val crossAlpha = openT.coerceIn(0f, 1f)
    val crossScale = 0.25f + 0.75f * crossAlpha

    Box(
        modifier = modifier
            .size(36.dp, 18.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, border, CircleShape)
            .hoverable(hover)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        // `···` icon layer
        if (dotsAlpha > 0.01f) {
            Canvas(
                Modifier
                    .size(12.dp, 8.dp)
                    .graphicsLayer {
                        alpha = dotsAlpha
                        scaleX = dotsScale
                        scaleY = dotsScale
                    },
            ) {
                val r = 1.1.dp.toPx()
                val cy = size.height / 2f
                drawCircle(fg, r, Offset(1.5.dp.toPx(), cy))
                drawCircle(fg, r, Offset(size.width / 2f, cy))
                drawCircle(fg, r, Offset(size.width - 1.5.dp.toPx(), cy))
            }
        }
        // `×` icon layer
        if (crossAlpha > 0.01f) {
            Canvas(
                Modifier
                    .size(12.dp, 8.dp)
                    .graphicsLayer {
                        alpha = crossAlpha
                        scaleX = crossScale
                        scaleY = crossScale
                    },
            ) {
                val padX = 2.dp.toPx()
                val padY = 0.5.dp.toPx()
                val sw = 1.35.dp.toPx()
                drawLine(fg, Offset(padX, padY), Offset(size.width - padX, size.height - padY), sw, StrokeCap.Round)
                drawLine(fg, Offset(size.width - padX, padY), Offset(padX, size.height - padY), sw, StrokeCap.Round)
            }
        }
    }
}

/**
 * 组合 `···` 按钮与 Constellation 弹窗：
 * - 悬停在 `···` 上自动展开（90ms 防误触），点击亦可切换；
 * - 鼠标在 `···` 与弹窗之间平滑移动时保持展开，移出两者 240ms 后按 HTML 原版 150ms scale(0.95)+opacity(0) 收起。
 */
@Composable
internal fun AnthropicMoreTriggerWithPopover(
    open: Boolean,
    data: ConstellationGraphData,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    onPlayNow: () -> Unit,
    modifier: Modifier = Modifier,
    cardHovered: Boolean = false,
    hoverOpenDelayMs: Long = 2000L,
) {
    var triggerHovered by remember { mutableStateOf(false) }
    var popoverHovered by remember { mutableStateOf(false) }
    var summaryDialogActive by remember { mutableStateOf(false) }
    var mounted by remember { mutableStateOf(open) }

    LaunchedEffect(open) {
        if (open) mounted = true
    }

    // 悬停在 `···` 按钮上快速展开（160ms）
    LaunchedEffect(triggerHovered, open) {
        if (triggerHovered && !open) {
            delay(160L)
            onOpen()
        }
    }

    // 悬停卡片满 2 秒自动展开（对子控件切换引起的瞬时失焦做 120ms 防抖，避免计时器反复清零）
    var stableCardHovered by remember { mutableStateOf(false) }
    LaunchedEffect(cardHovered, triggerHovered) {
        if (cardHovered || triggerHovered) {
            stableCardHovered = true
        } else {
            delay(120L)
            stableCardHovered = false
        }
    }
    LaunchedEffect(stableCardHovered, open, hoverOpenDelayMs) {
        if (stableCardHovered && !open) {
            delay(hoverOpenDelayMs)
            onOpen()
        }
    }

    // 移出卡片、按钮与弹窗后平滑自动收起
    LaunchedEffect(open, stableCardHovered, triggerHovered, popoverHovered, summaryDialogActive) {
        if (open && !stableCardHovered && !triggerHovered && !popoverHovered && !summaryDialogActive) {
            delay(240L)
            onClose()
        }
    }

    Box(modifier) {
        AnthropicTinyMoreButton(
            open = open,
            onClick = { if (open) onClose() else onOpen() },
            onHoverChanged = { triggerHovered = it },
        )
        if (mounted) {
            AnthropicConstellationPopover(
                visible = open,
                data = data,
                onDismiss = onClose,
                onPlayNow = onPlayNow,
                onHoverChanged = { popoverHovered = it },
                onSummaryDialogChanged = { summaryDialogActive = it },
                onExited = { if (!open) mounted = false },
            )
        }
    }
}

// =========================================================================
// FLOATING CONSTELLATION POPOVER (._8kKlYG_tooltip — 320dp, DNA Chain + Play now)
// =========================================================================

@Composable
internal fun AnthropicConstellationPopover(
    data: ConstellationGraphData,
    onDismiss: () -> Unit,
    onPlayNow: () -> Unit,
    visible: Boolean = true,
    onHoverChanged: ((Boolean) -> Unit)? = null,
    onSummaryDialogChanged: ((Boolean) -> Unit)? = null,
    onExited: (() -> Unit)? = null,
) {
    val p = anthropicPalette()
    val layout = remember(data.nodes, data.edges, data.currentId) { computeConstellationLayout(data) }
    var selectedId by remember(data.nodes) { mutableStateOf(data.nodes.firstOrNull()?.id) }
    var hoveredNodeId by remember { mutableStateOf<String?>(null) }
    var cardHovered by remember { mutableStateOf(false) }

    // 1:1 复刻 ._8kKlYG_tooltip 150ms opacity + scale(0.95 -> 1.0) 展开/收起动画
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        if (visible) {
            reveal.animateTo(1f, tween(160, easing = FastOutSlowInEasing))
        } else {
            reveal.animateTo(0f, tween(150, easing = FastOutSlowInEasing))
            onExited?.invoke()
        }
    }

    val popoverHover = remember { MutableInteractionSource() }
    val isPopoverHovered by popoverHover.collectIsHoveredAsState()
    LaunchedEffect(isPopoverHovered) { onHoverChanged?.invoke(isPopoverHovered) }

    // Shared-element full summary dialog state
    var summaryBoxBounds by remember { mutableStateOf<Rect?>(null) }
    var summaryDialogOpen by remember { mutableStateOf(false) }
    var summaryMorphProgress by remember { mutableStateOf(0f) }
    LaunchedEffect(summaryDialogOpen) { onSummaryDialogChanged?.invoke(summaryDialogOpen) }

    ShellBackHandler(
        priority = BackPriority.Dialog,
        enabled = visible && !summaryDialogOpen,
    ) {
        onDismiss()
    }

    val activeNode = remember(selectedId, data.nodes) {
        data.nodes.firstOrNull { it.id == selectedId } ?: data.nodes.firstOrNull()
    }
    val highlightedId = hoveredNodeId ?: if (cardHovered) activeNode?.id else null

    Popup(
        alignment = Alignment.TopStart,
        offset = IntOffset(-16, 22),
        onDismissRequest = { if (!summaryDialogOpen) onDismiss() },
        properties = PopupProperties(focusable = false),
    ) {
        val shape = RoundedCornerShape(16.dp)
        val t = reveal.value.coerceIn(0f, 1f)
        val scale = 0.95f + 0.05f * t
        Column(
            Modifier
                .width(320.dp)
                .graphicsLayer {
                    alpha = t
                    scaleX = scale
                    scaleY = scale
                    translationY = (1f - t) * -4.dp.toPx()
                    transformOrigin = TransformOrigin(0.08f, 0f)
                }
                .hoverable(popoverHover)
                .shadow(14.dp, shape, clip = false, ambientColor = Color(0x1E000000), spotColor = Color(0x22000000))
                .clip(shape)
                .background(p.popoverBg)
                .border(1.dp, p.borderSecondary, shape)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header: headline + close X button
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BasicText(
                    text = data.headline,
                    modifier = Modifier.weight(1f),
                    style = uiText(16.sp, bold = true, color = p.fgPrimary),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                AnthropicSquareIconButton(
                    onClick = onDismiss,
                    size = 28.dp,
                ) {
                    Canvas(Modifier.size(10.dp)) {
                        val sw = 1.5.dp.toPx()
                        drawLine(p.fgSecondary, Offset(0f, 0f), Offset(size.width, size.height), sw, StrokeCap.Round)
                        drawLine(p.fgSecondary, Offset(size.width, 0f), Offset(0f, size.height), sw, StrokeCap.Round)
                    }
                }
            }

            // TOP (swapped): Active DNA node info (artist eyebrow/date + artist name & role)
            if (activeNode != null) {
                val previewHover = remember { MutableInteractionSource() }
                val isPreviewHover by previewHover.collectIsHoveredAsState()
                LaunchedEffect(isPreviewHover) { cardHovered = isPreviewHover }
                val topShape = RoundedCornerShape(10.dp)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(topShape)
                        .background(if (isPreviewHover) p.bgSecondary else Color.Transparent)
                        .hoverable(previewHover)
                        .pointerHoverIcon(if (activeNode.onClick != null) PointerIcon.Hand else PointerIcon.Default)
                        .clickable(
                            enabled = activeNode.onClick != null,
                            interactionSource = previewHover,
                            indication = null,
                        ) {
                            val action = activeNode.onClick
                            if (action != null) {
                                onDismiss()
                                action()
                            }
                        }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(
                            text = activeNode.eyebrow,
                            style = uiText(11.sp, color = p.fgTertiary),
                            maxLines = 1,
                        )
                        if (activeNode.date.isNotBlank()) {
                            BasicText(
                                text = activeNode.date,
                                style = uiText(11.sp, color = p.fgQuaternary),
                                maxLines = 1,
                            )
                        }
                    }
                    BasicText(
                        text = if (activeNode.detail.isNotBlank()) "${activeNode.label} — ${activeNode.detail}" else activeNode.label,
                        style = uiText(13.sp, bold = true, color = p.fgPrimary).copy(lineHeight = 19.sp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // MIDDLE: Constellation DNA Chain Diagram (280 x 105)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(105.dp),
            ) {
                if (data.loading && layout.nodes.isEmpty()) {
                    BasicText(
                        "正在构建歌手 DNA 链…",
                        Modifier.align(Alignment.Center),
                        style = uiText(12.sp, color = p.fgQuaternary),
                    )
                } else if (layout.nodes.isEmpty()) {
                    BasicText(
                        "暂无可关联的歌手节点",
                        Modifier.align(Alignment.Center),
                        style = uiText(12.sp, color = p.fgQuaternary),
                    )
                } else {
                    // Edges layer
                    Canvas(Modifier.fillMaxSize()) {
                        val sx = size.width / GRAPH_W
                        val sy = size.height / GRAPH_H
                        val lineColor = p.fgPrimary.copy(alpha = 0.72f)
                        for (edge in layout.edges) {
                            drawLine(
                                color = lineColor,
                                start = Offset(edge.x1 * sx, edge.y1 * sy),
                                end = Offset(edge.x2 * sx, edge.y2 * sy),
                                strokeWidth = 1.1.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                    // Nodes layer (with spring hover scale; clicking closes popover & navigates!)
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val sx = maxWidth.value / GRAPH_W
                        val sy = maxHeight.value / GRAPH_H
                        val rDp = (layout.r * min(sx, sy)).dp
                        val ringDp = (layout.ringR * min(sx, sy)).dp

                        val ordered = layout.nodes.sortedBy { if (it.node.id == highlightedId) 1 else 0 }
                        ordered.forEach { pn ->
                            val isHighlighted = pn.node.id == highlightedId
                            val scale by animateFloatAsState(
                                targetValue = if (isHighlighted && !pn.isCurrent) 1.24f else 1f,
                                animationSpec = spring(dampingRatio = 0.80f, stiffness = 600f),
                            )
                            val cx = (pn.x * sx).dp
                            val cy = (pn.y * sy).dp
                            val nodeHover = remember(pn.node.id) { MutableInteractionSource() }
                            val pointerIn by nodeHover.collectIsHoveredAsState()
                            LaunchedEffect(pointerIn) {
                                if (pointerIn) {
                                    hoveredNodeId = pn.node.id
                                    selectedId = pn.node.id
                                } else if (hoveredNodeId == pn.node.id) {
                                    hoveredNodeId = null
                                }
                            }

                            if (pn.isCurrent) {
                                Box(
                                    Modifier
                                        .offset(x = cx - ringDp, y = cy - ringDp)
                                        .size(ringDp * 2)
                                        .border(1.2.dp, p.fgPrimary, CircleShape),
                                )
                            }

                            Box(
                                Modifier
                                    .offset(x = cx - rDp, y = cy - rDp)
                                    .size(rDp * 2)
                                    .graphicsLayer {
                                        scaleX = scale
                                        scaleY = scale
                                    }
                                    .clip(CircleShape)
                                    .background(p.bgTertiary)
                                    .border(1.dp, p.popoverBg, CircleShape)
                                    .hoverable(nodeHover)
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .clickable(interactionSource = nodeHover, indication = null) {
                                        selectedId = pn.node.id
                                        val action = pn.node.onClick
                                        if (action != null) {
                                            onDismiss()
                                            action()
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (pn.node.imageUrl.isNotBlank()) {
                                    CoverImage(
                                        source = pn.node.imageUrl,
                                        modifier = Modifier.fillMaxSize(),
                                        radius = rDp,
                                        icon = "person",
                                        crop = true,
                                    )
                                } else {
                                    BasicText(
                                        text = pn.node.fallbackInitial.ifBlank { pn.node.label.take(1) },
                                        style = uiText(10.sp, bold = true, color = p.fgSecondary),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // BOTTOM (swapped): Summary element box — click expands into full shared-element dialog!
            if (!data.summary.isNullOrBlank()) {
                val summaryHover = remember { MutableInteractionSource() }
                val isSummaryHover by summaryHover.collectIsHoveredAsState()
                val summaryShape = RoundedCornerShape(14.dp)
                val sourceAlpha = if (summaryDialogOpen) (1f - summaryMorphProgress * 4f).coerceIn(0f, 1f) else 1f
                Column(
                    Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { coords -> summaryBoxBounds = coords.boundsInWindow() }
                        .graphicsLayer { alpha = sourceAlpha }
                        .clip(summaryShape)
                        .background(if (isSummaryHover) p.bgTertiary else p.bgSecondary)
                        .border(1.dp, p.btnSecondaryBorder, summaryShape)
                        .hoverable(summaryHover)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(interactionSource = summaryHover, indication = null) {
                            summaryDialogOpen = true
                        }
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(
                            text = "简介",
                            style = uiText(11.sp, color = p.fgTertiary),
                            maxLines = 1,
                        )
                        BasicText(
                            text = "点击展开全文 ↗",
                            style = uiText(11.sp, color = if (isSummaryHover) p.fgPrimary else p.fgQuaternary),
                            maxLines = 1,
                        )
                    }
                    BasicText(
                        text = data.summary,
                        style = uiText(12.5.sp, color = p.fgSecondary).copy(lineHeight = 18.5.sp),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Bottom CTA Button: "Play now →" (exact .f9ZZrG_button secondary)
            AnthropicSecondaryButton(
                label = data.ctaLabel,
                onClick = {
                    onDismiss()
                    onPlayNow()
                },
                compact = true,
            )
        }
    }

    // Shared-element full summary dialog expanding from & shrinking back into the summary box
    if (summaryDialogOpen && !data.summary.isNullOrBlank()) {
        AnthropicSharedSummaryDialog(
            title = data.headline,
            summary = data.summary,
            sourceBounds = summaryBoxBounds,
            onProgressChanged = { summaryMorphProgress = it },
            onClosed = {
                summaryDialogOpen = false
                summaryMorphProgress = 0f
            },
        )
    }
}

@Composable
internal fun AnthropicSharedSummaryDialog(
    title: String,
    summary: String,
    sourceBounds: Rect?,
    onProgressChanged: (Float) -> Unit,
    onClosed: () -> Unit,
    eyebrowLabel: String = "ALBUM NOTES · 完整简介",
    startTransparent: Boolean = false,
) {
    val p = anthropicPalette()
    val mono = anthropicMonoFont()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = 0.86f, stiffness = 360f),
        )
    }

    LaunchedEffect(progress.value) {
        onProgressChanged(progress.value)
    }

    fun closeWithMorph() {
        if (closing) return
        closing = true
        scope.launch {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 230, easing = FastOutSlowInEasing),
            )
            onClosed()
        }
    }

    // 注册最高优先级返回处理：确保按 Esc 时关闭共享元素简介弹窗，而不是穿透操控底部页面
    ShellBackHandler(
        priority = BackPriority.Dialog,
        enabled = true,
    ) {
        closeWithMorph()
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Popup(
        alignment = Alignment.TopStart,
        onDismissRequest = { closeWithMorph() },
        properties = PopupProperties(focusable = true),
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { ev ->
                    if (ev.key == Key.Escape) {
                        if (ev.type == KeyEventType.KeyDown) closeWithMorph()
                        true
                    } else {
                        false
                    }
                },
        ) {
            val t = progress.value.coerceIn(0f, 1f)
            val fullW = maxWidth
            val fullH = maxHeight
            val targetW = minOf(520.dp, (fullW - 48.dp).coerceAtLeast(280.dp))
            val targetH = minOf(460.dp, (fullH - 80.dp).coerceAtLeast(260.dp))
            val targetX = (fullW - targetW) / 2
            val targetY = (fullH - targetH) / 2

            val startX = sourceBounds?.let { with(density) { it.left.toDp() } } ?: (targetX + 40.dp)
            val startY = sourceBounds?.let { with(density) { it.top.toDp() } } ?: (targetY + 60.dp)
            val startW = sourceBounds?.let { with(density) { it.width.toDp() } } ?: 288.dp
            val startH = sourceBounds?.let { with(density) { it.height.toDp() } } ?: 96.dp

            val curX = lerp(startX, targetX, t)
            val curY = lerp(startY, targetY, t)
            val curW = lerp(startW, targetW, t)
            val curH = lerp(startH, targetH, t)
            val curRadius = lerp(14.dp, 20.dp, t)
            val cardShape = RoundedCornerShape(curRadius)

            // Scrim backdrop (click outside shrinks dialog right back into the summary box)
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.52f * t))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { closeWithMorph() },
            )

            // Morphing shared-element dialog container
            // When startTransparent == true (e.g. artist video hero bio), smoothly fade bg/border/shadow
            // between transparent and opaque throughout the morph so closing never flashes a solid box!
            val contentAlpha = ((t - 0.15f) / 0.85f).coerceIn(0f, 1f)
            val cardBg = if (startTransparent) {
                p.popoverBg.copy(alpha = t)
            } else {
                androidx.compose.ui.graphics.lerp(p.bgSecondary, p.popoverBg, t)
            }
            val cardBorder = if (startTransparent) p.borderSecondary.copy(alpha = t) else p.borderSecondary
            val cardElevation = if (startTransparent) (22f * t).dp else (8f + 16f * t).dp
            Box(
                Modifier
                    .offset(x = curX, y = curY)
                    .size(curW, curH)
                    .then(
                        if (cardElevation > 0.5.dp) {
                            Modifier.shadow(cardElevation, cardShape, clip = false, ambientColor = Color(0x30000000), spotColor = Color(0x38000000))
                        } else Modifier,
                    )
                    .clip(cardShape)
                    .background(cardBg)
                    .border(1.dp, cardBorder, cardShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {}, // absorb clicks inside dialog
            ) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = if (startTransparent) contentAlpha else 1f }
                        .padding(horizontal = lerp(14.dp, 24.dp, t), vertical = lerp(12.dp, 22.dp, t)),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Header
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .graphicsLayer { alpha = contentAlpha },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            BasicText(
                                text = eyebrowLabel,
                                style = uiText(10.5.sp, color = p.fgQuaternary).copy(fontFamily = mono, letterSpacing = 0.8.sp),
                                maxLines = 1,
                            )
                            BasicText(
                                text = title,
                                style = uiText(20.sp, bold = true, color = p.fgPrimary).copy(lineHeight = 26.sp),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        AnthropicSquareIconButton(
                            onClick = { closeWithMorph() },
                            size = 32.dp,
                        ) {
                            Canvas(Modifier.size(11.dp)) {
                                val sw = 1.6.dp.toPx()
                                drawLine(p.fgSecondary, Offset(0f, 0f), Offset(size.width, size.height), sw, StrokeCap.Round)
                                drawLine(p.fgSecondary, Offset(size.width, 0f), Offset(0f, size.height), sw, StrokeCap.Round)
                            }
                        }
                    }

                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .graphicsLayer { alpha = contentAlpha }
                            .background(p.borderSecondary),
                    )

                    // Scrollable complete description
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                    ) {
                        BasicText(
                            text = summary,
                            style = uiText(14.sp, color = p.fgSecondary).copy(lineHeight = 23.sp),
                        )
                    }

                    // Footer action
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .graphicsLayer { alpha = contentAlpha },
                        horizontalArrangement = Arrangement.End,
                    ) {
                        AnthropicSecondaryButton(
                            label = "收起简介",
                            onClick = { closeWithMorph() },
                            compact = true,
                        )
                    }
                }
            }
        }
    }
}

// =========================================================================
// ANTHROPIC BUTTONS & CAROUSEL CONTROLS (.f9ZZrG_* & .n4MhcW_*)
// =========================================================================

@Composable
internal fun AnthropicSecondaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    enabled: Boolean = true,
) {
    val p = anthropicPalette()
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val shape = RoundedCornerShape(if (compact) 8.dp else 10.dp)
    val height = if (compact) 30.dp else 38.dp
    Row(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(if (hovered && enabled) p.btnSecondaryBorder else p.btnSecondaryBg)
            .border(1.dp, p.btnSecondaryBorder, shape)
            .hoverable(hover)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .clickable(enabled = enabled, interactionSource = hover, indication = null, onClick = onClick)
            .padding(horizontal = if (compact) 12.dp else 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
    ) {
        BasicText(
            text = label,
            style = uiText(if (compact) 13.sp else 14.sp, bold = false, color = p.btnSecondaryFg),
            maxLines = 1,
        )
        AnthropicArrowRightIcon(color = p.btnSecondaryFg, size = if (compact) 12.dp else 14.dp)
    }
}

@Composable
internal fun AnthropicArrowRightIcon(color: Color, size: Dp = 14.dp) {
    Canvas(Modifier.size(size)) {
        val sw = 1.4.dp.toPx()
        val cy = size.toPx() / 2f
        val x0 = size.toPx() * 0.18f
        val x1 = size.toPx() * 0.82f
        val head = size.toPx() * 0.25f
        drawLine(color, Offset(x0, cy), Offset(x1, cy), sw, StrokeCap.Round)
        drawLine(color, Offset(x1 - head, cy - head), Offset(x1, cy), sw, StrokeCap.Round)
        drawLine(color, Offset(x1 - head, cy + head), Offset(x1, cy), sw, StrokeCap.Round)
    }
}

@Composable
internal fun AnthropicSquareIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val p = anthropicPalette()
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .clip(shape)
            .background(if (hovered && enabled) p.btnTertiaryBorder else p.btnTertiaryBg)
            .border(1.dp, p.btnTertiaryBorder, shape)
            .hoverable(hover)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .clickable(enabled = enabled, interactionSource = hover, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
internal fun AnthropicCarouselControls(
    pageIndex: Int,
    pageCount: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (pageCount <= 1) return
    val p = anthropicPalette()
    val mono = anthropicMonoFont()
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        AnthropicSquareIconButton(onClick = onPrev, enabled = pageIndex > 0) {
            Canvas(Modifier.size(12.dp)) {
                val sw = 1.5.dp.toPx()
                val cy = size.height / 2f
                drawLine(p.btnTertiaryFg, Offset(size.width * 0.65f, cy - 3.5.dp.toPx()), Offset(size.width * 0.30f, cy), sw, StrokeCap.Round)
                drawLine(p.btnTertiaryFg, Offset(size.width * 0.30f, cy), Offset(size.width * 0.65f, cy + 3.5.dp.toPx()), sw, StrokeCap.Round)
            }
        }
        BasicText(
            text = "${(pageIndex + 1).toString().padStart(2, '0')} / ${pageCount.toString().padStart(2, '0')}",
            style = uiText(11.sp, color = p.fgTertiary).copy(fontFamily = mono, letterSpacing = 0.6.sp),
        )
        AnthropicSquareIconButton(onClick = onNext, enabled = pageIndex < pageCount - 1) {
            Canvas(Modifier.size(12.dp)) {
                val sw = 1.5.dp.toPx()
                val cy = size.height / 2f
                drawLine(p.btnTertiaryFg, Offset(size.width * 0.35f, cy - 3.5.dp.toPx()), Offset(size.width * 0.70f, cy), sw, StrokeCap.Round)
                drawLine(p.btnTertiaryFg, Offset(size.width * 0.70f, cy), Offset(size.width * 0.35f, cy + 3.5.dp.toPx()), sw, StrokeCap.Round)
            }
        }
    }
}

// =========================================================================
// 4 ANTHROPIC EDITORIAL POSTER ARCHETYPES (4:5 ratio, verbatim treatments)
// =========================================================================

internal enum class PosterArchetype {
    Institute,     // Parchment + graph-paper right strip + organic ink curves
    Constitution,  // Ivory dot-grid + ochre right half + vinyl engraving disc + compass
    Rsp,           // Signature leaf-green 27% vertical bar + dark monochrome cover
    Safety,        // Cover + 7 sky/cactus/slate architectural color blocks
}

@Composable
internal fun AnthropicEditorialPoster(
    coverUrl: String,
    archetype: PosterArchetype,
    hovered: Boolean,
    modifier: Modifier = Modifier,
) {
    val zoom by animateFloatAsState(if (hovered) 1.035f else 1f, tween(360, easing = Ui.easeEnter))
    val shape = RoundedCornerShape(4.dp)

    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(4f / 5f)
            .clip(shape),
    ) {
        val w = maxWidth
        val h = maxHeight

        when (archetype) {
            PosterArchetype.Institute -> {
                Box(Modifier.fillMaxSize().background(Color(0xFFE1D8CB))) {
                    // Right graph-paper column (24%)
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .fillMaxHeight()
                            .width(w * 0.24f)
                            .background(Color(0xFFD6C3A4)),
                    )
                    // Album cover on left (63% x 80%)
                    Box(
                        Modifier
                            .offset(x = w * 0.07f, y = h * 0.10f)
                            .size(w * 0.63f, h * 0.80f)
                            .border(1.dp, Color(0x40141413))
                            .clip(RoundedCornerShape(0.dp)),
                    ) {
                        CoverImage(
                            source = coverUrl,
                            modifier = Modifier.fillMaxSize().graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                            },
                            radius = 0.dp,
                            icon = "album",
                            crop = true,
                        )
                        // Subtle warm parchment editorial tint
                        Box(Modifier.fillMaxSize().background(Color(0x28A08B70)))
                    }
                    // Graph-paper grid + architectural drafting curves
                    Canvas(Modifier.fillMaxSize()) {
                        val stripX = size.width * 0.76f
                        val gridStep = 14.dp.toPx()
                        val gridColor = Color(0x3D4A3A2A)
                        var x = stripX
                        while (x < size.width) {
                            drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), 1f)
                            x += gridStep
                        }
                        var y = 0f
                        while (y < size.height) {
                            drawLine(gridColor, Offset(stripX, y), Offset(size.width, y), 1f)
                            y += gridStep
                        }
                        drawLine(Color(0x47141413), Offset(stripX, 0f), Offset(stripX, size.height), 1.dp.toPx())
                        drawLine(Color(0x38141413), Offset(0f, size.height * 0.10f), Offset(stripX, size.height * 0.10f), 1f)
                        drawLine(Color(0x38141413), Offset(0f, size.height * 0.90f), Offset(stripX, size.height * 0.90f), 1f)
                        val p1 = Path().apply {
                            moveTo(size.width * 0.76f, size.height * 0.165f)
                            cubicTo(size.width * 0.90f, size.height * 0.205f, size.width * 0.925f, size.height * 0.435f, size.width * 0.837f, size.height * 0.535f)
                            cubicTo(size.width * 0.762f, size.height * 0.620f, size.width * 0.931f, size.height * 0.685f, size.width * 0.987f, size.height * 0.890f)
                        }
                        drawPath(p1, Color(0xFF141413), style = Stroke(1.3.dp.toPx()))
                        val p2 = Path().apply {
                            moveTo(size.width * 0.862f, 0f)
                            cubicTo(size.width * 0.787f, size.height * 0.15f, size.width * 0.993f, size.height * 0.32f, size.width * 0.893f, size.height * 0.51f)
                            cubicTo(size.width * 0.806f, size.height * 0.675f, size.width * 0.943f, size.height * 0.795f, size.width * 0.856f, size.height)
                        }
                        drawPath(p2, Color(0xA6141413), style = Stroke(1.dp.toPx()))
                    }
                }
            }

            PosterArchetype.Constitution -> {
                Box(Modifier.fillMaxSize().background(Color(0xFFF8F6EE))) {
                    // Ivory dot-grid
                    Canvas(Modifier.fillMaxSize()) {
                        val step = 14.dp.toPx()
                        val dotColor = Color(0x38141413)
                        var y = step / 2f
                        while (y < size.height) {
                            var x = step / 2f
                            while (x < size.width) {
                                drawCircle(dotColor, 1.dp.toPx(), Offset(x, y))
                                x += step
                            }
                            y += step
                        }
                    }
                    // Centered circular album disc at bottom
                    val discSize = w * 0.86f
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .offset(y = h * 0.06f)
                            .size(discSize)
                            .clip(CircleShape)
                            .border(1.5.dp, Color(0xFF141413), CircleShape),
                    ) {
                        CoverImage(
                            source = coverUrl,
                            modifier = Modifier.fillMaxSize().graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                            },
                            radius = discSize / 2,
                            icon = "album",
                            crop = true,
                        )
                    }
                    // Ochre-yellow translucent right half overlay
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .fillMaxHeight()
                            .width(w * 0.50f)
                            .background(Color(0x88F4D873)),
                    )
                    // Compass center line & concentric rings
                    Canvas(Modifier.fillMaxSize()) {
                        val cx = size.width * 0.5f
                        val cy = size.height * 0.72f
                        drawLine(Color(0x38141413), Offset(cx, 0f), Offset(cx, size.height), 1.dp.toPx())
                        drawCircle(Color(0xFF141413), size.width * 0.46f, Offset(cx, cy), style = Stroke(1.2.dp.toPx()))
                        drawCircle(
                            Color(0x8C141413),
                            size.width * 0.50f,
                            Offset(cx, cy),
                            style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 10f))),
                        )
                    }
                }
            }

            PosterArchetype.Rsp -> {
                Box(Modifier.fillMaxSize().background(Color(0xFF191918))) {
                    // Right 73% dark editorial cover
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .fillMaxHeight()
                            .width(w * 0.73f)
                            .clip(RoundedCornerShape(0.dp)),
                    ) {
                        CoverImage(
                            source = coverUrl,
                            modifier = Modifier.fillMaxSize().graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                            },
                            radius = 0.dp,
                            icon = "album",
                            crop = true,
                        )
                        Box(
                            Modifier.fillMaxSize().background(
                                Brush.radialGradient(
                                    0f to Color(0x18FFFFFF),
                                    0.72f to Color(0x55141413),
                                ),
                            ),
                        )
                    }
                    // Signature vibrant leaf-green vertical bar (27%)
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .fillMaxHeight()
                            .width(w * 0.27f)
                            .background(Color(0xFF489D51)),
                    )
                }
            }

            PosterArchetype.Safety -> {
                Box(Modifier.fillMaxSize().background(Color(0xFF2B2723))) {
                    CoverImage(
                        source = coverUrl,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            scaleX = zoom
                            scaleY = zoom
                        },
                        radius = 0.dp,
                        icon = "album",
                        crop = true,
                    )
                    // 7 signature geometric architectural blocks
                    Canvas(Modifier.fillMaxSize()) {
                        fun block(lx: Float, ty: Float, bw: Float, bh: Float, color: Color) {
                            drawRect(
                                color = color,
                                topLeft = Offset(size.width * lx, size.height * ty),
                                size = Size(size.width * bw, size.height * bh),
                            )
                        }
                        block(0.22f, 0.13f, 0.42f, 0.15f, Color(0xFFB4CDC7))
                        block(0.64f, 0.00f, 0.36f, 0.13f, Color(0xFFB4CDC7))
                        block(0.64f, 0.13f, 0.36f, 0.15f, Color(0xFF818785))
                        block(0.00f, 0.28f, 0.22f, 0.15f, Color(0xFF5A94C9))
                        block(0.64f, 0.28f, 0.36f, 0.34f, Color(0xFF6499CC))
                        block(0.00f, 0.62f, 0.22f, 0.22f, Color(0xFF838A8C))
                        block(0.28f, 0.84f, 0.72f, 0.16f, Color(0xFFB5CDC7))
                    }
                }
            }
        }
    }
}

/**
 * 位于卡片横行左/右末端的垂直居中翻页箭头按钮，替代原先占据行底右下角的分页条。
 */
@Composable
internal fun AnthropicRowEdgeArrow(
    direction: Int, // -1 = left (<), +1 = right (>)
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = anthropicPalette()
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val bg = if (hovered) p.fgPrimary else p.bgPrimary.copy(alpha = 0.90f)
    val fg = if (hovered) p.bgPrimary else p.fgPrimary
    val strokeColor = if (hovered) p.fgPrimary else p.btnSecondaryBorder

    Box(
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, strokeColor, CircleShape)
            .hoverable(hover)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(14.dp)) {
            val sw = 1.7.dp.toPx()
            val cy = size.height / 2f
            val dx = size.width * 0.22f
            val dy = size.height * 0.30f
            val cx = size.width / 2f
            if (direction < 0) {
                drawLine(fg, Offset(cx + dx, cy - dy), Offset(cx - dx, cy), sw, StrokeCap.Round)
                drawLine(fg, Offset(cx - dx, cy), Offset(cx + dx, cy + dy), sw, StrokeCap.Round)
            } else {
                drawLine(fg, Offset(cx - dx, cy - dy), Offset(cx + dx, cy), sw, StrokeCap.Round)
                drawLine(fg, Offset(cx + dx, cy), Offset(cx - dx, cy + dy), sw, StrokeCap.Round)
            }
        }
    }
}
