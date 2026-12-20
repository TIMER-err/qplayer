package dev.t1m3.qplayer.desktop.kmp.ai

import dev.t1m3.qplayer.ai.*
import dev.t1m3.qplayer.app.ControllerBridge
import dev.t1m3.qplayer.model.Track
import dev.t1m3.qplayer.netease.dto.NeteaseSong
import dev.t1m3.qplayer.store.*
import java.net.URI
import java.net.URISyntaxException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Properties
import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*

internal data class AiConfig(
    val endpoint: String = "https://api.openai.com/v1",
    val model: String = "",
    val key: String = "",
    val search: String = "",
    val searchKey: String = "",
    val city: String = "",
    val excludeLiked: Boolean = false,
    val knowledgeOnly: Boolean = false,
    val dailyPhrase: Boolean = false,
) {
    val configured: Boolean get() = endpoint.isNotBlank() && model.isNotBlank()

    fun normalized(): AiConfig = copy(
        endpoint = validateAiUrl(endpoint, allowBareLoopback = true),
        search = validateAiUrl(search),
    )
}

private fun validateAiUrl(value: String, allowBareLoopback: Boolean = false): String {
    val url = value.trim()
    if (url.isEmpty()) return ""
    val bare = allowBareLoopback && "://" !in url
    val uri = try {
        URI(if (bare) "http://$url" else url)
    } catch (_: URISyntaxException) {
        throw IllegalArgumentException()
    }
    val host = uri.host?.lowercase()
    require((uri.scheme == "http" || uri.scheme == "https") && host != null && uri.userInfo == null)
    require(!bare || host == "localhost" || host == "127.0.0.1" || host == "[::1]")
    return uri.toString()
}

internal object AiConfigStore {
    private val file get() = AppDirs.credentialsFile("music-ai.bin")
    private fun cipher() = CredentialCipher(AppDirs.credentialsFile("music-ai.key"), CredentialKeyProtection.current())
    fun read(): AiConfig {
        if (!Files.exists(file)) return AiConfig()
        val p = Properties().apply { cipher().decrypt(Files.readAllBytes(file)).inputStream().use { load(it) } }
        return AiConfig(
            endpoint = p.getProperty("url", "https://api.openai.com/v1"),
            model = p.getProperty("model", ""),
            key = p.getProperty("key", ""),
            search = p.getProperty("search", ""),
            searchKey = p.getProperty("searchKey", ""),
            city = p.getProperty("city", ""),
            excludeLiked = p.getProperty("excludeLiked").toBoolean(),
            knowledgeOnly = p.getProperty("knowledgeOnly").toBoolean(),
            dailyPhrase = p.getProperty("dailyPhrase").toBoolean(),
        )
    }

    fun save(config: AiConfig) {
        val c = config.normalized()
        val p = Properties().apply {
            setProperty("url", c.endpoint)
            setProperty("model", c.model)
            setProperty("key", c.key)
            setProperty("city", c.city)
            setProperty("excludeLiked", c.excludeLiked.toString())
            setProperty("dailyPhrase", c.dailyPhrase.toString())
            setProperty("knowledgeOnly", c.knowledgeOnly.toString())
            setProperty("search", c.search)
            setProperty("searchKey", c.searchKey)
        }
        val bytes = java.io.ByteArrayOutputStream().apply { p.store(this, null) }.toByteArray()
        try {
            StorageFiles.writeCredentialBytesAtomic(file, cipher().encrypt(bytes))
        } finally {
            bytes.fill(0)
        }
    }
}

internal enum class AiTask { Dj, Daily, Timed, Chat }

internal data class DjResult(
    val name: String,
    val summary: String,
    val tracks: List<Track>,
    val songs: List<NeteaseSong>,
    val reasons: List<String>,
    val suggestions: List<String>,
    val requested: Int,
)

internal fun trackIdentity(text: String): Long = ByteBuffer.wrap(
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray()),
).long.and(Long.MAX_VALUE).coerceAtLeast(1)

private val punctuation = Regex("[\\p{P}\\p{Z}]+")
private fun normalized(s: String?) = s.orEmpty().trim().lowercase().replace(punctuation, "")

internal fun matchDjTrack(title: String, artist: String, candidates: List<Track>): Track? {
    val name = normalized(title)
    val performer = normalized(artist)
    if (name.isEmpty() || performer.isEmpty()) return null
    val matches = candidates.filter { normalized(it.title) == name }
    return matches.firstOrNull { normalized(it.artist) == performer }
        ?: matches.firstOrNull { song ->
            song.artist.orEmpty().split(Regex("[,，、/&;；]")).any { normalized(it) == performer }
        }
        ?: matches.firstOrNull { song ->
            val a = normalized(song.artist)
            a.contains(performer) || performer.contains(a)
        }
}

internal class DesktopMusicAi(private val bridge: ControllerBridge) {
    private val trackCache = ConcurrentHashMap<Long, Track>()
    private val transcripts = AiConversationHistory(AppDirs.stateFile("ai-chats").toFile())

    fun owner(): Long {
        val accounts = bridge.account.state.value
        return trackIdentity(
            accounts.sourceAccounts.filter { it.loggedIn }.sortedBy { it.providerId }
                .joinToString { it.providerId + "/" + it.displayName } + "|" + accounts.userName,
        )
    }

    suspend fun loadArchive(account: Long): AiConversationHistory.Archive = withContext(Dispatchers.IO) {
        try {
            transcripts.load(account)
        } catch (_: Exception) {
            AiConversationHistory.Archive()
        }
    }

    suspend fun saveArchive(account: Long, archive: AiConversationHistory.Archive) = withContext(Dispatchers.IO) {
        transcripts.save(account, AiConversationHistory.encode(archive))
    }

    fun toDescriptor(track: Track, reason: String = ""): NeteaseSong = NeteaseSong().apply {
        id = trackIdentity(track.canonicalId())
        name = track.title.orEmpty()
        artist = track.artist.orEmpty()
        album = track.album
        durationMs = track.durationMs
        coverUrl = track.coverUrl ?: track.coverThumbPath
        coverThumbPath = track.coverThumbPath ?: track.coverUrl
        recommendReason = reason
        trackCache[id] = track
    }

    /** 将持久化保存的 NeteaseSong 列表解析为可直接播放的 Track 列表（命中内存缓存即 0ms 返回）。 */
    suspend fun resolvePlayableTracks(songs: List<NeteaseSong>): List<Track> = withContext(Dispatchers.IO) {
        if (songs.isEmpty()) return@withContext emptyList()
        val job = currentCoroutineContext().job
        val localTitles = (bridge.djLibrary() + bridge.djCollections()).groupBy { normalized(it.title) }
        val resolved = ArrayList<Track>(songs.size)
        for (song in songs) {
            job.ensureActive()
            val cached = trackCache[song.id]
            if (cached != null) {
                resolved += cached
                continue
            }
            val title = song.name.orEmpty()
            val artist = song.artist.orEmpty()
            val local = matchDjTrack(title, artist, localTitles[normalized(title)].orEmpty())
            if (local != null) {
                trackCache[song.id] = local
                resolved += local
                continue
            }
            val candidates = try {
                bridge.searchForDj("$title $artist").get(20, TimeUnit.SECONDS)
            } catch (_: Exception) {
                emptyList()
            }
            val matched = matchDjTrack(title, artist, candidates) ?: candidates.firstOrNull()
            if (matched != null) {
                trackCache[song.id] = matched
                resolved += matched
            }
        }
        resolved
    }

    suspend fun phrase(day: LocalDate): String = withContext(Dispatchers.IO) {
        val c = AiConfigStore.read()
        if (!c.dailyPhrase || !c.configured) return@withContext ""
        val file = AppDirs.stateFile("ai-phrase-${owner()}.txt")
        if (Files.exists(file)) {
            val cached = Files.readAllLines(file)
            if (cached.firstOrNull() == day.toString()) return@withContext cached.getOrNull(1).orEmpty()
        }
        val recent = bridge.djHistory().take(8).joinToString("\n") { "${it.title} — ${it.artist}" }
        val raw = AiClient(c.endpoint, c.key, c.model, 30000).chatPlain(
            "只输出一句原创音乐寄语，12到30个汉字，不引用歌词，不推断私人经历，不输出标题或解释。",
            "今天是 $day。最近听过的歌曲，仅作音乐氛围参考：\n$recent",
        )
        val line = raw.replace(Regex("(?is)<think>.*?</think>"), "").lineSequence().map(String::trim)
            .firstOrNull { it.isNotBlank() }?.take(120).orEmpty()
        if (line.isNotBlank()) StorageFiles.writeUtf8Atomic(file, "$day\n$line")
        line
    }

    internal suspend fun buildReferences(history: String): String {
        val rnd = Random()
        val collections = bridge.djCollections()
        val recent = bridge.djHistory()
        fun sample(tracks: List<Track>, count: Int) =
            AiReference.sample(tracks.map { "${it.title} — ${it.artist}" }.distinct(), count, rnd)
        return AiReference.block(
            sample(recent.take(40), 10) + sample(collections, 6),
            if (history.isBlank()) emptyList() else listOf(history.takeLast(1500)),
            AiReference.angles(rnd),
        )
    }

    internal suspend fun buildResolver(job: Job): DailyVibeCuration.Resolver {
        val localTitles = (bridge.djLibrary() + bridge.djCollections()).groupBy { normalized(it.title) }
        return DailyVibeCuration.Resolver { title, artist ->
            job.ensureActive()
            val local = matchDjTrack(title, artist, localTitles[normalized(title)].orEmpty())
            if (local != null) return@Resolver toDescriptor(local)
            val candidates = runBlocking { bridge.searchForDj("$title $artist") }.get(25, TimeUnit.SECONDS)
            matchDjTrack(title, artist, candidates)?.let { toDescriptor(it) }
        }
    }

    /** 读取本地已缓存的今日 3 组歌单与当前时段歌单（不触发网络请求）。 */
    suspend fun loadCachedHomeCatalogs(ownerId: String): Pair<DailyVibeCuration.Catalog, DailyVibeCuration.Catalog> =
        withContext(Dispatchers.IO) {
            val today = LocalDate.now().toString()
            val period = TimeVibePeriod.at(LocalDateTime.now())
            val dailyFile = AppDirs.stateFile("ai-daily-$ownerId.json")
            val timedFile = AppDirs.stateFile("ai-timed-$ownerId.json")
            val dailyJson = if (Files.exists(dailyFile)) Files.readString(dailyFile) else ""
            val timedJson = if (Files.exists(timedFile)) Files.readString(timedFile) else ""
            DailyVibeCuration.restore(dailyJson, today, ownerId) to
                DailyVibeCuration.restore(timedJson, period.key, ownerId)
        }

    /**
     * 生成或修订单个首页 AI 歌单槽位（slot 0..2 为今日三组歌单，slot 3 为当前时段歌单）。
     */
    suspend fun generateOrReviseHomeSlot(
        c: AiConfig,
        slot: Int,
        fresh: Boolean,
        revisePrompt: String = "",
        progress: (Int, Int) -> Unit,
    ): DailyVibeCuration.Playlist = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext().job
        val client = AiClient(c.endpoint, c.key, c.model, 60000)
        val ownerId = owner().toString()
        val timed = slot == 3
        val period = TimeVibePeriod.at(LocalDateTime.now())
        val dayKey = if (timed) period.key else LocalDate.now().toString()
        val file = AppDirs.stateFile("ai-${if (timed) "timed" else "daily"}-$ownerId.json")
        val json = if (Files.exists(file)) Files.readString(file) else ""
        val catalog = DailyVibeCuration.restore(json, dayKey, ownerId)
        val cached = catalog.playlists.find { it.slot == slot }
        val revise = revisePrompt.isNotBlank() && cached != null
        if (!fresh && !revise && cached != null) return@withContext cached

        val references = buildReferences("")
        val location = c.city.trim().split(Regex("\\s+"))
        val weather = if (!c.knowledgeOnly && !timed && location.size >= 2) {
            ChinaWeatherFacts.lookup(location[0], location[1], location.getOrNull(2).orEmpty(), java.time.ZonedDateTime.now(), 8000)
        } else ""
        val recommender = DailyVibeCuration.Recommender { request, refs, count ->
            job.ensureActive()
            client.generatePlaylist("", request, count, weather, refs)
        }
        AiSongMatcher(buildResolver(job)).use { matcher ->
            val reporter = DailyVibeCuration.Progress { n, total -> job.ensureActive(); progress(n, total) }
            val batch = object : DailyVibeCuration.Resolver {
                override fun resolve(title: String, artist: String) = matcher.resolve(title, artist)
                override fun resolveBatch(
                    rows: List<AiPlaylistResult.Song>,
                    target: Int,
                    excluded: Set<Long>,
                    p: DailyVibeCuration.Progress,
                ) = matcher.match(rows, target, excluded, p) { job.ensureActive() }
            }
            val playlist = when {
                revise -> DailyVibeCuration.revise(catalog, slot, revisePrompt, references, recommender, batch, reporter)
                    .playlists.first { it.slot == slot }
                timed -> DailyVibeCuration.generateTimed(period.prompt(), references, recommender, batch, reporter)
                else -> DailyVibeCuration.generate(
                    slot, references, catalog.playlists.filter { it.slot != slot }, recommender, batch, reporter,
                )
            }
            job.ensureActive()
            catalog.playlists.removeIf { it.slot == slot }
            catalog.playlists.add(playlist)
            catalog.playlists.sortBy { it.slot }
            StorageFiles.writeUtf8Atomic(file, DailyVibeCuration.encode(catalog))
            playlist
        }
    }

    /**
     * AI 对话式点歌/聊音乐：
     * 若用户请求听歌/推荐，保底匹配不少于 10 首（或用户指定数量）真实可播放歌曲，
     * 返回包含封面、推荐理由与可点击卡片的完整 [DjResult]。
     */
    suspend fun chatTurn(
        c: AiConfig,
        prompt: String,
        history: String,
        progress: (Int, Int) -> Unit,
    ): DjResult = withContext(Dispatchers.IO) {
        val job = currentCoroutineContext().job
        val client = AiClient(c.endpoint, c.key, c.model, 60000)
        val references = buildReferences(history)
        val requestedCount = Regex("""(\d+)\s*(?:首|songs?)""", RegexOption.IGNORE_CASE).find(prompt)
            ?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 30)
        val minTarget = requestedCount ?: 10
        val askCount = maxOf(14, minTarget + 4)

        val news = if (!c.knowledgeOnly && prompt.isNotBlank() && WebLookup.wantsFreshness(prompt) &&
            WebLookup.searchEndpoint(c.search, c.searchKey, c.endpoint).isNotEmpty()
        ) WebLookup.search(c.search, c.searchKey, c.endpoint, c.key, prompt, 8000) else ""
        val location = c.city.trim().split(Regex("\\s+"))
        val weather = if (!c.knowledgeOnly && location.size >= 2 && WebEvidence.weatherRequest(prompt)) {
            ChinaWeatherFacts.lookup(location[0], location[1], location.getOrNull(2).orEmpty(), java.time.ZonedDateTime.now(), 8000)
        } else ""
        val web = listOf(news, weather).filter(String::isNotBlank).joinToString("\n")

        val enhancedPrompt = if (requestedCount == null) {
            "$prompt\n（如果是点歌或推荐歌单请求，请给出至少 $askCount 首真实原唱歌曲以确保最终匹配不少于 $minTarget 首，并为每首写一句推荐理由。）"
        } else prompt

        val answer = AiMusicConversation.askWithWeb(client, references, history, enhancedPrompt, false, web)
        job.ensureActive()
        if (answer.songs.isEmpty()) {
            return@withContext DjResult(
                name = answer.playlistName.orEmpty(),
                summary = answer.summary.orEmpty(),
                tracks = emptyList(),
                songs = emptyList(),
                reasons = emptyList(),
                suggestions = answer.suggestions.orEmpty(),
                requested = 0,
            )
        }

        AiSongMatcher(buildResolver(job)).use { matcher ->
            val reporter = DailyVibeCuration.Progress { n, total -> job.ensureActive(); progress(n, total) }
            val matchedSongs = matcher.match(answer.songs, maxOf(minTarget, answer.songs.size), emptySet(), reporter) {
                job.ensureActive()
            }.toMutableList()

            // 若首次匹配不足保底曲数（默认 10 首），自动补齐一轮，避免出现少于 10 首的半成品列表。
            if (matchedSongs.size < minTarget) {
                val deficit = (minTarget - matchedSongs.size + 4).coerceAtLeast(6)
                val tried = (answer.songs.map { "${it.title} — ${it.artist}" } +
                    matchedSongs.map { "${it.name} — ${it.artist}" }).distinct().joinToString("；")
                val followUp = "继续同一需求「$prompt」：已有 ${matchedSongs.size} 首匹配成功，请再补充 $deficit 首不重复的真实原唱歌曲，" +
                    "不要重复这些已尝试歌曲：$tried"
                val extra = try {
                    client.generatePlaylist("", followUp, deficit, web, references)
                } catch (_: Exception) {
                    null
                }
                if (extra != null && extra.songs.isNotEmpty()) {
                    val excludedIds = matchedSongs.map { it.id }.toSet()
                    val baseCount = matchedSongs.size
                    val extraMatched = matcher.match(
                        extra.songs,
                        minTarget - baseCount,
                        excludedIds,
                        DailyVibeCuration.Progress { n, _ -> progress(baseCount + n, minTarget) },
                    ) { job.ensureActive() }
                    matchedSongs.addAll(extraMatched)
                }
            }

            val playableTracks = matchedSongs.mapNotNull { trackCache[it.id] }
            val syncedSongs = matchedSongs.filter { trackCache.containsKey(it.id) }
            DjResult(
                name = answer.playlistName.orEmpty().ifBlank { prompt.take(24) },
                summary = answer.summary.orEmpty(),
                tracks = playableTracks,
                songs = syncedSongs,
                reasons = syncedSongs.map { it.recommendReason.orEmpty() },
                suggestions = answer.suggestions.orEmpty(),
                requested = maxOf(minTarget, answer.songs.size),
            )
        }
    }
}
