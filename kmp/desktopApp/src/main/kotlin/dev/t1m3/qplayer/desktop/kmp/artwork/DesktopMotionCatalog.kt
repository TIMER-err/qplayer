package dev.t1m3.qplayer.desktop.kmp.artwork

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.t1m3.qplayer.artwork.AppleMotionArtwork
import dev.t1m3.qplayer.store.AppDirs
import dev.t1m3.qplayer.store.StorageFiles
import dev.t1m3.qplayer.util.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Same album-first, recording-verified fallback as the mobile catalog resolver. */
internal object DesktopMotionCatalog {
    private val lock = Mutex()
    private var catalogToken = ""
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }
    private class HttpFailure(val status: Int) : Exception("Apple artwork HTTP $status")
    private data class Query(val album: String, val artist: String, val title: String, val storefront: String)
    private data class Cached(val query: Query, val cover: AppleMotionArtwork.Cover?, val expires: Long)
    private val recent = object : LinkedHashMap<Query, Cached>(64, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Query, Cached>?) = size > 64
    }

    private val gson = Gson()
    private val index by lazy { AppDirs.cacheDir().resolve("motion-artwork/catalog-v7.json") }
    private val tokenFile by lazy { AppDirs.cacheDir().resolve("motion-artwork/web-token.txt") }
    private var restored = false
    private var tokenRestored = false

    private fun restoreIndex(now: Long) {
        if (restored) return
        restored = true
        if (!index.toFile().isFile) return
        runCatching {
            gson.fromJson(StorageFiles.readUtf8(index), Array<Cached>::class.java)
                .filter { it.expires > now }.takeLast(64).forEach { entry ->
                    val cover = entry.cover
                    if (cover == null || listOf(cover.square, cover.tall).filter(String::isNotBlank)
                            .all(AppleMotionArtwork::isAppleHttps)) recent[entry.query] = entry
                }
        }.onFailure { Logger.warn("motion-artwork: unable to restore artwork cache: {}", it.message) }
    }

    suspend fun resolve(album: String, artist: String, title: String, storefront: String = "us"): AppleMotionArtwork.Cover? =
        withContext(Dispatchers.IO) {
            if (artist.isBlank() || (album.isBlank() && title.isBlank())) return@withContext null
            val normalizedStorefront = storefront.lowercase(Locale.ROOT).takeIf { it.matches(Regex("[a-z]{2}")) } ?: "us"
            val cacheKey = Query(
                album = album.trim().lowercase(Locale.ROOT),
                artist = artist.trim().lowercase(Locale.ROOT),
                title = title.trim().lowercase(Locale.ROOT),
                storefront = "album-collabs-v7|$normalizedStorefront",
            )
            val rawQuery = Query(album.trim(), artist.trim(), title.trim(), normalizedStorefront)
            lock.withLock {
                val now = System.currentTimeMillis()
                restoreIndex(now)
                recent[cacheKey]?.takeIf { it.expires > now }?.let { cached ->
                    Logger.info(
                        "motion-artwork: cache {} for album='{}' artist='{}' title='{}'",
                        if (cached.cover != null) "HIT" else "MISS",
                        rawQuery.album,
                        rawQuery.artist,
                        rawQuery.title,
                    )
                    return@withLock cached.cover
                }
                val cover = try {
                    search(rawQuery.album, rawQuery.artist, rawQuery.title, normalizedStorefront)
                } catch (failure: HttpFailure) {
                    if (failure.status !in setOf(401, 403)) throw failure
                    Logger.warn("motion-artwork: catalog HTTP {}, falling back to public album page", failure.status)
                    publicAlbumCover(rawQuery)
                } catch (failure: IllegalStateException) {
                    Logger.warn("motion-artwork: {}, falling back to public album page", failure.message)
                    publicAlbumCover(rawQuery)
                }
                currentCoroutineContext().ensureActive()
                if (cover != null) {
                    Logger.info(
                        "motion-artwork: resolved album='{}' artist='{}' -> matched='{}' square={} tall={}",
                        rawQuery.album,
                        rawQuery.artist,
                        cover.album,
                        cover.square.isNotBlank(),
                        cover.tall.isNotBlank(),
                    )
                } else {
                    Logger.info(
                        "motion-artwork: no editorial video for album='{}' artist='{}' title='{}'",
                        rawQuery.album,
                        rawQuery.artist,
                        rawQuery.title,
                    )
                }
                recent[cacheKey] = Cached(cacheKey, cover, now + if (cover == null) 86_400_000L else 7 * 86_400_000L)
                runCatching { StorageFiles.writeUtf8Atomic(index, gson.toJson(recent.values)) }
                    .onFailure { Logger.warn("motion-artwork: unable to persist artwork cache: {}", it.message) }
                cover
            }
        }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8)

    private suspend fun search(album: String, artist: String, title: String,
        storefront: String): AppleMotionArtwork.Cover? {
        var bearer = webToken()
        val chineseRelease = artist.any { it in '\u3400'..'\u9fff' } ||
            album.any { it in '\u3400'..'\u9fff' } ||
            title.any { it in '\u3400'..'\u9fff' }
        val preferred = storefront.lowercase(Locale.ROOT).takeIf { it.matches(Regex("[a-z]{2}")) } ?: "us"
        val regions = (if (chineseRelease) listOf("cn", preferred, "us", "hk")
            else listOf(preferred, "us", "gb")).distinct().take(3)
        val locale = if (chineseRelease) "&l=zh-Hans-CN" else ""
        suspend fun catalog(path: String): String {
            val url = "https://amp-api.music.apple.com/v1/catalog/$path$locale"
            return try { fetch(url, bearer).toString(Charsets.UTF_8) }
            catch (failure: HttpFailure) {
                if (failure.status != 401 && failure.status != 403) throw failure
                bearer = webToken(refresh = true)
                fetch(url, bearer).toString(Charsets.UTF_8)
            }
        }
        val details = mutableMapOf<Pair<String, String>, String>()
        suspend fun detail(region: String, id: String): String? {
            val key = region to id
            details[key]?.let { return it }
            return try {
                catalog("$region/albums/$id?extend=editorialVideo&include=tracks&limit%5Btracks%5D=100")
                    .also { details[key] = it }
            } catch (failure: HttpFailure) { if (failure.status == 404) null else throw failure }
        }
        val recordings = mutableSetOf<String>()
        val searched = mutableSetOf<Triple<String, String, String>>()
        val parentSearches = mutableListOf<Pair<String, String>>()
        val albumSearches = mutableMapOf<Triple<String, String, String>, String>()
        suspend fun albumSearch(region: String, name: String, author: String): String {
            val key = Triple(region, name, author)
            albumSearches[key]?.let { return it }
            val term = encode("$name $author")
            return catalog("$region/search?term=$term&types=albums&limit=15&extend=editorialVideo")
                .also { albumSearches[key] = it }
        }
        // The source album is authoritative when both its name and artist match.
        // Do not require a song search/ISRC before accepting that album's artwork.
        val artistQueries = AppleMotionArtwork.artistQueries(artist).take(4)
        if (album.isNotBlank()) for (region in regions) for (queryArtist in artistQueries) {
            val albums = try { albumSearch(region, album.trim(), queryArtist) }
                catch (failure: HttpFailure) { if (failure.status == 404) continue else throw failure }
            parentSearches += region to albums
            AppleMotionArtwork.parseSearch(albums, album, artist)?.let { return it }
            for (id in AppleMotionArtwork.candidateAlbumIds(albums, album, artist, true).take(3)) {
                detail(region, id)?.let { AppleMotionArtwork.parseAlbum(it, album, artist)?.let { return it } }
            }
        }
        suspend fun officialAlbum(region: String, mapped: AppleMotionArtwork.CatalogAlbum,
            verifiedArtist: String): AppleMotionArtwork.Cover? {
            val official = mapped.id.takeIf { it.isNotBlank() }?.let { detail(region, it) }
            if (title.isBlank()) return official?.let { AppleMotionArtwork.parseAlbum(it, mapped.name, verifiedArtist) }
            val identities = if (mapped.recording.isNotBlank()) setOf(mapped.recording) else official?.let {
                AppleMotionArtwork.matchingTrackIsrcs(it, mapped.name, title, verifiedArtist)
            }.orEmpty()
            if (identities.isEmpty()) return null
            recordings += identities
            official?.let { AppleMotionArtwork.parseContainingAlbum(it, title, verifiedArtist, identities)?.let { return it } }
            // Search Apple's own album name, never a NetEase single's display name.
            if (!searched.add(Triple(region, mapped.name, verifiedArtist))) return null
            val albums = albumSearch(region, mapped.name, verifiedArtist)
            parentSearches += region to albums
            for (id in AppleMotionArtwork.candidateAlbumIds(albums, mapped.name, verifiedArtist, true).take(3)) {
                val candidate = detail(region, id) ?: continue
                AppleMotionArtwork.parseContainingAlbum(candidate, title, verifiedArtist, identities)?.let { return it }
            }
            return null
        }
        if (title.isNotBlank()) {
            // Fallback: verified Apple song -> its canonical album name/ID -> artwork.
            for (queryArtist in artistQueries.take(2)) {
                val term = encode("$title $queryArtist")
                for (region in regions) {
                    val songs = try {
                        catalog("$region/search?term=$term&types=songs&limit=15&include%5Bsongs%5D=albums")
                    } catch (failure: HttpFailure) { if (failure.status == 404) continue else throw failure }
                    for (mapped in AppleMotionArtwork.catalogSongAlbums(songs, album, title, artist).take(4)) {
                        officialAlbum(region, mapped, mapped.artist)?.let { return it }
                    }
                }
            }
        }
        // Public iTunes song metadata is a fallback when a regional catalog misses the track.
        try {
            val entity = if (title.isBlank()) "album" else "song"
            for (queryArtist in artistQueries.take(2)) {
                val term = encode("${title.ifBlank { album }} $queryArtist")
                val json = fetch("https://itunes.apple.com/search?term=$term&entity=$entity&country=US&limit=15").toString(Charsets.UTF_8)
                for (mapped in AppleMotionArtwork.itunesAlbums(json, album, title, artist).take(4)) {
                    // iTunes aliases are untrusted until the localized album's tracks verify them.
                    officialAlbum("us", mapped, artist)?.let { return it }
                }
            }
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            Logger.warn("motion-artwork: iTunes metadata mapping unavailable: {}", failure.javaClass.simpleName)
        }
        if (title.isNotBlank() && recordings.isNotEmpty()) {
            // A song may only point to its standalone single. Search the same artist's
            // albums, but accept a parent only when that exact song AND ISRC is present.
            for (queryArtist in artistQueries.take(2)) {
                val query = encode(queryArtist)
                for (region in regions) {
                    parentSearches += region to catalog("$region/search?term=$query&types=albums&limit=15&extend=editorialVideo")
                }
            }
            val parents = parentSearches.flatMap { (region, json) ->
                AppleMotionArtwork.candidateAlbumIds(json, "", artist, false).map { region to it }
            }.distinct().take(6)
            for ((region, id) in parents) {
                detail(region, id)?.let {
                    AppleMotionArtwork.parseContainingAlbum(it, title, artist, recordings)?.let { return it }
                }
            }
        }
        return null
    }

    // Some storefronts serve public album pages while the catalog API requires authorization.
    // Link a song search to the album header only after checking both public store IDs.
    private suspend fun publicAlbumCover(query: Query): AppleMotionArtwork.Cover? {
        val chineseRelease = query.artist.any { it in '\u3400'..'\u9fff' } ||
            query.album.any { it in '\u3400'..'\u9fff' } ||
            query.title.any { it in '\u3400'..'\u9fff' }
        val storefronts = (if (chineseRelease) listOf("cn", query.storefront, "us", "hk")
            else listOf(query.storefront, "us", "gb", "cn")).filter { it.matches(Regex("[a-z]{2}")) }.distinct()
        val artistQueries = AppleMotionArtwork.artistQueries(query.artist).take(2)
        val entity = if (query.title.isBlank()) "album" else "song"
        for (queryArtist in artistQueries) {
            val term = encode("${query.title.ifBlank { query.album }} $queryArtist")
            for (region in storefronts) {
                val rows = fetch("https://itunes.apple.com/search?entity=$entity&term=$term&country=$region&limit=15")
                    .toString(Charsets.UTF_8)
                val candidates = AppleMotionArtwork.itunesAlbums(rows, query.album, query.title, query.artist)
                    .sortedByDescending { AppleMotionArtwork.albumSimilarity(query.album, it.name) }
                val results = JsonParser.parseString(rows).asJsonObject.getAsJsonArray("results") ?: continue
                for (album in candidates.filter { AppleMotionArtwork.artistSimilarity(query.artist, it.artist) >= .45 }.take(3)) {
                    val trackIds = results.map { it.asJsonObject }.filter { row ->
                        row["collectionId"]?.asString == album.id &&
                            AppleMotionArtwork.artistSimilarity(query.artist, row["artistName"]?.asString) >= .45 &&
                            AppleMotionArtwork.itunesAlbums("""{"results":[$row]}""", query.album, query.title, query.artist).isNotEmpty()
                    }.mapNotNull { it["trackId"]?.asString }.toSet()
                    // Treat a regional redirect to a generic landing page as a miss.
                    for (pageRegion in (listOf(region) + storefronts).distinct()) {
                        val html = try {
                            fetch("https://music.apple.com/$pageRegion/album/${album.id}", maxBytes = 5 * 1024 * 1024)
                                .toString(Charsets.UTF_8)
                        } catch (failure: HttpFailure) { if (failure.status == 404) continue else throw failure }
                        publicPageCover(html, album, query.artist, trackIds, query.title.isNotBlank())?.let { return it }
                    }
                }
            }
        }
        return null
    }

    private val albumSchema = Regex("""<script\b[^>]*type="application/ld\+json"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)
    private val pageData = Regex("""<script\b[^>]*id="serialized-server-data"[^>]*>(.*?)</script>""", RegexOption.DOT_MATCHES_ALL)

    private fun publicPageCover(html: String, album: AppleMotionArtwork.CatalogAlbum, artist: String,
                                trackIds: Set<String>, verifyTrack: Boolean): AppleMotionArtwork.Cover? {
        val schema = albumSchema.findAll(html).map { JsonParser.parseString(it.groupValues[1]) }
            .firstOrNull { it.isJsonObject && it.asJsonObject["@type"]?.asString == "MusicAlbum" }?.asJsonObject ?: return null
        val name = schema["name"]?.asString ?: return null
        if (AppleMotionArtwork.albumSimilarity(name, album.name) < .55 ||
            schema["url"]?.asString?.substringAfterLast('/') != album.id) return null
        val author = schema.getAsJsonArray("byArtist")?.mapNotNull { it.asJsonObject["name"]?.asString }
            ?.firstOrNull { AppleMotionArtwork.artistSimilarity(artist, it) >= .45 } ?: return null
        if (verifyTrack && schema.getAsJsonArray("tracks")?.none {
                it.asJsonObject["url"]?.asString?.substringAfterLast('/') in trackIds
            } != false) return null
        val data = pageData.find(html)?.groupValues?.get(1) ?: return null
        val pages = JsonParser.parseString(data).asJsonObject.getAsJsonArray("data") ?: return null
        for (page in pages) {
            val sections = page.asJsonObject.getAsJsonObject("data")?.getAsJsonArray("sections") ?: continue
            val header = sections.map { it.asJsonObject }.firstOrNull {
                it["itemKind"]?.asString == "containerDetailHeaderLockup"
            }?.getAsJsonArray("items")?.firstOrNull()?.asJsonObject ?: continue
            val descriptor = header.getAsJsonObject("contentDescriptor") ?: continue
            if (descriptor["kind"]?.asString != "album" ||
                descriptor.getAsJsonObject("identifiers")?.get("storeAdamID")?.asString != album.id) continue
            val videos = JsonObject()
            for (field in listOf("videoArtwork", "tallVideoArtwork")) {
                header.get(field)?.takeIf { it.isJsonObject }?.asJsonObject?.getAsJsonObject("dictionary")
                    ?.entrySet()?.forEach { (key, value) -> videos.add(key, value) }
            }
            val attrs = JsonObject().apply {
                addProperty("name", name)
                addProperty("artistName", author)
                add("editorialVideo", videos)
                header.getAsJsonObject("artwork")?.get("dictionary")?.let { add("artwork", it) }
            }
            return AppleMotionArtwork.parseAlbum("""{"data":[{"attributes":$attrs}]}""", album.name, artist)
        }
        return null
    }

    suspend fun mediaVariant(master: String, preferredWidth: Int = 480): String {
        if (!URI(master).path.endsWith(".m3u8", ignoreCase = true)) return master
        val lines = fetch(master, maxBytes = 256 * 1024).toString(Charsets.UTF_8).lines()
        val variants = lines.zipWithNext().mapNotNull { (info, path) ->
            if (!info.startsWith("#EXT-X-STREAM-INF:") || path.isBlank() || path.startsWith("#")) return@mapNotNull null
            val width = Regex("""RESOLUTION=(\d+)x""").find(info)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
            val url = URI(master).resolve(path.trim()).toString()
            if (!AppleMotionArtwork.isAppleHttps(url)) return@mapNotNull null
            val hdrPenalty = if (info.contains("VIDEO-RANGE=PQ") || info.contains("VIDEO-RANGE=HLG")) 5000 else 0
            val hevcPenalty = if (info.contains("hvc1", ignoreCase = true) || info.contains("hev1", ignoreCase = true)) 400 else 0
            url to kotlin.math.abs(width - preferredWidth) + hdrPenalty + hevcPenalty
        }
        return variants.minByOrNull { it.second }?.first ?: master
    }

    /**
     * Apple Music HLS media playlists store all byte-range segments inside one contiguous fMP4 file
     * (`#EXT-X-MAP:URI="...-.mp4"`). Resolving and downloading that MP4 directly via OkHttp avoids
     * FFmpeg's single-file fMP4 byte-range HLS bug that truncates clips after the first segment (~3–6 s).
     */
    suspend fun directSingleFileMp4(variantUrl: String): String? {
        val uri = URI(variantUrl)
        if (!uri.path.endsWith(".m3u8", ignoreCase = true)) {
            return variantUrl.takeIf { uri.path.endsWith(".mp4", ignoreCase = true) && AppleMotionArtwork.isAppleHttps(it) }
        }
        val lines = fetch(variantUrl, maxBytes = 256 * 1024).toString(Charsets.UTF_8).lines()
        val mapUri = lines.firstNotNullOfOrNull { line ->
            if (!line.startsWith("#EXT-X-MAP:")) null
            else Regex("""URI="([^"]+)"""").find(line)?.groupValues?.get(1)?.trim()
        }
        val segmentUris = lines
            .map(String::trim)
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .distinct()
        val singleRel = when {
            segmentUris.size == 1 && (mapUri == null || mapUri == segmentUris[0]) -> segmentUris[0]
            segmentUris.isEmpty() && mapUri != null -> mapUri
            else -> return null
        }
        if (!singleRel.endsWith(".mp4", ignoreCase = true)) return null
        val resolved = uri.resolve(singleRel).toString()
        return resolved.takeIf(AppleMotionArtwork::isAppleHttps)
    }

    private suspend fun webToken(refresh: Boolean = false): String {
        val now = System.currentTimeMillis() / 1000
        if (!refresh && !tokenRestored) {
            tokenRestored = true
            if (tokenFile.toFile().isFile) {
                runCatching { StorageFiles.readUtf8(tokenFile).trim() }.getOrNull()?.let { saved ->
                    if (AppleMotionArtwork.tokenExpires(saved) > now + 3600) catalogToken = saved
                }
            }
        }
        if (!refresh && AppleMotionArtwork.tokenExpires(catalogToken) > now + 3600) return catalogToken
        val page = fetch("https://music.apple.com/us/browse", maxBytes = 4 * 1024 * 1024).toString(Charsets.UTF_8)
        var token = AppleMotionArtwork.findWebToken(page, now)
        if (token.isEmpty()) {
            val scripts = AppleMotionArtwork.scriptUrls(page).sortedBy { if (it.contains("/index")) 0 else 1 }
            for (script in scripts) {
                val content = fetch(script, maxBytes = 8 * 1024 * 1024).toString(Charsets.UTF_8)
                token = AppleMotionArtwork.findWebToken(content, now)
                if (token.isNotEmpty()) break
            }
        }
        check(token.isNotEmpty()) { "Apple web artwork token unavailable" }
        catalogToken = token
        runCatching { StorageFiles.writeUtf8Atomic(tokenFile, token) }
            .onFailure { Logger.warn("motion-artwork: unable to persist web artwork token: {}", it.message) }
        return token
    }

    internal suspend fun fetch(address: String, token: String = "", maxBytes: Int = 2 * 1024 * 1024): ByteArray {
        var addressToLoad = address
        val job = currentCoroutineContext()
        repeat(4) {
            job.ensureActive()
            check(AppleMotionArtwork.isAppleHttps(addressToLoad)) { "Unexpected artwork URL" }
            val uri = URI(addressToLoad)
            val requestBuilder = Request.Builder()
                .url(addressToLoad)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/126.0.0.0 Safari/537.36")
                // Java HttpURLConnection silently strips restricted Origin headers on desktop JVM,
                // causing Apple's amp-api (which validates root_https_origin) to return 401.
                // OkHttp sends Origin verbatim on both JVM and GraalVM native image.
                .header("Origin", "https://music.apple.com")
                .header("Referer", "https://music.apple.com/")
            if (token.isNotBlank() && uri.host == "amp-api.music.apple.com") {
                requestBuilder.header("Authorization", "Bearer $token")
            }
            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                val status = response.code
                if (status in listOf(301, 302, 303, 307, 308)) {
                    val location = response.header("Location") ?: error("Missing artwork redirect")
                    addressToLoad = uri.resolve(location).toString()
                } else {
                    if (status != 200) throw HttpFailure(status)
                    val body = response.body ?: error("Empty artwork response")
                    val contentLength = body.contentLength()
                    check(contentLength <= maxBytes) { "Artwork response too large" }
                    val output = ByteArrayOutputStream()
                    body.byteStream().use { input ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            job.ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            check(output.size() + count <= maxBytes) { "Artwork response too large" }
                            output.write(buffer, 0, count)
                        }
                    }
                    if (contentLength >= 0) {
                        check(output.size().toLong() == contentLength) { "Incomplete artwork response" }
                    }
                    return output.toByteArray()
                }
            }
        }
        error("Too many artwork redirects")
    }

}
