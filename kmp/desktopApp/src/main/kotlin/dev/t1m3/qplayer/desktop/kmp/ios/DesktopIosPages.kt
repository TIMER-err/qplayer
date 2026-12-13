package dev.t1m3.qplayer.desktop.kmp.ios

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import coil3.compose.AsyncImage
import dev.t1m3.qplayer.app.bridge.*
import dev.t1m3.qplayer.app.components.*
import dev.t1m3.qplayer.app.design.IosPagePalette
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.pages.IosDetailPages
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.artwork.AppleMotionArtwork
import dev.t1m3.qplayer.desktop.kmp.artwork.*
import dev.t1m3.qplayer.store.AppDirs
import dev.t1m3.qplayer.store.StorageFiles
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.*

private fun inkOn(color: Color) = if (color.luminance() > .179f) Color.Black else Color.White

private fun year(ms: Long) =
    if (ms <= 0) "" else Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).year.toString()

private fun date(ms: Long) =
    if (ms <= 0) ""
    else
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

private fun duration(ms: Long) = if (ms <= 0) "" else "%d:%02d".format(ms / 60000, ms / 1000 % 60)

private fun norm(s: String) = AppleMotionArtwork.normalize(s)

private val singleSuffix =
    Regex("""(?:^|[\s(（\[\-])(?:single|ep)\s*[)）\]]?$""", RegexOption.IGNORE_CASE)

@Composable
private fun Label(
    s: String,
    ink: Color,
    size: Int,
    modifier: Modifier = Modifier,
    bold: Boolean = false,
    lines: Int = 1,
) {
    BasicText(
        s,
        modifier,
        style =
            TextStyle(
                color = ink,
                fontSize = size.sp,
                lineHeight = (size * 1.32f).sp,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            ),
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Action(
    icon: String,
    label: String,
    ink: Color,
    bg: Color,
    diameter: Dp = 34.dp,
    enabled: Boolean = true,
    click: () -> Unit,
) {
    Box(
        Modifier.size(diameter)
            .clip(CircleShape)
            .background(bg)
            .clickable(enabled = enabled, role = Role.Button, onClick = click)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Glyph(icon, size = diameter * .52f, color = ink.copy(alpha = if (enabled) 1f else .35f))
    }
}

@Composable
private fun Section(s: String, ink: Color) =
    Label(s, ink, 18, Modifier.padding(bottom = 10.dp), bold = true)

@Composable
private fun <T> lookup(key: Any?, load: suspend () -> T?): T? =
    key(key) {
        produceState<T?>(null) {
                try {
                    value = withContext(Dispatchers.IO) { load() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    java.util.logging.Logger.getLogger("QPlayer.artwork").fine(e.toString())
                }
            }
            .value
    }

internal class DesktopIosPages(private val openUrl: (String) -> Unit) : IosDetailPages {
    // Artist -> provider album navigation keeps its checked Apple ID, without mixing provider ID
    // spaces.
    private val albumLinks =
        object : LinkedHashMap<Pair<String, String>, String>(64, .75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<Pair<String, String>, String>?
            ) = size > 128
        }

    @Composable
    override fun Artist(host: PageHost, modifier: Modifier) {
        val bridge = host.bridge
        val artist by bridge.artistAlbum.state.collectDerived { it.artist }
        val nav by
            bridge.navigation.state.collectDerived {
                it.openSourceArtistId.ifBlank { it.openArtistId.toString() }
            }
        key(nav, artist.name) {
            val info = lookup(artist.name) { DesktopEditorial.artist(artist.name) }
            val open: (AlbumItem, EditorialTile?) -> Unit = { album, tile ->
                if (tile != null) albumLinks[norm(artist.name) to norm(album.name)] = tile.url
                bridge.navigation.openMediaAlbum(album.id)
            }
            ArtistPage(host, artist, info, modifier, open, openUrl)
        }
    }

    @Composable
    override fun Album(host: PageHost, modifier: Modifier) {
        val bridge = host.bridge
        val album by bridge.artistAlbum.state.collectDerived { it.album }
        val nav by
            bridge.navigation.state.collectDerived {
                it.openSourceAlbumId.ifBlank { it.openAlbumId.toString() }
            }
        key(nav, album.name, album.artistName) {
            val known = albumLinks[norm(album.artistName) to norm(album.name)]
            val info =
                lookup(Triple(album.name, album.artistName, known)) {
                    DesktopEditorial.album(album.name, album.artistName, known)
                }
            AlbumPage(host, album, info, modifier)
        }
    }
}

@Composable
internal fun ArtistPage(
    host: PageHost,
    artist: ArtistDetailState,
    info: ArtistEditorial?,
    modifier: Modifier,
    open: (AlbumItem, EditorialTile?) -> Unit,
    openUrl: (String) -> Unit,
) {
    val b = host.bridge
    val page = IosPagePalette.Artist.background
    val ink = Color.White
    val releases =
        remember(artist.albums) {
            artist.albums.distinctBy { it.id }.sortedByDescending { it.publishTimeMs }
        }
    val refs =
        remember(info) {
            (info?.featured.orEmpty() + info?.albums.orEmpty() + info?.singles.orEmpty())
                .associateBy { norm(it.name) }
        }
    val singles =
        remember(releases, info) {
            val singleNames = info?.singles.orEmpty().map { norm(it.name) }.toSet()
            val fullNames = info?.albums.orEmpty().map { norm(it.name) }.toSet()
            releases.filter {
                norm(it.name) in singleNames ||
                    (norm(it.name) !in fullNames &&
                        (singleSuffix.containsMatchIn(it.name) || it.trackCount in 1..3))
            }
        }
    val albums = remember(releases, singles) { releases - singles.toSet() }
    val featured =
        remember(info, albums, artist.songs) {
            val byName = albums.associateBy { norm(it.name) }
            val picks = info?.featured.orEmpty().mapNotNull { byName[norm(it.name)] }
            picks.ifEmpty {
                artist.songs.mapNotNull { byName[norm(it.album)] }.distinctBy { it.id }.take(3)
            }
        }
    var bio by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    val allTracks = expanded && artist.supportsAllSongs && artist.allSongs.isNotEmpty()
    val songs = if (allTracks) artist.allSongs else artist.songs

    BoxWithConstraints(modifier.fillMaxSize().background(page)) {
        val gutter = (maxWidth * .019f).coerceIn(16.dp, 40.dp)
        val wide = maxWidth >= 740.dp
        val rankingColumns = if (maxWidth >= 1250.dp) 3 else if (wide) 2 else 1
        val cols = (maxWidth / 190.dp).toInt().coerceIn(2, 6)
        val inner = maxWidth - gutter * 2
        val hero = (maxHeight * .60f).coerceIn(250.dp, 720.dp)
        val tile = (inner - 16.dp * (cols - 1)) / cols
        val visibleSongs = if (expanded) songs else songs.take(rankingColumns * 3)
        val play: (Int) -> Unit = {
            if (allTracks) b.artistAlbum.playArtistAllSong(it) else b.artistAlbum.playArtistSong(it)
        }
        val list = rememberLazyListState()
        ScrollBarLazyColumn(
            Modifier.fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(bottom = host.bottomContentInset + 22.dp),
        ) {
            item("hero") {
                Box(Modifier.fillMaxWidth().height(hero)) {
                    val art = info?.artwork
                    val img =
                        art?.preview
                            .orEmpty()
                            .ifBlank { art?.image.orEmpty() }
                            .ifBlank { artist.coverPath }
                    if (img.isNotBlank())
                        CoverImage(img, Modifier.fillMaxSize(), radius = 0.dp, crop = true)
                    if (!art?.video.isNullOrBlank())
                        key(art!!.video) {
                            MotionArtworkVideo(true, Modifier.fillMaxSize(), 960, 540) {
                                listOf(art.video)
                            }
                        }
                    Box(Modifier.fillMaxSize().background(iosArtistArtworkGradient(page)))
                    Column(
                        Modifier.align(Alignment.BottomCenter).padding(bottom = if (wide) 22.dp else 18.dp),
                        verticalArrangement = Arrangement.spacedBy(if (wide) 20.dp else 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val logo = art?.logo.orEmpty()
                        var ready by remember(logo) { mutableStateOf(false) }
                        Box(
                            Modifier.height((hero * .19f).coerceIn(48.dp, 90.dp))
                                .widthIn(max = 320.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (!ready) Label(artist.name, ink, if (wide) 48 else 36, bold = true)
                            if (logo.isNotEmpty())
                                AsyncImage(
                                    logo,
                                    artist.name,
                                    Modifier.fillMaxHeight().width(300.dp),
                                    contentScale = ContentScale.Fit,
                                    onSuccess = { ready = true },
                                    onError = { ready = false },
                                )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (wide) 18.dp else 14.dp),
                        ) {
                            Action(
                                "info",
                                b.text("detail.bio"),
                                ink,
                                ink.copy(alpha = .12f),
                                enabled = artist.briefDesc.isNotBlank(),
                            ) {
                                bio = !bio
                            }
                            Action(
                                "play_arrow",
                                b.text("detail.playTop"),
                                page,
                                ink,
                                if (wide) 56.dp else 48.dp,
                                artist.songs.isNotEmpty(),
                            ) {
                                b.artistAlbum.playArtistSong(0)
                            }
                            ArtistBookmark(artist.name, b.text("ios.artistBookmark"), ink)
                        }
                    }
                }
            }
            if (bio)
                item("bio") {
                    Label(
                        artist.briefDesc,
                        ink,
                        14,
                        Modifier.padding(horizontal = gutter, vertical = 14.dp),
                        lines = Int.MAX_VALUE,
                    )
                }
            item("overview") {
                val latest = releases.firstOrNull()
                Column(Modifier.padding(horizontal = gutter, vertical = 14.dp)) {
                    val heading: @Composable () -> Unit = {
                        RankingTitle(
                            b,
                            ink,
                            expanded,
                            songs.size > rankingColumns * 3 || artist.supportsAllSongs,
                        ) {
                            expanded = !expanded
                        }
                    }
                    val preview: @Composable () -> Unit = {
                        if (!expanded)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                repeat(rankingColumns) { col ->
                                    Column(Modifier.weight(1f)) {
                                        repeat(3) { row ->
                                            val idx = col * 3 + row
                                            visibleSongs.getOrNull(idx)?.let {
                                                ChartRow(b, it, ink) { play(idx) }
                                            }
                                        }
                                    }
                                }
                            }
                    }
                    if (wide && latest != null)
                        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                            Column(Modifier.width((inner * .245f).coerceAtMost(540.dp))) {
                                Latest(b, latest, ink) { open(latest, refs[norm(latest.name)]) }
                            }
                            Column(Modifier.weight(1f)) {
                                heading()
                                preview()
                            }
                        }
                    else {
                        if (latest != null)
                            Latest(b, latest, ink) { open(latest, refs[norm(latest.name)]) }
                        Spacer(Modifier.height(14.dp))
                        heading()
                        preview()
                    }
                }
            }
            if (expanded)
                items((visibleSongs.size + rankingColumns - 1) / rankingColumns) { row ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = gutter),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        repeat(rankingColumns) { col ->
                            val idx = row * rankingColumns + col
                            Box(Modifier.weight(1f)) {
                                visibleSongs.getOrNull(idx)?.let { song ->
                                    ChartRow(b, song, ink) { play(idx) }
                                }
                            }
                        }
                    }
                }
            if (expanded && artist.songsHasMore)
                item {
                    Label(
                        b.text("ios.more"),
                        ink,
                        14,
                        Modifier.clickable(enabled = !artist.songsLoadingMore) {
                                b.artistAlbum.loadMoreArtistSongs()
                            }
                            .padding(gutter),
                    )
                }
            fun LazyListScope.shelf(id: String, label: String, rows: List<AlbumItem>, size: Dp) {
                if (rows.isEmpty()) return
                item(id) {
                    Column(Modifier.padding(top = 26.dp)) {
                        Box(Modifier.padding(horizontal = gutter)) { Section(label, ink) }
                        ShelfRow(gutter, cols, ink, b.text("ios.previous"), b.text("ios.next")) {
                            items(rows, key = { it.id }) { a ->
                                val ref = refs[norm(a.name)]
                                Tile(
                                    a.name,
                                    if (id == "features")
                                        ref?.detail.orEmpty().ifBlank { year(a.publishTimeMs) }
                                    else year(a.publishTimeMs),
                                    a.cover.ifBlank { ref?.image.orEmpty() },
                                    size,
                                    1f,
                                    ink,
                                    ref?.explicit == true,
                                ) {
                                    open(a, ref)
                                }
                            }
                        }
                    }
                }
            }
            shelf(
                "features",
                b.text("ios.featured"),
                featured,
                (inner * .21f).coerceIn(tile, maxOf(tile, 420.dp)),
            )
            shelf("albums", b.text("detail.kind.album"), albums, tile)
            shelf("singles", b.text("ios.singles"), singles, tile)
            if (!info?.videos.isNullOrEmpty())
                item("videos") {
                    Column(Modifier.padding(top = 26.dp)) {
                        Box(Modifier.padding(horizontal = gutter)) {
                            Section(b.text("ios.videos"), ink)
                        }
                        ShelfRow(
                            gutter,
                            (cols - 1).coerceAtLeast(1),
                            ink,
                            b.text("ios.previous"),
                            b.text("ios.next"),
                        ) {
                            items(info!!.videos, key = { it.url }) { v ->
                                Tile(
                                    v.name,
                                    v.detail,
                                    v.image,
                                    (tile * 1.4f).coerceAtMost(inner),
                                    16f / 9f,
                                    ink,
                                    v.explicit,
                                ) {
                                    openUrl(v.url)
                                }
                            }
                        }
                    }
                }
        }
        val artistUrl = info?.artwork?.id?.let { "https://music.apple.com/artist/$it" }
        Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
            PageActions(
                host,
                artistUrl,
                ink,
                page,
                artist.songs.size,
                b.artistAlbum::playArtistSong,
            )
        }
        Box(Modifier.align(Alignment.TopStart).padding(10.dp)) {
            Action(
                "arrow_back",
                b.text("common.back"),
                Color.White,
                Color.Black.copy(alpha = .42f),
                click = host::popPage,
            )
        }
    }
}

@Composable
private fun ArtistBookmark(name: String, label: String, ink: Color) {
    val file = remember(name) { AppDirs.stateFile("ios-bookmarked-artists.json") }
    var saved by remember(name) { mutableStateOf(false) }
    var loaded by remember(name) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun read() =
        if (java.nio.file.Files.isRegularFile(file))
            com.google.gson.JsonParser.parseString(StorageFiles.readUtf8(file))
                .asJsonArray
                .map { it.asString }
                .toMutableSet()
        else mutableSetOf()
    LaunchedEffect(name) {
        saved = withContext(Dispatchers.IO) { runCatching { name in read() }.getOrDefault(false) }
        loaded = true
    }
    Action(
        if (saved) "star" else "star_border",
        label,
        ink,
        ink.copy(alpha = .12f),
        enabled = loaded && name.isNotBlank(),
    ) {
        loaded = false
        scope.launch {
            try {
                saved =
                    withContext(Dispatchers.IO) {
                        val names = read()
                        val next = names.add(name)
                        if (!next) names.remove(name)
                        StorageFiles.writeUtf8Atomic(
                            file,
                            com.google.gson
                                .JsonArray()
                                .apply { names.forEach { add(it) } }
                                .toString(),
                        )
                        next
                    }
            } finally {
                loaded = true
            }
        }
    }
}

@Composable
private fun Latest(b: PlayerBridge, a: AlbumItem, ink: Color, click: () -> Unit) {
    Section(b.text("ios.latest"), ink)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = click),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverImage(a.cover, Modifier.size(90.dp), radius = 6.dp, crop = true)
        Column {
            Label(date(a.publishTimeMs), ink.copy(alpha = .65f), 11)
            Label(a.name, ink, 14, bold = true, lines = 2)
            if (a.trackCount > 0)
                Label(b.text("common.songCount", a.trackCount), ink.copy(alpha = .7f), 12)
        }
    }
}

@Composable
private fun RankingTitle(
    b: PlayerBridge,
    ink: Color,
    expanded: Boolean,
    canExpand: Boolean,
    click: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clickable(enabled = canExpand, onClick = click),
    ) {
        Label(b.text("ios.topSongs"), ink, 18, bold = true)
        if (canExpand)
            Glyph(if (expanded) "expand_less" else "chevron_right", size = 20.dp, color = ink)
    }
}

@Composable
private fun ChartRow(b: PlayerBridge, song: SongItem, ink: Color, play: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(47.dp).clickable(onClick = play),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverImage(song.cover, Modifier.size(34.dp), radius = 4.dp, crop = true)
        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
            Label(song.title, ink, 13)
            Label(song.album, ink.copy(alpha = .66f), 11)
        }
        SongMore(b, song, ink)
    }
}

@Composable
private fun SongMore(b: PlayerBridge, s: SongItem, ink: Color) {
    var menu by remember(s.key) { mutableStateOf(false) }
    Box {
        Action(
            "more_horiz",
            b.text("ios.more"),
            ink,
            Color.Transparent,
            30.dp,
            enabled = s.menuEnabled,
        ) {
            menu = true
        }
        SongContextMenu(b, s, menu, { menu = false })
    }
}

@Composable
private fun Tile(
    name: String,
    sub: String,
    image: String,
    size: Dp,
    aspect: Float,
    ink: Color,
    explicit: Boolean,
    click: () -> Unit,
) {
    Column(Modifier.width(size).clickable(onClick = click)) {
        CoverImage(image, Modifier.fillMaxWidth().aspectRatio(aspect), radius = 6.dp, crop = true)
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(name, ink, 13, Modifier.weight(1f), bold = true)
            if (explicit) Badge(ink)
        }
        if (sub.isNotBlank()) Label(sub, ink.copy(alpha = .68f), 12, lines = 2)
    }
}

@Composable
private fun Badge(ink: Color) =
    Label(
        "E",
        ink,
        9,
        Modifier.background(ink.copy(alpha = .13f), RoundedCornerShape(2.dp))
            .padding(horizontal = 3.dp),
        bold = true,
    )

@Composable
internal fun AlbumPage(
    host: PageHost,
    album: AlbumDetailState,
    info: AlbumEditorial?,
    modifier: Modifier,
) {
    val b = host.bridge
    val enabled by b.settings.state.collectDerived { it.bool("desktopDynamicArtwork") }
    val current by b.playback.state.collectDerived { it.currentMediaId }
    val page = IosPagePalette.Album.background
    val ink = Color.White
    var more by remember { mutableStateOf(false) }
    val scroll = rememberLazyListState()
    BoxWithConstraints(modifier.fillMaxSize().background(page)) {
        val inset = (maxWidth * .021f).coerceIn(16.dp, 42.dp)
        val narrow = maxWidth < 510.dp
        val coverSize =
            if (narrow) (maxWidth * .58f).coerceAtMost(250.dp)
            else (maxWidth * .18f).coerceIn(148.dp, 270.dp)
        val image: @Composable () -> Unit = {
            Box(
                Modifier.size(coverSize)
                    .shadow(10.dp, RoundedCornerShape(10.dp))
                    .clip(RoundedCornerShape(10.dp))
            ) {
                CoverImage(
                    album.coverPath.ifBlank { info?.image.orEmpty() },
                    Modifier.fillMaxSize(),
                    radius = 0.dp,
                    crop = true,
                )
                if (enabled && album.name.isNotBlank() && album.artistName.isNotBlank()) {
                    key(album.name, album.artistName, info?.square, info?.tall) {
                        MotionArtworkVideo(true, Modifier.fillMaxSize()) {
                            val direct =
                                listOfNotNull(info?.square, info?.tall).filter(String::isNotBlank)
                            direct.ifEmpty {
                                val region =
                                    Locale.getDefault().country.lowercase(Locale.ROOT).ifBlank {
                                        "us"
                                    }
                                val cover =
                                    DesktopMotionCatalog.resolve(
                                        album.name,
                                        album.artistName,
                                        "",
                                        region,
                                    )
                                listOfNotNull(cover?.square, cover?.tall)
                            }
                        }
                    }
                }
            }
        }
        val details: @Composable () -> Unit = {
            Column(
                Modifier.widthIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Label(
                        album.name,
                        ink,
                        24,
                        Modifier.weight(1f, fill = false),
                        bold = true,
                        lines = 3,
                    )
                    if (info?.explicit == true) Badge(ink)
                }
                val artistId =
                    album.artistMediaId.ifBlank {
                        album.artistId.takeIf { it != 0L }?.toString().orEmpty()
                    }
                Label(
                    album.artistName,
                    ink,
                    21,
                    Modifier.clickable(enabled = artistId.isNotBlank()) {
                        b.navigation.openMediaArtist(artistId)
                    },
                )
                Label(info?.meta.orEmpty().ifBlank { album.publishYear }, ink.copy(alpha = .7f), 12)
                if (!info?.notes.isNullOrEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Label(
                        info!!.notes,
                        ink.copy(alpha = .75f),
                        13,
                        Modifier.clickable { more = !more },
                        lines = if (more) Int.MAX_VALUE else 3,
                    )
                    if (info.notes.length > 70)
                        Label(
                            b.text(if (more) "common.collapse" else "ios.more"),
                            ink,
                            12,
                            Modifier.clickable { more = !more },
                            bold = true,
                        )
                }
                Spacer(Modifier.height(5.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.clip(CircleShape)
                            .background(ink)
                            .clickable(enabled = album.tracks.isNotEmpty()) {
                                b.artistAlbum.playAlbumTrack(0)
                            }
                            .padding(horizontal = 22.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Glyph("play_arrow", size = 17.dp, color = page)
                        Label(b.text("list.playAll"), page, 13, bold = true)
                    }
                    if (album.subscriptionAvailable)
                        Action(
                            if (album.subscribed) "bookmark" else "bookmark_border",
                            b.text(
                                if (album.subscribed) "album.unsubscribe" else "album.subscribe"
                            ),
                            ink,
                            ink.copy(alpha = .09f),
                            enabled = album.subscriptionEnabled,
                            click = b.artistAlbum::toggleAlbumSubscription,
                        )
                }
            }
        }
        ScrollBarLazyColumn(
            Modifier.fillMaxSize(),
            state = scroll,
            contentPadding =
                PaddingValues(
                    start = inset,
                    end = inset,
                    top = if (narrow) 46.dp else 38.dp,
                    bottom = host.bottomContentInset + 24.dp,
                ),
        ) {
            item("album-header") {
                if (narrow)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        image()
                        details()
                    }
                else
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(28.dp),
                    ) {
                        image()
                        details()
                    }
                Spacer(Modifier.height(28.dp))
            }
            itemsIndexed(album.tracks) { index, song ->
                val source = remember { MutableInteractionSource() }
                val hover by source.collectIsHoveredAsState()
                val selected =
                    current.isNotBlank() && (song.key == current || song.mediaId == current)
                Box(Modifier.fillMaxWidth()) {
                    Box(
                        Modifier.align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(ink.copy(alpha = .09f))
                    )
                    Row(
                        Modifier.fillMaxWidth()
                            .height(46.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (hover || selected) ink.copy(alpha = .07f) else Color.Transparent
                            )
                            .hoverable(source)
                            .clickable(enabled = song.playable) {
                                b.artistAlbum.playAlbumTrack(index)
                            }
                            .padding(horizontal = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(28.dp), contentAlignment = Alignment.CenterStart) {
                            if (hover || selected) Glyph("play_arrow", size = 17.dp, color = ink)
                            else Label((index + 1).toString(), ink.copy(alpha = .6f), 12)
                        }
                        Row(
                            Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Label(song.title, ink, 13, Modifier.weight(1f, fill = false))
                            if (info?.explicitTracks?.contains(song.title.lowercase()) == true)
                                Badge(ink)
                        }
                        Label(duration(song.durationMs), ink.copy(alpha = .65f), 12)
                        SongMore(b, song, ink)
                    }
                }
            }
            item("footer") {
                val footer =
                    info?.footer.orEmpty().ifBlank {
                        val count = b.text("common.songCount", album.tracks.size)
                        listOf(
                                album.publishYear,
                                count,
                                duration(album.tracks.sumOf { it.durationMs }),
                            )
                            .filter(String::isNotBlank)
                            .joinToString(" · ")
                    }
                Label(
                    footer,
                    ink.copy(alpha = .65f),
                    12,
                    Modifier.padding(vertical = 24.dp, horizontal = 6.dp),
                    lines = 6,
                )
            }
        }
        Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
            PageActions(
                host,
                info?.url,
                ink,
                page,
                album.tracks.size,
                b.artistAlbum::playAlbumTrack,
            )
        }
        Box(Modifier.align(Alignment.TopStart).padding(6.dp)) {
            Action(
                "arrow_back",
                b.text("common.back"),
                ink,
                page.copy(alpha = .87f),
                30.dp,
                click = host::popPage,
            )
        }
    }
}

@Composable
private fun ShelfRow(
    gutter: Dp,
    columns: Int,
    ink: Color,
    previous: String,
    next: String,
    content: LazyListScope.() -> Unit,
) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Box {
        LazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = gutter),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
        fun scroll(direction: Int) {
            scope.launch {
                val last = (state.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                state.animateScrollToItem(
                    (state.firstVisibleItemIndex + direction * columns).coerceIn(0, last)
                )
            }
        }
        if (state.canScrollBackward)
            Box(Modifier.align(Alignment.CenterStart)) {
                Action("chevron_left", previous, inkOn(ink), ink.copy(alpha = .84f)) { scroll(-1) }
            }
        if (state.canScrollForward)
            Box(Modifier.align(Alignment.CenterEnd)) {
                Action("chevron_right", next, inkOn(ink), ink.copy(alpha = .84f)) { scroll(1) }
            }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun PageActions(
    host: PageHost,
    url: String?,
    ink: Color,
    page: Color,
    count: Int,
    play: (Int) -> Unit,
) {
    val b = host.bridge
    val clipboard = LocalClipboardManager.current
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.clip(CircleShape).background(page.copy(alpha = .8f))) {
        if (!url.isNullOrBlank())
            Action("ios_share", b.text("menu.copyLink"), ink, Color.Transparent, 30.dp) {
                clipboard.setText(AnnotatedString(url))
            }
        Box {
            Action("more_horiz", b.text("ios.more"), ink, Color.Transparent, 30.dp) { menu = true }
            MiuixMenu(
                menu,
                { menu = false },
                listOf(
                    MenuEntry.Item(b.text("list.shuffle"), "shuffle", enabled = count > 0) {
                        b.playback.setPlayMode(PlayMode.SHUFFLE)
                        play((0 until count).random())
                    },
                    MenuEntry.Item(b.text("nav.queue"), "queue_music", action = host::openQueue),
                ),
            )
        }
    }
}
