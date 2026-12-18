package dev.t1m3.qplayer.desktop.kmp.ai

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.t1m3.qplayer.app.components.CoverImage
import dev.t1m3.qplayer.app.design.Ui
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.t1m3.qplayer.ai.AiClient
import dev.t1m3.qplayer.app.ControllerBridge
import dev.t1m3.qplayer.app.bridge.HomeState
import dev.t1m3.qplayer.app.bridge.PlaylistItem
import dev.t1m3.qplayer.app.bridge.SongItem
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.app.shell.RouteType
import dev.t1m3.qplayer.media.Album
import dev.t1m3.qplayer.media.Artist
import dev.t1m3.qplayer.media.Playlist
import dev.t1m3.qplayer.store.AppDirs
import dev.t1m3.qplayer.store.StorageFiles
import dev.t1m3.qplayer.util.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

private sealed interface ClaudePosterEntry {
    val key: String
    val eyebrow: String
    val title: String
    val caption: String
    val coverUrl: String

    data class Radar(
        val playlist: PlaylistItem?,
        val fallbackSongs: List<SongItem>,
        override val key: String,
        override val eyebrow: String,
        override val title: String,
        override val caption: String,
        override val coverUrl: String,
    ) : ClaudePosterEntry

    data class RecommendedAlbum(
        val albumId: String,
        val artistName: String,
        val artistId: String,
        val sampleTrack: String,
        override val key: String,
        override val eyebrow: String,
        override val title: String,
        override val caption: String,
        override val coverUrl: String,
    ) : ClaudePosterEntry
}

private fun findPersonalRadar(home: HomeState): PlaylistItem? {
    val exact = home.playlists.firstOrNull { it.name.contains("私人雷达") }
        ?: home.sectionPlaylists.firstOrNull { it.name.contains("私人雷达") }
    if (exact != null) return exact
    return home.playlists.firstOrNull { it.name.contains("雷达") }
        ?: home.sectionPlaylists.firstOrNull { it.name.contains("雷达") }
}

private fun buildRadarPoster(home: HomeState): ClaudePosterEntry.Radar? {
    val radar = findPersonalRadar(home)
    if (radar != null) {
        val rawName = radar.name.trim()
        val split = rawName.split("|", "｜").map { it.trim() }.filter { it.isNotEmpty() }
        val displayTitle = if (split.size >= 2) split.last() else rawName.ifBlank { "今日私人雷达" }
        val caption = if (split.size >= 2) split.first() else radar.description.trim().ifBlank { "每日根据你的收听轨迹生成" }
        return ClaudePosterEntry.Radar(
            playlist = radar,
            fallbackSongs = home.songs,
            key = "radar:${radar.id}",
            eyebrow = "今日私人雷达",
            title = displayTitle,
            caption = caption,
            coverUrl = radar.cover.ifBlank { home.songs.firstOrNull()?.cover.orEmpty() },
        )
    }
    if (home.songs.isNotEmpty()) {
        val lead = home.songs.first()
        return ClaudePosterEntry.Radar(
            playlist = null,
            fallbackSongs = home.songs,
            key = "radar:daily-fallback",
            eyebrow = "今日私人雷达",
            title = "今日私人雷达",
            caption = "从《${lead.title}》听起 · ${home.songs.size} 首每日精选",
            coverUrl = lead.cover,
        )
    }
    return null
}

/** 非 AI 配置时的回退策略：严格从网易云个性化每日推荐歌曲中去重提取真实专辑。 */
private fun buildDailyFallbackAlbums(home: HomeState): List<ClaudePosterEntry.RecommendedAlbum> {
    val out = mutableListOf<ClaudePosterEntry.RecommendedAlbum>()
    val seenAlbums = LinkedHashSet<String>()
    for (song in home.songs) {
        val albumId = song.albumId.trim()
        val albumName = song.album.trim()
        if (albumId.isEmpty() || !albumId.contains(":album:") || albumName.isEmpty()) continue
        if (!seenAlbums.add(albumId)) continue
        val artistName = song.artist.trim().ifBlank { "推荐艺人" }
        out += ClaudePosterEntry.RecommendedAlbum(
            albumId = albumId,
            artistName = artistName,
            artistId = song.artistMediaId.trim(),
            sampleTrack = song.title.trim(),
            key = "album:$albumId",
            eyebrow = artistName,
            title = albumName,
            caption = if (song.title.isNotBlank()) "推荐自《${song.title.trim()}》" else artistName,
            coverUrl = song.cover,
        )
        if (seenAlbums.size >= 7) break
    }
    return out
}

/**
 * Row 2 of the Claude-mode Home page: Anthropic Section B editorial posters.
 * - Poster #1 is always 今日私人雷达 (Personal Radar).
 * - Following posters on the same row:
 *   - When AI is configured: samples 今日私人雷达 songs, ranks the most frequent artists,
 *     fetches each top artist's real NetEase discography, filters strictly to full-length
 *     studio albums (no singles / EPs / live / compilations), and lets AI select 1 iconic
 *     studio album per artist (cached daily on disk).
 *   - When AI is not configured: derives taste-matched albums directly from NetEase daily songs.
 */
@Composable
internal fun ClaudeHomeAlbumPosters(
    host: PageHost,
    bridge: ControllerBridge,
    session: DjSession,
    pad: Dp,
) {
    val settings by bridge.settings.state.collectAsState()
    if (settings.int("desktopInterfaceMode") != 2) return

    val home by bridge.home.state.collectAsState()
    val accounts by bridge.account.state.collectAsState()
    val ownerId = remember(accounts.userName, accounts.sourceAccounts) { session.service.owner().toString() }
    val radarEntry = remember(home.playlists, home.sectionPlaylists, home.songs) { buildRadarPoster(home) }
    val dailyFallbackAlbums = remember(home.songs) { buildDailyFallbackAlbums(home) }

    var aiAlbumMode by remember { mutableStateOf(false) }
    var aiAlbumsLoading by remember { mutableStateOf(false) }
    var aiPickedAlbums by remember { mutableStateOf<List<ClaudePosterEntry.RecommendedAlbum>>(emptyList()) }

    val radarKey = radarEntry?.playlist?.id ?: if (home.songs.isNotEmpty()) "daily-${home.songs.size}" else ""
    LaunchedEffect(session.configRevision, ownerId, radarKey) {
        val cfg = withContext(Dispatchers.IO) { AiConfigStore.read() }
        if (!cfg.configured) {
            aiAlbumMode = false
            aiAlbumsLoading = false
            aiPickedAlbums = emptyList()
            return@LaunchedEffect
        }
        aiAlbumMode = true
        if (radarEntry == null) {
            aiAlbumsLoading = false
            aiPickedAlbums = emptyList()
            return@LaunchedEffect
        }
        aiAlbumsLoading = true
        try {
            val resolved = computeAiRadarArtistAlbums(
                cfg = cfg,
                ownerId = ownerId,
                radarEntry = radarEntry,
                bridge = bridge,
            )
            aiPickedAlbums = resolved
        } catch (t: Throwable) {
            Logger.warn("AI radar artist album curation failed: {}", t.toString())
        } finally {
            aiAlbumsLoading = false
        }
    }

    val albumEntries = remember(aiAlbumMode, aiPickedAlbums, dailyFallbackAlbums) {
        when {
            aiAlbumMode && aiPickedAlbums.isNotEmpty() -> aiPickedAlbums
            aiAlbumMode -> dailyFallbackAlbums // 算法计算中先展示日推专辑避免空白闪烁，完成后无缝替换
            else -> dailyFallbackAlbums
        }
    }
    val entries = remember(radarEntry, albumEntries) {
        buildList<ClaudePosterEntry> {
            if (radarEntry != null) add(radarEntry)
            addAll(albumEntries)
        }
    }
    if (entries.isEmpty()) return

    val p = anthropicPalette()
    val mono = anthropicMonoFont()
    var page by remember { mutableStateOf(0) }
    var openPosterKey by remember { mutableStateOf<String?>(null) }
    val graphCache = remember { mutableStateMapOf<String, ConstellationGraphData>() }

    // Lazily load artist avatars & album/radar DNA chain when a `···` popover is opened.
    LaunchedEffect(openPosterKey) {
        val key = openPosterKey ?: return@LaunchedEffect
        val existing = graphCache[key]
        if (existing != null && !existing.loading) return@LaunchedEffect
        val entry = entries.firstOrNull { it.key == key } ?: return@LaunchedEffect

        graphCache[key] = initialPlaceholderGraph(entry)
        val loaded = when (entry) {
            is ClaudePosterEntry.Radar -> loadRadarConstellation(entry, bridge)
            is ClaudePosterEntry.RecommendedAlbum -> loadAlbumConstellation(entry, bridge)
        }
        graphCache[key] = loaded
    }

    val archetypes = PosterArchetype.entries

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = pad)
            .padding(top = 6.dp, bottom = 14.dp),
    ) {
        val cols = when {
            maxWidth >= 1220.dp -> 5
            maxWidth >= 900.dp -> 4
            maxWidth >= 620.dp -> 3
            maxWidth >= 420.dp -> 2
            else -> 1
        }
        val pageCount = ((entries.size + cols - 1) / cols).coerceAtLeast(1)
        val safePage = page.coerceIn(0, pageCount - 1)
        if (safePage != page) page = safePage
        val visible = entries.drop(safePage * cols).take(cols)

        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Section B hairline heading (.xiAwRW_heading)
            val borderColor = p.borderSecondary
            Row(
                Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        drawLine(borderColor, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
                        drawLine(borderColor, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                    }
                    .padding(vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                BasicText(
                    text = "推荐专辑",
                    style = uiText(13.sp, bold = true, color = p.fgPrimary),
                )
            }

            // Editorial poster row (.xiAwRW_list) with edge arrows at horizontal row ends
            Box(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    visible.forEachIndexed { localIdx, entry ->
                        val globalIdx = safePage * cols + localIdx
                        val archetype = archetypes[globalIdx % archetypes.size]
                        val isPopoverOpen = openPosterKey == entry.key
                        val graphData = graphCache[entry.key] ?: initialPlaceholderGraph(entry)

                        ClaudePosterCard(
                            entry = entry,
                            archetype = archetype,
                            popoverOpen = isPopoverOpen,
                            graphData = graphData,
                            onOpenPopover = { openPosterKey = entry.key },
                            onDismissPopover = {
                                if (openPosterKey == entry.key) openPosterKey = null
                            },
                            onOpenPoster = {
                                openPosterKey = null
                                when (entry) {
                                    is ClaudePosterEntry.Radar -> {
                                        if (entry.playlist != null) {
                                            bridge.navigation.openMediaPlaylist(entry.playlist.id)
                                            host.replacePage(RouteType.Detail, entry.playlist.id)
                                        } else {
                                            bridge.home.playRecommendation(0)
                                            bridge.lyrics.setLyricsOpen(true)
                                        }
                                    }
                                    is ClaudePosterEntry.RecommendedAlbum -> {
                                        bridge.navigation.openMediaAlbum(entry.albumId)
                                    }
                                }
                            },
                            onPlayNow = {
                                openPosterKey = null
                                when (entry) {
                                    is ClaudePosterEntry.Radar -> {
                                        if (entry.playlist != null) {
                                            bridge.playPluginPlaylistImmediate(entry.playlist.id)
                                        } else {
                                            bridge.home.playRecommendation(0)
                                            bridge.lyrics.setLyricsOpen(true)
                                        }
                                    }
                                    is ClaudePosterEntry.RecommendedAlbum -> {
                                        bridge.playPluginAlbumImmediate(entry.albumId)
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(cols - visible.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
                if (pageCount > 1 && safePage > 0) {
                    AnthropicRowEdgeArrow(
                        direction = -1,
                        onClick = {
                            openPosterKey = null
                            page = (safePage - 1).coerceAtLeast(0)
                        },
                        modifier = Modifier.align(Alignment.CenterStart).padding(start = 6.dp),
                    )
                }
                if (pageCount > 1 && safePage < pageCount - 1) {
                    AnthropicRowEdgeArrow(
                        direction = 1,
                        onClick = {
                            openPosterKey = null
                            page = (safePage + 1).coerceAtMost(pageCount - 1)
                        },
                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp),
                    )
                }
            }
        }
    }
}

// =========================================================================
// AI RADAR TOP-ARTIST STUDIO ALBUM SELECTION ALGORITHM (LP only, no Single/EP)
// =========================================================================

private data class RadarArtistTally(
    val id: String,
    val name: String,
    var score: Int = 0,
    var trackHits: Int = 0,
    var sampleTrack: String = "",
)

private data class ArtistAlbumCandidates(
    val artist: RadarArtistTally,
    val studioAlbums: List<Album>,
)

private val NON_STUDIO_KEYWORDS = listOf(
    "single", "单曲", " live", "live ", "(live", "（live", "现场", "演唱会", "concert",
    "remix", "remixes", "instrumental", "伴奏", "纯音乐", "karaoke", "a cappella", "acappella",
    "greatest hits", "best of", "精选", "合集", "collection", "anthology",
    " - ep", "(ep)", "（ep）", " ep", "e.p.", "soundtrack", "ost", "demo", "demos",
)

private fun isFullLengthStudioAlbum(album: Album, minTracks: Int = 7): Boolean {
    val name = album.name.trim()
    if (name.isEmpty() || album.id.isBlank() || !album.id.contains(":album:")) return false
    if (album.trackCount in 1 until minTracks) return false
    // Reject NetEase entries whose size is unknown (0) when strict, or filter obvious singles/EPs
    if (album.trackCount < minTracks) return false
    val lower = name.lowercase()
    return NON_STUDIO_KEYWORDS.none { kw -> lower.contains(kw) }
}

private fun normalizedAlbumTitle(name: String): String =
    name.lowercase()
        .replace(Regex("\\([^)]*\\)|\\[[^]]*]|（[^）]*）"), "")
        .replace(Regex("[^\\p{L}\\p{Nd}]"), "")
        .trim()

private fun formatPublishYear(publishTimeMs: Long): String =
    if (publishTimeMs > 0L) {
        runCatching { Instant.ofEpochMilli(publishTimeMs).atZone(ZoneId.systemDefault()).year.toString() }.getOrDefault("")
    } else ""

private fun loadCachedAiRadarAlbums(ownerId: String, day: String, radarId: String): List<ClaudePosterEntry.RecommendedAlbum>? {
    return runCatching {
        val file = AppDirs.stateFile("ai-radar-albums-$ownerId.json")
        if (!Files.exists(file)) return null
        val root = JsonParser.parseString(Files.readString(file)).asJsonObject
        if (root.get("day")?.asString != day || root.get("radarId")?.asString != radarId) return null
        val arr = root.getAsJsonArray("albums") ?: return null
        val list = mutableListOf<ClaudePosterEntry.RecommendedAlbum>()
        for (el in arr) {
            val obj = el.asJsonObject
            val albumId = obj.get("albumId")?.asString.orEmpty()
            val title = obj.get("title")?.asString.orEmpty()
            if (albumId.isBlank() || title.isBlank()) continue
            list += ClaudePosterEntry.RecommendedAlbum(
                albumId = albumId,
                artistName = obj.get("artistName")?.asString.orEmpty(),
                artistId = obj.get("artistId")?.asString.orEmpty(),
                sampleTrack = obj.get("sampleTrack")?.asString.orEmpty(),
                key = "album:$albumId",
                eyebrow = obj.get("eyebrow")?.asString.orEmpty().ifBlank { obj.get("artistName")?.asString.orEmpty() },
                title = title,
                caption = obj.get("caption")?.asString.orEmpty(),
                coverUrl = obj.get("coverUrl")?.asString.orEmpty(),
            )
        }
        list.takeIf { it.isNotEmpty() }
    }.getOrNull()
}

private fun saveCachedAiRadarAlbums(
    ownerId: String,
    day: String,
    radarId: String,
    albums: List<ClaudePosterEntry.RecommendedAlbum>,
) {
    if (albums.isEmpty()) return
    runCatching {
        val root = JsonObject()
        root.addProperty("day", day)
        root.addProperty("radarId", radarId)
        val arr = JsonArray()
        for (a in albums) {
            val obj = JsonObject()
            obj.addProperty("albumId", a.albumId)
            obj.addProperty("artistName", a.artistName)
            obj.addProperty("artistId", a.artistId)
            obj.addProperty("sampleTrack", a.sampleTrack)
            obj.addProperty("eyebrow", a.eyebrow)
            obj.addProperty("title", a.title)
            obj.addProperty("caption", a.caption)
            obj.addProperty("coverUrl", a.coverUrl)
            arr.add(obj)
        }
        root.add("albums", arr)
        StorageFiles.writeUtf8Atomic(AppDirs.stateFile("ai-radar-albums-$ownerId.json"), root.toString())
    }
}

private suspend fun computeAiRadarArtistAlbums(
    cfg: AiConfig,
    ownerId: String,
    radarEntry: ClaudePosterEntry.Radar,
    bridge: ControllerBridge,
): List<ClaudePosterEntry.RecommendedAlbum> = withContext(Dispatchers.IO) {
    val today = LocalDate.now().toString()
    val radarId = radarEntry.playlist?.id ?: "daily-fallback"

    // 1. 优先命中今日磁盘缓存（0ms）
    loadCachedAiRadarAlbums(ownerId, today, radarId)?.let { return@withContext it }

    // 2. 拉取今日私人雷达完整曲目列表并抽样统计出现次数最多的歌手
    val playlist: Playlist? = radarEntry.playlist?.let { pl ->
        val fut = bridge.fetchPluginPlaylist(pl.id)
        runCatching { fut.get(8, TimeUnit.SECONDS) }.getOrNull()
    }

    val tally = LinkedHashMap<String, RadarArtistTally>()
    val sampledTitles = mutableListOf<String>()

    fun recordArtist(id: String, name: String, weight: Int, trackTitle: String) {
        val cleanId = id.trim()
        val cleanName = name.trim()
        if (cleanId.isEmpty() || !cleanId.contains(":artist:") || cleanName.isEmpty()) return
        val existing = tally[cleanId]
        if (existing != null) {
            existing.score += weight
            existing.trackHits += 1
            if (existing.sampleTrack.isEmpty() && trackTitle.isNotBlank()) existing.sampleTrack = trackTitle
        } else {
            tally[cleanId] = RadarArtistTally(
                id = cleanId,
                name = cleanName,
                score = weight,
                trackHits = 1,
                sampleTrack = trackTitle.trim(),
            )
        }
    }

    if (playlist != null && !playlist.songs.isNullOrEmpty()) {
        for (song in playlist.songs) {
            val title = song.name.ifBlank { song.title }.trim()
            if (title.isNotEmpty() && sampledTitles.size < 24) {
                sampledTitles += "$title — ${song.artist.orEmpty().trim()}"
            }
            if (!song.artists.isNullOrEmpty()) {
                song.artists.forEachIndexed { idx, ref ->
                    recordArtist(ref.id.orEmpty(), ref.name.orEmpty(), if (idx == 0) 2 else 1, title)
                }
            } else {
                recordArtist(song.artistMediaId.orEmpty(), song.artist.orEmpty(), 2, title)
            }
        }
    } else {
        for (song in radarEntry.fallbackSongs) {
            val title = song.title.trim()
            if (title.isNotEmpty() && sampledTitles.size < 24) {
                sampledTitles += "$title — ${song.artist.trim()}"
            }
            val ids = song.artistIdsCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val names = song.artistNamesCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (ids.isNotEmpty() && names.isNotEmpty()) {
                ids.forEachIndexed { idx, id ->
                    val name = names.getOrElse(idx) { if (idx == 0) song.artist else "" }
                    recordArtist(id, name, if (idx == 0) 2 else 1, title)
                }
            } else {
                recordArtist(song.artistMediaId, song.artist, 2, title)
            }
        }
    }

    val topArtists = tally.values
        .sortedWith(compareByDescending<RadarArtistTally> { it.trackHits }.thenByDescending { it.score })
        .take(9)
    if (topArtists.isEmpty()) return@withContext emptyList()

    // 3. 并行拉取高频歌手的网易云专辑列表，严格过滤为正式全长录音室专辑（非单曲/EP/精选/现场）
    val candidatesList: List<ArtistAlbumCandidates> = coroutineScope {
        topArtists.map { artist ->
            async {
                val profile = fetchArtistSafe(bridge, artist.id) ?: return@async null
                val rawAlbums = profile.albums.orEmpty()
                val seenNames = HashSet<String>()
                fun filterBy(minTracks: Int): List<Album> = rawAlbums.filter { al ->
                    isFullLengthStudioAlbum(al, minTracks) && seenNames.add(normalizedAlbumTitle(al.name))
                }
                val studio = filterBy(7).ifEmpty {
                    seenNames.clear()
                    filterBy(6)
                }.take(10)
                if (studio.isEmpty()) null else ArtistAlbumCandidates(artist, studio)
            }
        }.awaitAll().filterNotNull().take(7)
    }
    if (candidatesList.isEmpty()) return@withContext emptyList()

    // 4. 调用已配置 AI，结合私人雷达抽样曲目为每位高频歌手挑选 1 张最具代表性的正式全长专辑
    val aiSelections = requestAiStudioAlbumPicks(cfg, sampledTitles, candidatesList)

    // 5. 对齐真实网易云 Album DTO（若 AI 漏选或超时，自动回退到该歌手过滤后的首选正式专辑）
    val result = mutableListOf<ClaudePosterEntry.RecommendedAlbum>()
    val usedAlbumIds = HashSet<String>()

    for (cand in candidatesList) {
        val pick = aiSelections[cand.artist.id]
        val matchedAlbum = pick?.let { p ->
            cand.studioAlbums.firstOrNull { it.id == p.albumId }
                ?: cand.studioAlbums.firstOrNull {
                    normalizedAlbumTitle(it.name) == normalizedAlbumTitle(p.albumName)
                }
        } ?: cand.studioAlbums.firstOrNull { usedAlbumIds.add(it.id) } ?: continue

        usedAlbumIds.add(matchedAlbum.id)
        val year = formatPublishYear(matchedAlbum.publishTimeMs)
        val caption = pick?.tagline?.takeIf { it.isNotBlank() } ?: buildString {
            if (year.isNotEmpty()) append("$year · ")
            append("${matchedAlbum.trackCount} 首正式专辑")
        }
        val cover = matchedAlbum.artworkUrl.ifBlank { matchedAlbum.coverUrl }
        result += ClaudePosterEntry.RecommendedAlbum(
            albumId = matchedAlbum.id,
            artistName = cand.artist.name,
            artistId = cand.artist.id,
            sampleTrack = cand.artist.sampleTrack,
            key = "album:${matchedAlbum.id}",
            eyebrow = cand.artist.name,
            title = matchedAlbum.name.trim(),
            caption = caption,
            coverUrl = cover,
        )
    }

    saveCachedAiRadarAlbums(ownerId, today, radarId, result)
    result
}

private data class AiAlbumPick(
    val albumId: String,
    val albumName: String,
    val tagline: String,
)

private fun requestAiStudioAlbumPicks(
    cfg: AiConfig,
    sampledTitles: List<String>,
    candidates: List<ArtistAlbumCandidates>,
): Map<String, AiAlbumPick> {
    return try {
        val systemPrompt = """
            你是资深音乐编辑。根据用户今日私人雷达的常听曲目，为下列每位高频歌手从给定的真实候选列表中各挑选 1 张最具代表性、最契合听感的正式全长录音室专辑（例如 Kanye West 优先选 Graduation / My Beautiful Dark Twisted Fantasy 这类经典正式专辑；严禁选单曲、EP、精选集、伴奏或现场版）。
            严格只输出 JSON 数组，不要输出任何额外文字或代码块：
            [{"artistId":"...","albumId":"...","albumName":"...","tagline":"14字以内中文短评"}]
        """.trimIndent()

        val userPrompt = buildString {
            appendLine("今日私人雷达抽样曲目：")
            sampledTitles.take(18).forEach { appendLine("- $it") }
            appendLine()
            appendLine("雷达出现频次最高的歌手及其候选正式专辑：")
            for (cand in candidates) {
                appendLine("歌手: ${cand.artist.name} (artistId=${cand.artist.id}, 雷达出现 ${cand.artist.trackHits} 次)")
                for (al in cand.studioAlbums) {
                    val y = formatPublishYear(al.publishTimeMs)
                    appendLine("  * albumId=${al.id} | ${al.name} | ${y.ifEmpty { "年份未知" }} | ${al.trackCount}首")
                }
            }
        }

        val raw = AiClient(cfg.endpoint, cfg.key, cfg.model, 45000).chatPlain(systemPrompt, userPrompt)
            .replace(Regex("(?is)<think>.*?</think>"), "")
            .trim()
        val start = raw.indexOf('[')
        val end = raw.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyMap()

        val arr = JsonParser.parseString(raw.substring(start, end + 1)).asJsonArray
        val out = LinkedHashMap<String, AiAlbumPick>()
        for (el in arr) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            val artistId = obj.get("artistId")?.asString?.trim().orEmpty()
            val albumId = obj.get("albumId")?.asString?.trim().orEmpty()
            val albumName = obj.get("albumName")?.asString?.trim().orEmpty()
            val tagline = obj.get("tagline")?.asString?.trim().orEmpty().take(18)
            if (artistId.isNotEmpty() && (albumId.isNotEmpty() || albumName.isNotEmpty())) {
                out[artistId] = AiAlbumPick(albumId, albumName, tagline)
            }
        }
        out
    } catch (t: Throwable) {
        Logger.warn("AI studio album selection fallback to NetEase hot LP: {}", t.toString())
        emptyMap()
    }
}

@Composable
private fun ClaudePosterCard(
    entry: ClaudePosterEntry,
    archetype: PosterArchetype,
    popoverOpen: Boolean,
    graphData: ConstellationGraphData,
    onOpenPopover: () -> Unit,
    onDismissPopover: () -> Unit,
    onOpenPoster: () -> Unit,
    onPlayNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = anthropicPalette()
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()

    Column(
        modifier = modifier.hoverable(hover),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Eyebrow row: `···` button + topic/artist label
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            AnthropicMoreTriggerWithPopover(
                open = popoverOpen,
                data = graphData,
                onOpen = onOpenPopover,
                onClose = onDismissPopover,
                onPlayNow = onPlayNow,
                cardHovered = hovered,
                hoverOpenDelayMs = 2000L,
            )
            BasicText(
                text = entry.eyebrow,
                modifier = Modifier.weight(1f),
                style = uiText(11.5.sp, color = p.fgTertiary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Clickable editorial poster + title + caption (outer Column already owns hoverable(hover))
        Column(
            Modifier
                .fillMaxWidth()
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = hover, indication = null, onClick = onOpenPoster),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AnthropicEditorialPoster(
                coverUrl = entry.coverUrl,
                archetype = archetype,
                hovered = hovered,
                modifier = Modifier.fillMaxWidth(),
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                BasicText(
                    text = entry.title,
                    style = uiText(14.5.sp, bold = true, color = p.fgPrimary).copy(lineHeight = 19.sp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (entry.caption.isNotBlank()) {
                    BasicText(
                        text = entry.caption,
                        style = uiText(11.5.sp, color = p.fgTertiary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun initialPlaceholderGraph(entry: ClaudePosterEntry): ConstellationGraphData = when (entry) {
    is ClaudePosterEntry.Radar -> ConstellationGraphData(
        currentId = "radar-lead",
        headline = entry.playlist?.name?.takeIf { it.isNotBlank() } ?: entry.title,
        summary = null, // 私人雷达跳过简介
        nodes = emptyList(),
        edges = emptyList(),
        ctaLabel = "Play now",
        loading = true,
    )
    is ClaudePosterEntry.RecommendedAlbum -> ConstellationGraphData(
        currentId = entry.artistId.ifBlank { entry.artistName },
        headline = entry.title,
        summary = entry.caption.takeIf { it.isNotBlank() },
        nodes = emptyList(),
        edges = emptyList(),
        ctaLabel = "Play now",
        loading = true,
    )
}

private data class ArtistCandidate(
    val id: String,
    val name: String,
    var count: Int = 0,
    var sampleTrack: String = "",
    var isPrimary: Boolean = false,
)

private suspend fun fetchArtistSafe(bridge: ControllerBridge, artistId: String): Artist? {
    if (artistId.isBlank() || !artistId.contains(":artist:")) return null
    val fut = bridge.fetchPluginArtist(artistId)
    return withContext(Dispatchers.IO) {
        runCatching { fut.get(6, TimeUnit.SECONDS) }.getOrNull()
    }
}

private suspend fun loadRadarConstellation(
    entry: ClaudePosterEntry.Radar,
    bridge: ControllerBridge,
): ConstellationGraphData {
    val playlist: Playlist? = entry.playlist?.let { pl ->
        val fut = bridge.fetchPluginPlaylist(pl.id)
        withContext(Dispatchers.IO) { runCatching { fut.get(8, TimeUnit.SECONDS) }.getOrNull() }
    }

    val counts = LinkedHashMap<String, ArtistCandidate>()
    fun record(id: String, name: String, trackTitle: String) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return
        val key = id.trim().ifEmpty { "name:$cleanName" }
        val existing = counts[key]
        if (existing != null) {
            existing.count += 1
            if (existing.sampleTrack.isEmpty() && trackTitle.isNotBlank()) existing.sampleTrack = trackTitle
        } else {
            counts[key] = ArtistCandidate(
                id = id.trim(),
                name = cleanName,
                count = 1,
                sampleTrack = trackTitle.trim(),
            )
        }
    }

    if (playlist != null && !playlist.songs.isNullOrEmpty()) {
        for (song in playlist.songs) {
            val title = song.name.ifBlank { song.title }
            if (!song.artists.isNullOrEmpty()) {
                for (ref in song.artists) {
                    record(ref.id.orEmpty(), ref.name.orEmpty(), title)
                }
            } else {
                record(song.artistMediaId.orEmpty(), song.artist.orEmpty(), title)
            }
        }
    } else {
        for (song in entry.fallbackSongs) {
            val ids = song.artistIdsCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val names = song.artistNamesCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (names.isNotEmpty()) {
                names.forEachIndexed { idx, n ->
                    record(ids.getOrElse(idx) { if (idx == 0) song.artistMediaId else "" }, n, song.title)
                }
            } else {
                record(song.artistMediaId, song.artist, song.title)
            }
        }
    }

    val topArtists = counts.values
        .sortedByDescending { it.count }
        .take(5)

    val profiles = coroutineScope {
        topArtists.map { cand ->
            async { cand to fetchArtistSafe(bridge, cand.id) }
        }.awaitAll()
    }

    val nodes = profiles.mapIndexed { idx, (cand, profile) ->
        val nodeId = cand.id.ifBlank { "radar-artist-$idx" }
        val avatar = profile?.artworkUrl?.takeIf { it.isNotBlank() }
            ?: profile?.coverUrl?.takeIf { it.isNotBlank() }
            ?: ""
        val detail = buildString {
            append("雷达收录 ${cand.count} 首")
            if (cand.sampleTrack.isNotBlank()) append(" · 《${cand.sampleTrack}》")
        }
        ConstellationNode(
            id = nodeId,
            imageUrl = avatar,
            label = cand.name,
            eyebrow = if (idx == 0) "雷达核心艺人" else "雷达常驻艺人",
            detail = detail,
            fallbackInitial = cand.name.firstOrNull()?.uppercase() ?: "♪",
            onClick = cand.id.takeIf { it.contains(":artist:") }?.let { id ->
                { bridge.navigation.openMediaArtist(id) }
            },
        )
    }

    val edges = buildList {
        for (i in 0 until nodes.size - 1) {
            add(ConstellationEdge(nodes[i].id, nodes[i + 1].id, similarity = 0.96 - i * 0.04))
        }
        if (nodes.size >= 4) {
            add(ConstellationEdge(nodes[0].id, nodes[2].id, similarity = 0.72))
        }
    }

    val headline = playlist?.name?.takeIf { it.isNotBlank() }
        ?: entry.playlist?.name?.takeIf { it.isNotBlank() }
        ?: entry.title

    return ConstellationGraphData(
        currentId = nodes.firstOrNull()?.id ?: "radar-lead",
        headline = headline,
        summary = null, // 私人雷达跳过简介
        nodes = nodes,
        edges = edges,
        ctaLabel = "Play now",
        loading = false,
    )
}

private suspend fun loadAlbumConstellation(
    entry: ClaudePosterEntry.RecommendedAlbum,
    bridge: ControllerBridge,
): ConstellationGraphData {
    val fut = bridge.fetchPluginAlbum(entry.albumId)
    val album: Album? = withContext(Dispatchers.IO) {
        runCatching { fut.get(8, TimeUnit.SECONDS) }.getOrNull()
    }

    val candidates = LinkedHashMap<String, ArtistCandidate>()
    fun putArtist(id: String, name: String, primary: Boolean, trackTitle: String) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return
        val key = id.trim().ifEmpty { "name:${cleanName.lowercase()}" }
        val existing = candidates[key]
        if (existing != null) {
            existing.count += 1
            if (primary) existing.isPrimary = true
            if (existing.sampleTrack.isEmpty() && trackTitle.isNotBlank()) existing.sampleTrack = trackTitle
        } else {
            candidates[key] = ArtistCandidate(
                id = id.trim(),
                name = cleanName,
                count = 1,
                sampleTrack = trackTitle.trim(),
                isPrimary = primary,
            )
        }
    }

    val albumName = album?.name?.takeIf { it.isNotBlank() } ?: entry.title
    val publishYear = formatPublishYear(album?.publishTimeMs ?: 0L)

    if (album != null) {
        if (!album.artists.isNullOrEmpty()) {
            for (ref in album.artists) {
                putArtist(ref.id.orEmpty(), ref.name.orEmpty(), primary = true, trackTitle = "")
            }
        } else if (album.artistName.isNotBlank()) {
            putArtist(album.artistMediaId.orEmpty(), album.artistName, primary = true, trackTitle = "")
        }

        // Scan album tracks for featuring / guest artists
        for (song in album.songs.orEmpty()) {
            val trackTitle = song.name.ifBlank { song.title }
            if (!song.artists.isNullOrEmpty()) {
                for (ref in song.artists) {
                    putArtist(ref.id.orEmpty(), ref.name.orEmpty(), primary = false, trackTitle = trackTitle)
                }
            } else if (song.artist.isNotBlank()) {
                putArtist(song.artistMediaId.orEmpty(), song.artist, primary = false, trackTitle = trackTitle)
            }
        }
    }

    if (candidates.isEmpty()) {
        putArtist(entry.artistId, entry.artistName, primary = true, trackTitle = entry.sampleTrack)
    }

    // Primary artist(s) first, followed by featuring/guest artists (up to 6 total)
    val ordered = candidates.values
        .sortedWith(compareByDescending<ArtistCandidate> { it.isPrimary }.thenByDescending { it.count })
        .take(6)

    val profiles = coroutineScope {
        ordered.map { cand ->
            async { cand to fetchArtistSafe(bridge, cand.id) }
        }.awaitAll()
    }

    val nodes = profiles.mapIndexed { idx, (cand, profile) ->
        val nodeId = cand.id.ifBlank { "album-artist-$idx" }
        val avatar = profile?.artworkUrl?.takeIf { it.isNotBlank() }
            ?: profile?.coverUrl?.takeIf { it.isNotBlank() }
            ?: if (cand.isPrimary) entry.coverUrl else ""
        val eyebrow = if (cand.isPrimary) "专辑主创" else "客串艺人"
        val detail = if (cand.isPrimary) {
            val count = album?.trackCount?.takeIf { it > 0 } ?: album?.songs?.size ?: 0
            if (count > 0) "$albumName · 共 $count 首" else albumName
        } else {
            if (cand.sampleTrack.isNotBlank()) "客串《${cand.sampleTrack}》" else "参与专辑合作"
        }
        ConstellationNode(
            id = nodeId,
            imageUrl = avatar,
            label = cand.name,
            eyebrow = eyebrow,
            detail = detail,
            date = if (cand.isPrimary) publishYear else "",
            fallbackInitial = cand.name.firstOrNull()?.uppercase() ?: "♪",
            onClick = cand.id.takeIf { it.contains(":artist:") }?.let { id ->
                { bridge.navigation.openMediaArtist(id) }
            },
        )
    }

    val edges = buildList {
        val anchor = nodes.firstOrNull()?.id ?: return@buildList
        for (i in 1 until nodes.size) {
            add(ConstellationEdge(anchor, nodes[i].id, similarity = 0.95 - i * 0.03))
            if (i > 1) {
                add(ConstellationEdge(nodes[i - 1].id, nodes[i].id, similarity = 0.78))
            }
        }
    }

    val summary = album?.description
        ?.replace(Regex("\\s+"), " ")
        ?.trim()
        ?.takeIf { it.isNotBlank() }
        ?: entry.caption.takeIf { it.isNotBlank() }
        ?: "${entry.artistName} 的正式专辑"

    return ConstellationGraphData(
        currentId = nodes.firstOrNull()?.id ?: entry.albumId,
        headline = albumName,
        summary = summary,
        nodes = nodes,
        edges = edges,
        ctaLabel = "Play now",
        loading = false,
    )
}

private fun formatPlaylistMetric(count: Long): String = when {
    count >= 100_000_000L -> {
        val tenths = count / 10_000_000L
        "${tenths / 10}.${tenths % 10}亿"
    }
    count >= 10_000L -> {
        val tenths = count / 1_000L
        "${tenths / 10}.${tenths % 10}万"
    }
    count > 0L -> count.toString()
    else -> ""
}

private object PlaylistConstellationCache {
    val map = java.util.concurrent.ConcurrentHashMap<String, ConstellationGraphData>()
}

/**
 * Row 3+ Claude 主页推荐歌单卡片（带 `···` DNA 链弹层，悬停卡片满 2 秒自动展开）：
 * 保留 1:1 唱片封套画框美学，并在卡片顶部提供 `···` 触发器（懒加载歌单高频歌手 DNA 链与完整歌单简介）。
 */
@Composable
internal fun ClaudeHomePlaylistCard(
    bridge: ControllerBridge,
    playlist: PlaylistItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = anthropicPalette()
    val mono = anthropicMonoFont()
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val coverZoom by animateFloatAsState(if (hovered) 1.045f else 1f, tween(280, easing = Ui.easeEnter))
    val playAlpha by animateFloatAsState(if (hovered) 1f else 0f, tween(180, easing = Ui.easeEnter))
    val shape = RoundedCornerShape(14.dp)

    var popoverOpen by remember(playlist.id) { mutableStateOf(false) }
    var graphData by remember(playlist.id) {
        mutableStateOf(
            PlaylistConstellationCache.map[playlist.id] ?: ConstellationGraphData(
                currentId = "pl-lead",
                headline = playlist.name.trim(),
                summary = playlist.description.trim().takeIf { it.isNotBlank() },
                nodes = emptyList(),
                edges = emptyList(),
                ctaLabel = "Play now",
                loading = true,
            ),
        )
    }

    LaunchedEffect(popoverOpen, playlist.id) {
        if (!popoverOpen || !graphData.loading) return@LaunchedEffect
        PlaylistConstellationCache.map[playlist.id]?.let {
            graphData = it
            return@LaunchedEffect
        }
        val loaded = loadPlaylistConstellation(playlist, bridge)
        PlaylistConstellationCache.map[playlist.id] = loaded
        graphData = loaded
    }

    val playBadge = remember(playlist.playCount) { formatPlaylistMetric(playlist.playCount) }
    val microCaption = remember(playlist.trackCount, playlist.ownerName, playlist.sourceName) {
        when {
            playlist.trackCount > 0L -> "${playlist.trackCount} 首"
            playlist.ownerName.isNotBlank() -> playlist.ownerName.trim()
            playlist.sourceName.isNotBlank() -> playlist.sourceName.trim()
            else -> "精选歌单"
        }
    }

    Column(
        modifier = modifier
            .clip(shape)
            .background(if (hovered) p.bgTertiary.copy(alpha = 0.55f) else p.bgSecondary)
            .border(1.dp, if (hovered) p.borderPrimary else p.borderSecondary, shape)
            .hoverable(hover)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = {
                popoverOpen = false
                onClick()
            })
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 顶部眉栏：`···` 展开按钮 + 曲目数/来源微标
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            AnthropicMoreTriggerWithPopover(
                open = popoverOpen,
                data = graphData,
                onOpen = { popoverOpen = true },
                onClose = { popoverOpen = false },
                onPlayNow = {
                    popoverOpen = false
                    bridge.playPluginPlaylistImmediate(playlist.id)
                },
                cardHovered = hovered,
                hoverOpenDelayMs = 2000L,
            )
            BasicText(
                text = microCaption,
                style = uiText(10.5.sp, color = p.fgQuaternary).copy(fontFamily = mono),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // 1:1 音乐封套大图主体
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(9.dp))
                .border(1.dp, p.borderSecondary.copy(alpha = 0.7f), RoundedCornerShape(9.dp)),
        ) {
            CoverImage(
                source = playlist.cover,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = coverZoom
                    scaleY = coverZoom
                },
                radius = 9.dp,
                icon = "queue_music",
                crop = true,
            )

            if (playBadge.isNotEmpty()) {
                BasicText(
                    text = playBadge,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .clip(CircleShape)
                        .background(Color(0x9E141413))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    style = uiText(10.sp, color = Color(0xFFF6F5EF)).copy(fontFamily = mono),
                    maxLines = 1,
                )
            }

            if (playAlpha > 0.02f) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(32.dp)
                        .graphicsLayer { alpha = playAlpha }
                        .clip(CircleShape)
                        .background(Color(0xEB141413))
                        .clickable {
                            popoverOpen = false
                            bridge.playPluginPlaylistImmediate(playlist.id)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(11.dp)) {
                        val path = Path().apply {
                            moveTo(size.width * 0.22f, size.height * 0.12f)
                            lineTo(size.width * 0.88f, size.height * 0.50f)
                            lineTo(size.width * 0.22f, size.height * 0.88f)
                            close()
                        }
                        drawPath(path, Color(0xFFFAF9F5))
                    }
                }
            }
        }

        BasicText(
            text = playlist.name.trim(),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 1.dp),
            style = uiText(13.5.sp, bold = true, color = p.fgPrimary).copy(lineHeight = 18.sp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private suspend fun loadPlaylistConstellation(
    item: PlaylistItem,
    bridge: ControllerBridge,
): ConstellationGraphData {
    val detail: Playlist? = withContext(Dispatchers.IO) {
        runCatching { bridge.fetchPluginPlaylist(item.id).get(8, TimeUnit.SECONDS) }.getOrNull()
    }
    val counts = LinkedHashMap<String, ArtistCandidate>()
    if (detail != null && !detail.songs.isNullOrEmpty()) {
        for (song in detail.songs) {
            val title = song.name.ifBlank { song.title }.trim()
            if (!song.artists.isNullOrEmpty()) {
                for (ref in song.artists) {
                    val cleanName = ref.name.orEmpty().trim()
                    if (cleanName.isEmpty()) continue
                    val id = ref.id.orEmpty().trim()
                    val key = id.ifEmpty { "name:$cleanName" }
                    val cur = counts[key]
                    if (cur != null) cur.count += 1
                    else counts[key] = ArtistCandidate(id, cleanName, 1, title)
                }
            } else {
                val cleanName = song.artist.orEmpty().trim()
                if (cleanName.isNotEmpty()) {
                    val id = song.artistMediaId.orEmpty().trim()
                    val key = id.ifEmpty { "name:$cleanName" }
                    val cur = counts[key]
                    if (cur != null) cur.count += 1
                    else counts[key] = ArtistCandidate(id, cleanName, 1, title)
                }
            }
        }
    }

    val top = counts.values.sortedByDescending { it.count }.take(5)
    val profiles = coroutineScope {
        top.map { cand -> async { cand to fetchArtistSafe(bridge, cand.id) } }.awaitAll()
    }
    val nodes = profiles.mapIndexed { idx, (cand, profile) ->
        val nodeId = cand.id.ifBlank { "pl-artist-$idx" }
        val avatar = profile?.artworkUrl?.takeIf { it.isNotBlank() }
            ?: profile?.coverUrl?.takeIf { it.isNotBlank() }
            ?: if (idx == 0) item.cover else ""
        ConstellationNode(
            id = nodeId,
            imageUrl = avatar,
            label = cand.name,
            eyebrow = if (idx == 0) "核心歌手" else "歌单高频 #${idx + 1}",
            detail = if (cand.sampleTrack.isNotBlank()) "《${cand.sampleTrack}》等 ${cand.count} 首" else "入选 ${cand.count} 首",
            fallbackInitial = cand.name.firstOrNull()?.uppercase() ?: "♪",
            onClick = cand.id.takeIf { it.contains(":artist:") }?.let { id ->
                { bridge.navigation.openMediaArtist(id) }
            },
        )
    }
    val edges = (0 until (nodes.size - 1).coerceAtLeast(0)).map { i ->
        ConstellationEdge(nodes[i].id, nodes[i + 1].id, similarity = 0.94 - i * 0.05)
    }
    val summary = detail?.description?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotBlank() }
        ?: item.description.replace(Regex("\\s+"), " ").trim().takeIf { it.isNotBlank() }

    return ConstellationGraphData(
        currentId = nodes.firstOrNull()?.id ?: item.id,
        headline = detail?.name?.takeIf { it.isNotBlank() } ?: item.name,
        summary = summary,
        nodes = nodes,
        edges = edges,
        ctaLabel = "Play now",
        loading = false,
    )
}
