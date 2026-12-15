package dev.t1m3.qplayer.app.pages

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import dev.t1m3.qplayer.app.shell.PageHost

interface IosDetailPages {
    @Composable fun Artist(host: PageHost, modifier: Modifier)

    @Composable fun Album(host: PageHost, modifier: Modifier)
}

val LocalIosDetailPages = staticCompositionLocalOf<IosDetailPages?> { null }
