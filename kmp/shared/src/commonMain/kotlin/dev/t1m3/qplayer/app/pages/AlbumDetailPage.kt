package dev.t1m3.qplayer.app.pages

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import dev.t1m3.qplayer.app.LocalClaudeDesign
import dev.t1m3.qplayer.app.components.SectionHeader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.HeroHeader
import dev.t1m3.qplayer.app.components.IconButtonType
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.VirtualSongList
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.components.heroHeaderHeight
import dev.t1m3.qplayer.app.components.rememberVirtualListState
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.pages.detail.HeaderTapBlocker
import dev.t1m3.qplayer.app.pages.detail.LoadingIndicator
import dev.t1m3.qplayer.app.pages.detail.heroTitleBottom
import dev.t1m3.qplayer.app.pages.detail.listAlpha
import dev.t1m3.qplayer.app.pages.detail.swallowTaps
import dev.t1m3.qplayer.app.pages.detail.titleProgress
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.app.shell.RouteHeader

/**
 * Drill-in album (`AlbumDetailPage.qml`, route `album`): a floating RouteHeader over a
 * VirtualSongList whose header is the hero (cover, name, artist link, year · count, play).
 */
@Composable
fun AlbumDetailPage(host: PageHost, modifier: Modifier = Modifier) {
    LocalIosDetailPages.current?.let { pages ->
        pages.Album(host, modifier)
        return
    }
    val bridge = host.bridge
    val album by bridge.artistAlbum.state.collectDerived { it.album }
    val state = rememberVirtualListState()
    val density = LocalDensity.current
    val loading = album.loading
    LaunchedEffect(loading) { if (loading) state.lazyListState.scrollToItem(0) }

    val trackCount = album.tracks.size
    val artistLinked = album.artistMediaId.isNotEmpty() || album.artistId != 0L
    val songs = if (trackCount > 0) bridge.text("common.songCount", trackCount) else ""
    val heroMeta = if (album.publishYear.isEmpty()) songs
    else album.publishYear + if (songs.isNotEmpty()) " · $songs" else ""
    val openArtist = {
        if (artistLinked) {
            bridge.navigation.openMediaArtist(album.artistMediaId.ifEmpty { album.artistId.toString() })
        }
    }

    BoxWithConstraints(modifier.fillMaxSize().background(Ui.colors.background).swallowTaps()) {
        val width = maxWidth
        val split = LocalClaudeDesign.current && width >= 740.dp
        val showActionIcons = !split && width >= 400.dp
        val heroHeight = heroHeaderHeight(width, album.artistName, heroMeta)
        val progress = if (split) 0f else if (loading) 1f
        else titleProgress(with(density) { state.contentY.toDp() }, heroTitleBottom(width, album.artistName, heroMeta))
        val alpha = listAlpha(loading)

        if (alpha > 0.01f) {
            val header: @Composable () -> Unit = {
                HeroHeader(
                    coverSource = album.coverPath,
                    title = album.name,
                    coverIcon = "album",
                    albumPanel = split,
                    archive = "ALBUM",
                    kind = bridge.text("detail.kind.album"),
                    subtitle = album.artistName,
                    subtitleLink = artistLinked,
                    meta = heroMeta,
                    onSubtitleClick = openArtist,
                ) {
                    MiuixButton(
                        text = bridge.text("list.playAll"),
                        onClick = { bridge.artistAlbum.playAlbumTrack(0) },
                        icon = if (showActionIcons) "play_arrow" else "",
                        type = ButtonType.Filled,
                        enabled = trackCount > 0,
                        cornerRadius = Ui.radiusFull,
                    )
                    if (album.subscriptionAvailable) {
                        val label = bridge.text(if (album.subscribed) "album.unsubscribe" else "album.subscribe")
                        val icon = if (album.subscribed) "bookmark" else "bookmark_border"
                        val toggle = Modifier.semantics { toggleableState = ToggleableState(album.subscribed) }
                        if (showActionIcons) {
                            MiuixButton(
                                text = label,
                                onClick = bridge.artistAlbum::toggleAlbumSubscription,
                                modifier = toggle,
                                icon = icon,
                                type = if (album.subscribed) ButtonType.Filled else ButtonType.FilledTonal,
                                enabled = album.subscriptionEnabled,
                                cornerRadius = Ui.radiusFull,
                            )
                        } else {
                            GlyphIconButton(
                                icon, bridge.artistAlbum::toggleAlbumSubscription,
                                modifier = toggle.semantics { contentDescription = label },
                                type = if (album.subscribed) IconButtonType.Filled else IconButtonType.FilledTonal,
                                enabled = album.subscriptionEnabled,
                            )
                        }
                    }
                }

            }
            val tracks: @Composable (Modifier) -> Unit = { bounds ->
                VirtualSongList(
                    bridge = bridge,
                    songs = album.tracks,
                    modifier = bounds,
                    state = state,
                    header = if (split) null else header,
                    headerHeight = if (split) 0.dp else heroHeight + 8.dp,
                    bottomContentInset = host.bottomContentInset + 8.dp,
                    rowInset = if (split) 12.dp else Ui.gutter(width),
                    scrollBarTopInset = if (split) 0.dp else Ui.headerHeight,
                    onActivated = { bridge.artistAlbum.playAlbumTrack(it) },
                )
            }
            val content = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }
            if (split) {
                Row(content.padding(top = Ui.headerHeight + 8.dp, end = Ui.gutter(width))) {
                    Column(Modifier.width((width * .36f).coerceIn(240.dp, 368.dp))
                        .verticalScroll(rememberScrollState()).padding(bottom = host.bottomContentInset)) {
                        header()
                    }
                    Column(Modifier.weight(1f)) {
                        SectionHeader(bridge.text("artist.allSongs"), Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(40.dp))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Ui.colors.hairline))
                        tracks(Modifier.fillMaxSize())
                    }
                }
            } else tracks(content)
        }

        if (loading) LoadingIndicator(Modifier.align(Alignment.Center))

        Box(Modifier.align(Alignment.TopStart)) {
            HeaderTapBlocker()
            RouteHeader(
                title = album.name,
                onBack = host::popPage,
                titleOpacity = progress,
                elevated = !loading && progress > 0.01f,
            )
        }
    }
}
