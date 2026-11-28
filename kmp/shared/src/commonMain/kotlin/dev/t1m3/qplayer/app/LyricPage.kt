package dev.t1m3.qplayer.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.ExpandMore
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Lyric page open progress, playback fraction and wide-layout ease, read by the chrome every frame. */
@Stable
class LyricMotion {
    var slide by mutableFloatStateOf(0f)
    var progress by mutableFloatStateOf(0f)
    var fullWidth by mutableFloatStateOf(0f)
}

/**
 * How a platform draws the lyric page body under the shared chrome.
 *
 * @param drivesMotion true when [content] animates the open/close slide itself and
 *   writes it to [LyricMotion] every frame (the desktop Skia compositor). Otherwise
 *   the page eases the slide and derives the progress from the playback snapshot.
 */
class LyricScene(
    val drivesMotion: Boolean,
    val content: @Composable (state: PlaybackState, bridge: PlayerBridge, motion: LyricMotion) -> Unit,
)

/** Pure-Compose lyric body: blurred cover backdrop and a line list that follows playback. */
val ComposeLyricScene = LyricScene(drivesMotion = false) { state, bridge, motion ->
    ComposeLyricBody(state, bridge, motion)
}

/**
 * Lyric page geometry shared by the chrome and every scene, in dp. Mirrors the
 * desktop compositor's column: portrait reserves a [TITLE_BAND] on top and a
 * [TRANSPORT_BAND] at the bottom; landscape puts the column on the right half, or
 * across the page above a [FULL_WIDTH_BAND] in the wide layout.
 */
internal object LyricGeometry {
    val TITLE_BAND: Dp = 144.dp
    val TRANSPORT_BAND: Dp = 136.dp
    val FULL_WIDTH_BAND: Dp = 152.dp
    val LANDSCAPE_TOP: Dp = 24.dp
    val LANDSCAPE_BOTTOM: Dp = 24.dp
    val COLUMN_PAD: Dp = 28.dp
}

@Composable
fun LyricPage(state: PlaybackState, bridge: PlayerBridge, scene: LyricScene) {
    val motion = remember { LyricMotion() }
    if (!scene.drivesMotion) {
        val slide by animateFloatAsState(if (state.lyricsOpen) 1f else 0f, tween(durationMillis = 420))
        motion.slide = slide
        motion.progress = if (state.durationMs > 0) state.positionMs.toFloat() / state.durationMs else 0f
        if (slide <= 0.001f && !state.lyricsOpen) return
    }
    // While open, the page is a pointer-input node over the whole window, so the
    // queue underneath is never hit. It must not consume anything: a parent that
    // consumes in the Main pass makes every child click see its gesture as taken
    // in the Final pass and cancel.
    val blockInput = if (!state.lyricsOpen) Modifier else Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent()
        }
    }
    Box(Modifier.fillMaxSize().then(blockInput)) {
        scene.content(state, bridge, motion)
        LyricChrome(state, bridge, motion)
    }
}

/** Smoothstep of the open progress, the curve the desktop compositor slides with. */
internal fun lyricEase(slide: Float): Float = slide * slide * (3f - 2f * slide)

@Composable
private fun ComposeLyricBody(state: PlaybackState, bridge: PlayerBridge, motion: LyricMotion) {
    val colors = MiuixTheme.colorScheme
    val cover = rememberCoverBitmap(state.cover)
    BoxWithConstraints(
        Modifier.fillMaxSize().graphicsLayer {
            translationY = (1f - lyricEase(motion.slide)) * size.height
        },
    ) {
        Box(Modifier.fillMaxSize().background(colors.surface))
        if (cover != null) {
            Image(
                bitmap = cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(72.dp).graphicsLayer { alpha = 0.55f },
            )
        }
        if (state.lyrics.isEmpty()) return@BoxWithConstraints
        val landscape = maxWidth > maxHeight
        val top = if (landscape) LyricGeometry.LANDSCAPE_TOP else LyricGeometry.TITLE_BAND
        val bottom = if (landscape) LyricGeometry.LANDSCAPE_BOTTOM else LyricGeometry.TRANSPORT_BAND
        val left = if (landscape) maxWidth / 2 else 0.dp
        val columnHeight = maxHeight - top - bottom
        val listState = rememberLazyListState()
        // Keep the sung line about a third down the column, where the desktop renderer holds it.
        val anchor = with(androidx.compose.ui.platform.LocalDensity.current) { (columnHeight * 0.35f).roundToPx() }
        LaunchedEffect(state.lyricIndex, state.lyrics) {
            if (state.lyricIndex >= 0) listState.animateScrollToItem(state.lyricIndex, -anchor)
        }
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(vertical = columnHeight / 2),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.statusBars)
                .offset(x = left, y = top)
                .width(maxWidth - left)
                .height(columnHeight)
                .padding(horizontal = LyricGeometry.COLUMN_PAD),
        ) {
            itemsIndexed(state.lyrics) { index, row ->
                val current = index == state.lyricIndex
                Column(
                    Modifier.fillMaxWidth().clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { bridge.seek(row.startMs) },
                ) {
                    Text(
                        text = row.text,
                        color = colors.onSurface.copy(alpha = if (current) 1f else 0.42f),
                        style = MiuixTheme.textStyles.title3,
                        fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                    )
                    if (row.translation.isNotEmpty()) {
                        Text(
                            text = row.translation,
                            color = colors.onSurface.copy(alpha = if (current) 0.8f else 0.34f),
                            style = MiuixTheme.textStyles.body2,
                        )
                    }
                }
            }
        }
    }
}

/** Title, cover, progress and transport over the lyric body, laid out like the compositor expects. */
@Composable
private fun LyricChrome(state: PlaybackState, bridge: PlayerBridge, motion: LyricMotion) {
    val colors = MiuixTheme.colorScheme
    val cover = rememberCoverBitmap(state.cover)
    val positionMs = if (state.durationMs > 0) (motion.progress * state.durationMs).toLong() else state.positionMs
    val coverOnly = state.lyrics.isEmpty()
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .graphicsLayer { translationY = (1f - lyricEase(motion.slide)) * size.height }
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        val landscape = maxWidth > maxHeight
        // Landscape cover column: the left half beside the lyrics, the whole page without them.
        val coverColumnWidth = if (coverOnly) maxWidth else maxWidth / 2
        val coverSize = minOf(coverColumnWidth - 96.dp, maxHeight - 280.dp).coerceAtLeast(120.dp)
        val fullWidth = landscape && !coverOnly && motion.fullWidth >= 0.5f
        when {
            fullWidth -> Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().height(LyricGeometry.FULL_WIDTH_BAND)
                    .padding(horizontal = 32.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CoverArt(cover, Modifier.size(56.dp))
                    TrackTitle(state, Modifier.weight(1f).padding(start = 16.dp), colors.onSurface)
                    TransportButtons(state.playing, bridge, colors.onSurface, iconSize = 28.dp, spacing = 12.dp)
                }
                PlaybackProgress(positionMs, state.durationMs, bridge, colors.onSurfaceVariantSummary)
            }
            landscape -> Column(
                Modifier.align(if (coverOnly) Alignment.Center else Alignment.CenterStart)
                    .width(coverColumnWidth).fillMaxHeight()
                    .padding(horizontal = 48.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CoverArt(cover, Modifier.size(coverSize))
                Spacer(Modifier.height(28.dp))
                TrackTitle(state, Modifier.width(coverSize), colors.onSurface)
                Spacer(Modifier.height(12.dp))
                PlaybackProgress(positionMs, state.durationMs, bridge, colors.onSurfaceVariantSummary, Modifier.width(coverSize))
                TransportButtons(state.playing, bridge, colors.onSurface, iconSize = 32.dp, spacing = 20.dp)
            }
            else -> {
                Row(
                    Modifier.align(Alignment.TopStart).fillMaxWidth().height(LyricGeometry.TITLE_BAND)
                        .padding(start = 72.dp, end = 24.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CoverArt(cover, Modifier.size(64.dp))
                    TrackTitle(state, Modifier.weight(1f).padding(start = 16.dp), colors.onSurface)
                }
                if (coverOnly) {
                    CoverArt(
                        cover,
                        Modifier.align(Alignment.Center).fillMaxWidth(0.72f).aspectRatio(1f),
                    )
                }
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(LyricGeometry.TRANSPORT_BAND)
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    PlaybackProgress(positionMs, state.durationMs, bridge, colors.onSurfaceVariantSummary)
                    TransportButtons(state.playing, bridge, colors.onSurface, iconSize = 32.dp, spacing = 20.dp)
                }
            }
        }
        IconButton(
            onClick = { bridge.setLyricsOpen(false) },
            modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
        ) {
            Icon(MiuixIcons.ExpandMore, contentDescription = bridge.text("common.close"), tint = colors.onSurface)
        }
    }
}

@Composable
private fun TrackTitle(state: PlaybackState, modifier: Modifier, color: Color) {
    Column(modifier) {
        Text(
            text = state.title,
            color = color,
            style = MiuixTheme.textStyles.title4,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (state.artist.isNotEmpty()) {
            Text(
                text = state.artist,
                color = color.copy(alpha = 0.7f),
                style = MiuixTheme.textStyles.body2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun CoverArt(cover: ImageBitmap?, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    if (cover == null) {
        Box(modifier.clip(shape).background(MiuixTheme.colorScheme.surfaceContainerHigh))
    } else {
        Image(cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier.clip(shape))
    }
}

/** Decodes the core's encoded cover off the UI thread; keyed by array identity. */
@Composable
internal fun rememberCoverBitmap(bytes: ByteArray?): ImageBitmap? {
    val bitmap by produceState<ImageBitmap?>(null, bytes) {
        value = if (bytes == null) null else withContext(Dispatchers.Default) {
            runCatching { bytes.decodeToImageBitmap() }.getOrNull()
        }
    }
    return bitmap
}
