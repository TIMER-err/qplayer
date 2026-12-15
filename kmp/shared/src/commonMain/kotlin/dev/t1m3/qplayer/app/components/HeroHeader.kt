package dev.t1m3.qplayer.app.components

import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.*
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.sp
import dev.t1m3.qplayer.app.LocalClaudeDesign
import dev.t1m3.qplayer.app.design.claudeMono
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import kotlin.math.roundToInt

/**
 * The deterministic height of a [HeroHeader] at [width] (QML `preferredHeight`), for
 * `VirtualSongList(headerHeight = …)` before the header exists:
 * compact (< 600 dp) topInset + 8 + 148 + 18 + textBand + 16 + 40 + 24, where textBand
 * reserves two title lines (round(26·1.3) each) + 24 for a subtitle + 20 for a meta line;
 * wide topInset + 8 + 200 + 32.
 */
fun heroHeaderHeight(width: Dp, subtitle: String, meta: String, topInset: Dp = Ui.headerHeight): Dp {
    val compact = width < Ui.compactMax
    val cover = if (compact) Ui.heroCoverCompact else Ui.heroCoverWide
    return if (compact) {
        topInset + 8.dp + cover + 18.dp + heroTextBand(true, subtitle, meta) + 16.dp + Ui.iconButton + 24.dp
    } else {
        topInset + 8.dp + cover + 32.dp
    }
}

private fun heroTextBand(compact: Boolean, subtitle: String, meta: String): Dp {
    val titleSize = if (compact) Ui.textTitle1.value else Ui.textDisplay.value
    val titleLine = (titleSize * 1.3f).roundToInt()
    return (titleLine * 2 + (if (subtitle.isNotEmpty()) 24 else 0) + (if (meta.isNotEmpty()) 20 else 0)).dp
}

/**
 * The QML `HeroHeader` of the playlist, album and artist pages: an accent wash fading into
 * the page, a large cover (148 compact / 200 wide, radius 20, or a cropped circle when
 * [round]; glyph 0.32 × cover), the [kind] label (wide only), the bold [title] (26 / 32 sp,
 * at most two lines), the [subtitle] (accent + bold and clickable when [subtitleLink]),
 * the [meta] line and the 40 dp [actions] row (8 dp spacing).
 *
 * Wide: text left-aligned 28 right of the cover, bottom-aligned 18 above the action row,
 * which sits on the cover's bottom edge. Compact (< 600 dp): everything centred under the
 * cover, the text centred in a band reserving two title lines. [topInset] (64) stays free
 * for the overlaid route header. Height = [heroHeaderHeight].
 */
@Composable
fun HeroHeader(
    coverSource: String,
    title: String,
    modifier: Modifier = Modifier,
    coverIcon: String = "album",
    round: Boolean = false,
    kind: String = "",
    subtitle: String = "",
    subtitleLink: Boolean = false,
    meta: String = "",
    topInset: Dp = Ui.headerHeight,
    onSubtitleClick: () -> Unit = {},
    archive: String = "PLAYLIST",
    albumPanel: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = Ui.colors
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = maxWidth
        val compact = width < Ui.compactMax
        val coverSize = if (compact) Ui.heroCoverCompact else Ui.heroCoverWide
        val gutter = Ui.gutter(width)
        val band = heroTextBand(compact, subtitle, meta)
        val height = heroHeaderHeight(width, subtitle, meta, topInset)
        if (LocalClaudeDesign.current) {
            val artSlot = LocalArchiveArtwork.current
            val paper = colors.background
            if (round || archive == "ALBUM") {
                val stacked = compact || albumPanel
                val artwork: @Composable (Modifier) -> Unit = { bounds ->
                    Box(bounds.clip(RoundedCornerShape(8.dp)).background(colors.surfaceSunken)) {
                        CoverImage(coverSource, Modifier.fillMaxSize(), radius = 8.dp, icon = coverIcon, crop = true)
                        artSlot?.invoke(if (round) "ARTIST" else "ALBUM", title, subtitle, Modifier.fillMaxSize())
                    }
                }
                val info: @Composable (Modifier) -> Unit = { bounds ->
                    Column(bounds) {
                        HeroText(kind, title, subtitle, subtitleLink, meta, false, onSubtitleClick)
                        Spacer(Modifier.height(16.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            content = actions,
                        )
                    }
                }
                val bounds = if (albumPanel) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().height(height)
                val padded = bounds.padding(start = gutter, end = gutter, top = if (albumPanel) 0.dp else topInset + 8.dp)
                if (stacked) {
                    Column(padded, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (round) artwork(Modifier.fillMaxWidth().height(coverSize))
                        else artwork(Modifier.size(if (albumPanel) (width - gutter * 2).coerceIn(1.dp, 320.dp) else coverSize))
                        info(Modifier.fillMaxWidth())
                    }
                } else {
                    Row(padded.padding(bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(28.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (round) {
                            info(Modifier.weight(1f))
                            artwork(Modifier.width((width * .40f).coerceAtMost(400.dp)).fillMaxHeight())
                        } else {
                            artwork(Modifier.size(coverSize))
                            info(Modifier.weight(1f))
                        }
                    }
                }
            } else {
                val artwork: @Composable () -> Unit = {
                    Box(Modifier.size(coverSize)) {
                        val shape = RoundedCornerShape(8.dp)
                        Box(Modifier.fillMaxSize().clip(shape).border(1.dp, colors.hairline, shape)) {
                            CoverImage(coverSource, Modifier.fillMaxSize(), radius = 8.dp, crop = true)
                        }
                        BasicText("$archive ARCHIVE", Modifier.align(Alignment.TopStart)
                            .offset(x = 9.dp, y = 3.dp).rotate(-3f).background(paper)
                            .border(1.dp, colors.brandAccent.copy(alpha = 0.45f)).padding(horizontal = 8.dp, vertical = 4.dp),
                            style = uiText(10.sp, color = colors.brandAccent).copy(fontFamily = claudeMono(), letterSpacing = 1.sp))
                    }
                }
                val info: @Composable () -> Unit = {
                    Column(horizontalAlignment = if (compact) Alignment.CenterHorizontally else Alignment.Start) {
                        HeroText("", title, subtitle, subtitleLink, meta, compact, onSubtitleClick)
                        Spacer(Modifier.height(12.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            content = actions,
                        )
                    }
                }
                Box(Modifier.fillMaxWidth().height(height).padding(top = topInset + 8.dp)) {
                    if (compact) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)) { artwork(); info() }
                    else Row(Modifier.fillMaxWidth().padding(horizontal = gutter), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(32.dp)) { artwork(); info() }
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = gutter)
                        .height(1.dp).background(colors.hairline))
                }
            }
            return@BoxWithConstraints
        }
        Layout(
            modifier = Modifier.fillMaxWidth().height(height),
            contents = listOf<@Composable () -> Unit>(
                {
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                0f to colors.accentAlpha(if (colors.dark) 0.30f else 0.18f),
                                0.75f to colors.accentAlpha(if (colors.dark) 0.06f else 0.04f),
                                1f to colors.surfaceAlpha(0f),
                            ),
                        ),
                    )
                },
                {
                    CoverImage(
                        coverSource,
                        Modifier.fillMaxSize(),
                        radius = if (round) coverSize / 2 else Ui.radiusLg,
                        icon = coverIcon,
                        iconSize = (coverSize.value * 0.32f).roundToInt().dp,
                        crop = round,
                        fadeIn = true,
                    )
                },
                { HeroText(kind, title, subtitle, subtitleLink, meta, compact, onSubtitleClick) },
                {
                    Row(
                        Modifier.height(Ui.iconButton),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        content = actions,
                    )
                },
            ),
        ) { (bg, coverM, textM, actionM), constraints ->
            val w = constraints.maxWidth
            val h = height.roundToPx()
            val cover = coverSize.roundToPx()
            val g = gutter.roundToPx()
            val coverX = if (compact) (w - cover) / 2 else g
            val coverY = (topInset + 8.dp).roundToPx()
            val textX = if (compact) g else coverX + cover + 28.dp.roundToPx()
            val textW = (w - textX - g).coerceAtLeast(0)
            val bandPx = band.roundToPx()
            val belowCover = coverY + cover + 18.dp.roundToPx()

            val bgP = bg.first().measure(Constraints.fixed(w, h))
            val coverP = coverM.first().measure(Constraints.fixed(cover, cover))
            val textP = textM.first().measure(Constraints(minWidth = textW, maxWidth = textW))
            val actionP = actionM.first().measure(Constraints(maxWidth = w))
            val actionX = if (compact) (w - actionP.width) / 2 else textX
            val actionY = if (compact) belowCover + bandPx + 16.dp.roundToPx() else coverY + cover - actionP.height
            val textY = if (compact) belowCover + ((bandPx - textP.height) / 2).coerceAtLeast(0)
            else actionY - 18.dp.roundToPx() - textP.height
            layout(w, h) {
                bgP.place(0, 0)
                coverP.place(coverX, coverY)
                textP.place(textX, textY)
                actionP.place(actionX, actionY)
            }
        }
    }
}

@Composable
private fun HeroText(
    kind: String,
    title: String,
    subtitle: String,
    subtitleLink: Boolean,
    meta: String,
    compact: Boolean,
    onSubtitleClick: () -> Unit,
) {
    val colors = Ui.colors
    val align = if (compact) TextAlign.Center else TextAlign.Start
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = if (compact) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        if (!compact && kind.isNotEmpty()) {
            BasicText(
                kind,
                Modifier.fillMaxWidth(),
                style = uiText(Ui.textCaption, bold = true, color = colors.textSecondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
        }
        BasicText(
            title,
            Modifier.fillMaxWidth(),
            style = uiText(if (compact) Ui.textTitle1 else Ui.textDisplay, bold = true, color = colors.textPrimary)
                .copy(textAlign = align),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            BasicText(
                subtitle,
                if (subtitleLink) {
                    Modifier
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onSubtitleClick)
                } else Modifier,
                style = uiText(Ui.textBody, bold = subtitleLink, color = if (subtitleLink) colors.accent else colors.textSecondary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (meta.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            BasicText(
                meta,
                Modifier.fillMaxWidth(),
                style = uiText(Ui.textCaption, color = colors.textTertiary).copy(textAlign = align),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}


val LocalArchiveArtwork = staticCompositionLocalOf<(@Composable (String, String, String, Modifier) -> Unit)?> { null }
