package dev.t1m3.qplayer.app.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.decode.DataSource
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import kotlinx.coroutines.delay
import okio.Path.Companion.toPath
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * The QML `CoverImage`: a rounded cover that shows a glyph placeholder
 * (`surfaceContainerHighest` with [icon] of [iconSize] in onSurfaceVariant) until the art
 * has decoded, then the art clipped to [radius], fitted ([crop] = false) or cropped.
 * A circular cover passes `radius = size / 2` and `crop = true`.
 *
 * [source] is a local file path or a URL (http(s), file, content, data); "" or null shows
 * the placeholder only. [fadeIn] fades the art in over 260 ms OutCubic once decoded.
 * [deferMs] withholds the first load that long, so a grid opening staggers its decodes.
 * Coil decodes at the laid-out size.
 */
@Composable
fun CoverImage(
    source: String?,
    modifier: Modifier = Modifier,
    radius: Dp = 8.dp,
    icon: String = "music_note",
    iconSize: Dp = 26.dp,
    crop: Boolean = false,
    fadeIn: Boolean = false,
    deferMs: Int = 0,
    onReady: ((Boolean) -> Unit)? = null,
) {
    val model: Any? = remember(source) { coverModel(source) }
    CoverImageImpl(model, modifier, radius, icon, iconSize, crop, fadeIn, deferMs, onReady)
}

/** [CoverImage] for the core's encoded cover bytes (`PlaybackState.cover`); null shows the placeholder. */
@Composable
fun CoverImage(
    bytes: ByteArray?,
    modifier: Modifier = Modifier,
    radius: Dp = 8.dp,
    icon: String = "music_note",
    iconSize: Dp = 26.dp,
    crop: Boolean = false,
    fadeIn: Boolean = false,
    deferMs: Int = 0,
) {
    CoverImageImpl(bytes?.takeIf { it.isNotEmpty() }, modifier, radius, icon, iconSize, crop, fadeIn, deferMs)
}

/** Coil data for a cover string: URLs as they are, bare file paths as okio paths. */
internal fun coverModel(source: String?): Any? {
    if (source.isNullOrEmpty()) return null
    val scheme = source.indexOf("://")
    return if (scheme > 0 || source.startsWith("data:")) source else source.toPath()
}

@Composable
private fun CoverImageImpl(
    model: Any?,
    modifier: Modifier,
    radius: Dp,
    icon: String,
    iconSize: Dp,
    crop: Boolean,
    fadeIn: Boolean,
    deferMs: Int,
    onReady: ((Boolean) -> Unit)? = null,
) {
    val shape = remember(radius) { RoundedCornerShape(radius) }
    var deferred by remember { mutableStateOf(deferMs > 0) }
    if (deferred) {
        LaunchedEffect(Unit) {
            delay(deferMs.toLong())
            deferred = false
        }
    }
    val data = if (deferred) null else model
    var loaded by remember(data) { mutableStateOf(false) }
    var failed by remember(data) { mutableStateOf(false) }
    var fromMemoryCache by remember(data) { mutableStateOf(false) }
    if (onReady != null) androidx.compose.runtime.SideEffect { onReady(data == null || loaded || failed) }
    val alpha = if (fadeIn) remember(data) { Animatable(0f) } else null
    if (alpha != null) {
        LaunchedEffect(data, loaded, fromMemoryCache) {
            if (loaded) {
                if (fromMemoryCache) alpha.snapTo(1f)
                else alpha.animateTo(1f, tween(Ui.motionSlow, easing = Ui.easeEnter))
            }
        }
    }
    Box(modifier.clip(shape)) {
        // A decoded image must be the only layer, so the glyph never bleeds through the art.
        if (!loaded) {
            Box(
                Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surfaceContainerHighest, shape),
                contentAlignment = Alignment.Center,
            ) {
                Glyph(icon, size = iconSize, color = MiuixTheme.colorScheme.onSurfaceContainerVariant)
            }
        }
        if (data != null) {
            AsyncImage(
                model = data,
                contentDescription = null,
                modifier = if (alpha != null) {
                    Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }
                } else {
                    Modifier.fillMaxSize()
                },
                contentScale = if (crop) ContentScale.Crop else ContentScale.Fit,
                onState = { state ->
                    when (state) {
                        is AsyncImagePainter.State.Success -> {
                            fromMemoryCache = state.result.dataSource == DataSource.MEMORY_CACHE
                            loaded = true
                            failed = false
                        }
                        is AsyncImagePainter.State.Error -> {
                            loaded = false
                            failed = true
                        }
                        else -> {
                            loaded = false
                            failed = false
                        }
                    }
                },
            )
        }
    }
}
