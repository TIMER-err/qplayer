package dev.t1m3.qplayer.desktop.kmp.artwork

import com.google.gson.*
import dev.t1m3.qplayer.artwork.AppleAlbumEditorial
import dev.t1m3.qplayer.artwork.AppleArtistArtwork
import dev.t1m3.qplayer.artwork.AppleMotionArtwork
import dev.t1m3.qplayer.store.AppDirs
import dev.t1m3.qplayer.store.StorageFiles
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URLEncoder
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request

internal data class EditorialTile(
    val name: String,
    val url: String,
    val image: String,
    val detail: String,
    val explicit: Boolean,
)

internal data class ArtistEditorial(
    val artwork: AppleArtistArtwork.Artwork,
    val featured: List<EditorialTile>,
    val albums: List<EditorialTile>,
    val singles: List<EditorialTile>,
    val videos: List<EditorialTile>,
    val color: String,
)

internal data class AlbumEditorial(
    val notes: String,
    val image: String,
    val color: String,
    val meta: String,
    val footer: String,
    val explicit: Boolean,
    val square: String,
    val tall: String,
    val explicitTracks: Set<String>,
    val url: String,
)

private fun JsonObject.obj(k: String) =
    get(k)?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()

private fun JsonObject.str(k: String) = get(k)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

private fun JsonObject.rows(k: String) =
    get(k)
        ?.takeIf { it.isJsonArray }
        ?.asJsonArray
        ?.mapNotNull { it.takeIf { it.isJsonObject }?.asJsonObject }
        .orEmpty()

private fun JsonObject.pic(k: String) = obj(k).obj("dictionary")

private fun JsonObject.image(size: Int): String {
    val w = str("width").toIntOrNull() ?: size
    val h = str("height").toIntOrNull() ?: size
    return str("url")
        .replace("{w}", size.toString())
        .replace("{h}", (size.toLong() * h / w.coerceAtLeast(1)).coerceIn(1, 2400).toString())
        .replace("{c}", "bb")
        .replace("{f}", "jpg")
        .takeIf(AppleMotionArtwork::isAppleHttps)
        .orEmpty()
}

private fun tile(row: JsonObject): EditorialTile? {
    val item = if (row.has("horizontalLockup")) row.obj("horizontalLockup") else row
    val name =
        item.str("title").ifBlank { item.rows("titleLinks").firstOrNull()?.str("title").orEmpty() }
    val url = item.obj("contentDescriptor").str("url")
    if (name.isBlank() || !AppleMotionArtwork.isAppleHttps(url)) return null
    return EditorialTile(
        name,
        url,
        item.pic("artwork").image(512),
        item
            .rows("subtitleLinks")
            .joinToString(" · ") { it.str("title") }
            .ifBlank { item.str("subtitle") },
        item.str("showExplicitBadge") == "true",
    )
}

/**
 * Public editorial pages use the same artist, album and video dictionaries as the Android catalog.
 */
internal object DesktopEditorial {
    /**
     * Apple lookups send the artist/album being viewed to Apple, so they run only while the
     * user has enabled `desktopAppleEditorial` (off by default). Main.kt keeps this in sync.
     */
    @Volatile var enabled = false

    private val pageData =
        Regex(
            """<script\b[^>]*id="serialized-server-data"[^>]*>(.*?)</script>""",
            RegexOption.DOT_MATCHES_ALL,
        )

    private fun encode(s: String) = URLEncoder.encode(s, Charsets.UTF_8)

    private fun regions() =
        listOf(Locale.getDefault().country.lowercase(Locale.ROOT), "cn", "us")
            .filter { it.matches(Regex("[a-z]{2}")) }
            .distinct()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    /**
     * GET a public Apple page or iTunes Search result. Every hop, redirects included, must stay
     * on an Apple https host; the body is capped. No credentials or browser impersonation.
     */
    private suspend fun fetch(address: String, maxBytes: Int = 8 * 1024 * 1024): String =
        withContext(Dispatchers.IO) {
            var url = address
            repeat(4) {
                currentCoroutineContext().ensureActive()
                check(AppleMotionArtwork.isAppleHttps(url)) { "Unexpected editorial URL" }
                val request = Request.Builder().url(url).header("User-Agent", "QPlayer").build()
                httpClient.newCall(request).execute().use { response ->
                    if (response.code in 300..399) {
                        val location = response.header("Location") ?: error("Missing editorial redirect")
                        url = URI(url).resolve(location).toString()
                        return@use
                    }
                    if (response.code != 200) error("Apple editorial HTTP ${response.code}")
                    val body = response.body
                    check(body.contentLength() <= maxBytes) { "Editorial response too large" }
                    val out = ByteArrayOutputStream()
                    body.byteStream().use { input ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            check(out.size() + n <= maxBytes) { "Editorial response too large" }
                            out.write(buffer, 0, n)
                        }
                    }
                    return@withContext out.toString(Charsets.UTF_8)
                }
            }
            error("Too many editorial redirects")
        }

    private suspend fun response(url: String): String? =
        try {
            fetch(url)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    private suspend fun sections(kind: String, id: String): List<JsonObject> {
        if (!id.matches(Regex("[0-9]+"))) return emptyList()
        val expected = if (kind == "artist") "artistDetailHeader" else "containerDetailHeaderLockup"
        for (region in regions()) {
            val html = response("https://music.apple.com/$region/$kind/$id") ?: continue
            val data = pageData.find(html)?.groupValues?.get(1) ?: continue
            for (page in JsonParser.parseString(data).asJsonObject.rows("data")) {
                val parts = page.obj("data").rows("sections")
                val header =
                    parts
                        .firstOrNull { it.str("itemKind") == expected }
                        ?.rows("items")
                        ?.firstOrNull() ?: continue
                val identity = header.obj("contentDescriptor")
                if (
                    identity.str("kind") == kind &&
                        identity.obj("identifiers").str("storeAdamID") == id
                )
                    return parts
            }
        }
        return emptyList()
    }

    private suspend fun cached(key: String, load: suspend () -> JsonObject?): JsonObject? =
        withContext(Dispatchers.IO) {
            val hash =
                MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") {
                    "%02x".format(it)
                }
            val file = AppDirs.cacheDir().resolve("apple-editorial-v1").resolve("$hash.json")
            if (
                Files.exists(file) &&
                    System.currentTimeMillis() - Files.getLastModifiedTime(file).toMillis() <
                        7 * 86400000L
            ) {
                runCatching { JsonParser.parseString(StorageFiles.readUtf8(file)).asJsonObject }
                    .getOrNull()
                    ?.let {
                        return@withContext it
                    }
            }
            val result = load() ?: return@withContext null
            currentCoroutineContext().ensureActive()
            Files.createDirectories(file.parent)
            StorageFiles.writeUtf8Atomic(file, result.toString())
            result
        }

    suspend fun artist(name: String): ArtistEditorial? {
        if (!enabled || name.isBlank()) return null
        val data =
            cached("artist|" + regions() + "|" + name.trim().lowercase()) {
                for (r in regions()) {
                    val json =
                        response(
                            "https://itunes.apple.com/search?entity=musicArtist&term=" +
                                encode(name) +
                                "&country=$r&limit=8"
                        ) ?: continue
                    val rows = JsonParser.parseString(json).asJsonObject.rows("results")
                    for (row in
                        rows
                            .filter {
                                AppleMotionArtwork.similarity(name, it.str("artistName")) > .89
                            }
                            .take(2)) {
                        val id = row.str("artistId")
                        val parts = sections("artist", id)
                        val head =
                            parts
                                .firstOrNull { it.str("itemKind") == "artistDetailHeader" }
                                ?.rows("items")
                                ?.firstOrNull() ?: continue
                        if (AppleMotionArtwork.similarity(name, head.str("title")) <= .89) continue
                        val attrs =
                            JsonObject().apply {
                                addProperty("name", head.str("title"))
                                add(
                                    "artwork",
                                    head.pic("wideArtwork").takeIf { it.size() > 0 }
                                        ?: head.pic("artwork"),
                                )
                                add(
                                    "editorialArtwork",
                                    JsonObject().apply {
                                        add("musicContentColorLogoTrimmed", head.pic("artistLogo"))
                                    },
                                )
                                add(
                                    "editorialVideo",
                                    JsonObject().apply {
                                        for (field in
                                            listOf("videoArtwork", "wideVideoArtwork")) head
                                            .pic(field)
                                            .entrySet()
                                            .forEach { add(it.key, it.value) }
                                    },
                                )
                            }
                        val record =
                            JsonObject().apply {
                                addProperty("id", id)
                                add("attributes", attrs)
                            }
                        return@cached JsonObject().apply {
                            addProperty("id", id)
                            add("data", JsonArray().apply { add(record) })
                            addProperty(
                                "color",
                                head
                                    .pic("wideVideoArtwork")
                                    .obj("motionArtistFullscreen16x9")
                                    .obj("previewFrame")
                                    .str("bgColor")
                                    .ifBlank { head.pic("wideArtwork").str("bgColor") },
                            )
                            for ((label, marker) in
                                mapOf(
                                    "featured" to ".Essentials-",
                                    "albums" to ".Albums-",
                                    "singles" to ".ArtistSingles-",
                                    "videos" to ".MusicVideos-",
                                )) {
                                val items =
                                    parts
                                        .firstOrNull { it.str("id").contains(marker) }
                                        ?.rows("items")
                                        .orEmpty()
                                add(
                                    label,
                                    JsonArray().apply {
                                        items.mapNotNull(::tile).forEach { t ->
                                            add(
                                                JsonObject().apply {
                                                    addProperty("name", t.name)
                                                    addProperty("url", t.url)
                                                    addProperty("image", t.image)
                                                    addProperty("detail", t.detail)
                                                    addProperty("explicit", t.explicit)
                                                }
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
                null
            } ?: return null
        val art =
            AppleArtistArtwork.parseArtist(data.toString().replace("{c}", "bb"), data.str("id"))
                ?: return null
        fun tiles(key: String) =
            data.rows(key).map {
                EditorialTile(
                    it.str("name"),
                    it.str("url"),
                    it.str("image"),
                    it.str("detail"),
                    it.str("explicit") == "true",
                )
            }
        return ArtistEditorial(
            art,
            tiles("featured"),
            tiles("albums"),
            tiles("singles"),
            tiles("videos"),
            data.str("color"),
        )
    }

    suspend fun album(name: String, artist: String, knownUrl: String?): AlbumEditorial? {
        if (!enabled || name.isBlank() || artist.isBlank()) return null
        val data =
            cached("album|" + regions() + "|$artist|$name") {
                val ids = linkedSetOf<String>()
                knownUrl
                    ?.substringAfterLast('/')
                    ?.takeIf { it.all(Char::isDigit) }
                    ?.let { ids.add(it) }
                for (r in regions()) {
                    if (ids.isEmpty()) {
                        val term = encode(artist + " " + name.substringBefore("(").trim())
                        val json =
                            response(
                                "https://itunes.apple.com/search?entity=album&term=$term&country=$r&limit=20"
                            ) ?: continue
                        JsonParser.parseString(json)
                            .asJsonObject
                            .rows("results")
                            .filter {
                                AppleMotionArtwork.artistSimilarity(artist, it.str("artistName")) >=
                                    .75 &&
                                    AppleMotionArtwork.albumSimilarity(
                                        name,
                                        it.str("collectionName"),
                                    ) >= .8
                            }
                            .sortedByDescending { it.str("collectionName").equals(name, true) }
                            .take(3)
                            .forEach { ids.add(it.str("collectionId")) }
                    }
                    for (id in ids) {
                        val parts = sections("album", id)
                        val h =
                            parts
                                .firstOrNull { it.str("itemKind") == "containerDetailHeaderLockup" }
                                ?.rows("items")
                                ?.firstOrNull() ?: continue
                        val author =
                            h.rows("subtitleLinks")
                                .firstOrNull {
                                    AppleMotionArtwork.artistSimilarity(artist, it.str("title")) >=
                                        .75
                                }
                                ?.str("title") ?: continue
                        if (AppleMotionArtwork.albumSimilarity(name, h.str("title")) < .8) continue
                        val attrs =
                            JsonObject().apply {
                                addProperty("name", h.str("title"))
                                addProperty("artistName", author)
                                add(
                                    "editorialNotes",
                                    JsonObject().apply {
                                        addProperty(
                                            "standard",
                                            h.obj("modalPresentationDescriptor")
                                                .str("paragraphText"),
                                        )
                                    },
                                )
                                add(
                                    "editorialVideo",
                                    JsonObject().apply {
                                        for (f in listOf("videoArtwork", "tallVideoArtwork")) h.pic(
                                                f
                                            )
                                            .entrySet()
                                            .forEach { add(it.key, it.value) }
                                    },
                                )
                            }
                        val record =
                            JsonObject().apply {
                                addProperty("id", id)
                                add("attributes", attrs)
                            }
                        return@cached JsonObject().apply {
                            addProperty("id", id)
                            add("data", JsonArray().apply { add(record) })
                            addProperty("image", h.pic("artwork").image(720))
                            addProperty("color", h.pic("artwork").str("bgColor"))
                            addProperty("meta", h.str("quaternaryTitle"))
                            addProperty("explicit", h.str("showExplicitBadge"))
                            addProperty(
                                "footer",
                                parts
                                    .firstOrNull {
                                        it.str("itemKind") == "containerDetailTracklistFooterLockup"
                                    }
                                    ?.rows("items")
                                    ?.firstOrNull()
                                    ?.str("description"),
                            )
                            add(
                                "explicitTracks",
                                JsonArray().apply {
                                    parts
                                        .filter { it.str("itemKind") == "trackLockup" }
                                        .flatMap { it.rows("items") }
                                        .filter { it.str("showExplicitBadge") == "true" }
                                        .forEach { add(it.str("title").lowercase()) }
                                },
                            )
                        }
                    }
                    ids.clear()
                }
                null
            } ?: return null
        val cover = AppleMotionArtwork.parseAlbum(data.toString(), name, artist)
        return AlbumEditorial(
            AppleAlbumEditorial.description(data.toString(), data.str("id"), name, artist),
            data.str("image"),
            data.str("color"),
            data.str("meta"),
            data.str("footer"),
            data.str("explicit") == "true",
            cover?.square.orEmpty(),
            cover?.tall.orEmpty(),
            data.getAsJsonArray("explicitTracks").map { it.asString }.toSet(),
            "https://music.apple.com/album/" + data.str("id"),
        )
    }
}
