package dev.t1m3.qplayer.desktop.kmp.ios

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** Share the artist header's colour fade across iOS artwork pages. */
internal fun iosArtistArtworkGradient(page: Color): Brush = Brush.verticalGradient(
    0f to page.copy(alpha = .15f), .38f to Color.Transparent,
    .65f to page.copy(alpha = .28f), .87f to page.copy(alpha = .85f),
    1f to page)

