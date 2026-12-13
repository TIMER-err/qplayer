package dev.t1m3.qplayer.desktop.kmp.ai

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.t1m3.qplayer.ai.AiClient
import dev.t1m3.qplayer.app.bridge.LyricRow
import dev.t1m3.qplayer.app.player.lyrics.RhymeSpan
import dev.t1m3.qplayer.app.player.lyrics.SongRhymeMap
import dev.t1m3.qplayer.store.AppDirs
import dev.t1m3.qplayer.store.StorageFiles
import dev.t1m3.qplayer.util.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * 可选 AI 说唱韵脚精标增强器：
 * - 仅在用户已配置 AI（`AiConfigStore.read().configured`）且开启“AI 韵脚加持”时触发；
 * - 按 `trackKey + 歌词哈希` 持久化缓存到 `~/.qplayer/state/rhyme-ai-cache/`，二次播放 0ms 命中；
 * - 识别说唱俚语、方言变音、谐音梗、跨句多押与中英混押，并与本地 Raplyzer 结果无闪烁替换。
 */
internal object DesktopRhymeAiEnhancer {
    private val gson = Gson()
    private val memoryCache = ConcurrentHashMap<String, SongRhymeMap>()

    suspend fun enhance(
        trackKey: String,
        rows: List<LyricRow>,
        base: SongRhymeMap,
    ): SongRhymeMap? = withContext(Dispatchers.IO) {
        if (rows.size < 2) return@withContext null
        val config = try {
            AiConfigStore.read()
        } catch (_: Throwable) {
            return@withContext null
        }
        if (!config.configured) return@withContext null

        val nonBlankIndices = rows.indices.filter { rows[it].text.isNotBlank() }
        if (nonBlankIndices.size < 2) return@withContext null

        val cacheKey = hashKey(trackKey, rows)
        memoryCache[cacheKey]?.let { cached ->
            if (cached.rows.size == rows.size) return@withContext cached
        }

        val cacheFile = AppDirs.stateFile("rhyme-ai-cache/$cacheKey.json")
        if (Files.exists(cacheFile)) {
            parseCached(Files.readString(cacheFile, StandardCharsets.UTF_8), rows.size)?.let { cached ->
                memoryCache[cacheKey] = cached
                return@withContext cached
            }
        }

        ensureActive()

        // 为控制上下文长度与响应速度，单次最多发送前 96 行有效歌词（足够覆盖完整说唱主歌与副歌）
        val targetIndices = nonBlankIndices.take(96)
        val lyricsPayload = buildString {
            for (idx in targetIndices) {
                append(idx).append(": ").append(rows[idx].text.trim()).append('\n')
            }
        }

        val systemPrompt = """
            You are a hip-hop / rap rhyme scheme analyst (like Genius Check the Rhyme & Raplyzer).
            STRICTLY PRIORITIZE END-OF-LINE RHYMES across consecutive bars (multisyllabic end rhymes, slant/assonance end rhymes, and Chinese-English mixed end rhymes).
            Return STRICT JSON only:
            {"groups":[[[lineIndex,"exact phrase from that line"],[lineIndex,"exact phrase from that line"]]]}
            Rules:
            - ALWAYS match the rhyming end-of-line word/phrase between adjacent bars FIRST (ignoring trailing ad-libs in parentheses).
            - Do NOT mark random unrelated words at the start or middle of lines. Only include an internal phrase if it unmistakably rhymes with the bar's end rhyme.
            - Each inner array in "groups" is one rhyme family (at least 2 items sharing the same vowel cadence within nearby 1-4 bars).
            - "exact phrase from that line" MUST be an exact substring of the given line text (only the 1-4 rhyming syllables, never the whole line).
            - Output JSON only, no markdown fences, no commentary.
        """.trimIndent()

        val raw = try {
            val client = AiClient(config.endpoint, config.key, config.model, 28_000)
            client.chat(systemPrompt, lyricsPayload, 0.15)
        } catch (e: Throwable) {
            Logger.warn("rhyme-ai", "AI rhyme enhancement skipped: " + e.message)
            return@withContext null
        }

        ensureActive()
        val parsed = parseAiResponse(raw, rows) ?: return@withContext null
        val totalSpans = parsed.rows.sumOf { it.size }
        if (totalSpans < 2) return@withContext null

        // 若超过 96 行，96 行之后保留本地 Raplyzer 标注，无缝拼接
        val mergedRows = parsed.rows.mapIndexed { idx, aiSpans ->
            if (idx in targetIndices || aiSpans.isNotEmpty()) aiSpans else base.spansFor(idx)
        }
        val result = SongRhymeMap(mergedRows, aiEnhanced = true)
        memoryCache[cacheKey] = result
        try {
            StorageFiles.writeUtf8Atomic(cacheFile, encodeCached(result))
        } catch (_: Throwable) {
        }
        result
    }

    private fun parseAiResponse(raw: String, rows: List<LyricRow>): SongRhymeMap? {
        val jsonText = extractJsonObject(raw) ?: return null
        val root = try {
            JsonParser.parseString(jsonText).asJsonObject
        } catch (_: Throwable) {
            return null
        }
        val groups = root.getAsJsonArray("groups") ?: return null
        val perRow = MutableList(rows.size) { ArrayList<RhymeSpan>() }
        var groupId = 0

        for (gElem in groups) {
            if (!gElem.isJsonArray) continue
            val items = gElem.asJsonArray
            val pending = ArrayList<Pair<Int, RhymeSpan>>()
            for (itemElem in items) {
                if (!itemElem.isJsonArray) continue
                val pair = itemElem.asJsonArray
                if (pair.size() < 2) continue
                val lineIdx = try {
                    pair[0].asInt
                } catch (_: Throwable) {
                    continue
                }
                if (lineIdx !in rows.indices) continue
                val phrase = try {
                    pair[1].asString.trim()
                } catch (_: Throwable) {
                    continue
                }
                if (phrase.isEmpty()) continue
                val lineText = rows[lineIdx].text
                val foundIdx = findBestSubstring(lineText, phrase)
                if (foundIdx < 0) continue
                val endIdx = (foundIdx + phrase.length).coerceAtMost(lineText.length)
                if (endIdx <= foundIdx) continue
                pending += lineIdx to RhymeSpan(foundIdx, endIdx, groupId, strength = 0.95f)
            }
            if (pending.size >= 2) {
                for ((lineIdx, span) in pending) {
                    val existing = perRow[lineIdx]
                    val overlaps = existing.any { it.startChar < span.endChar && span.startChar < it.endChar }
                    if (!overlaps) existing += span
                }
                groupId++
            }
        }
        if (groupId == 0) return null
        for (list in perRow) list.sortBy { it.startChar }
        return SongRhymeMap(perRow, aiEnhanced = true)
    }

    private fun findBestSubstring(line: String, phrase: String): Int {
        // 优先从右向左匹配（说唱韵脚多在句尾），其次忽略大小写
        val exactLast = line.lastIndexOf(phrase)
        if (exactLast >= 0) return exactLast
        return line.lowercase().lastIndexOf(phrase.lowercase())
    }

    private fun extractJsonObject(raw: String): String? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return raw.substring(start, end + 1)
    }

    private fun encodeCached(map: SongRhymeMap): String {
        val root = JsonObject()
        val arr = JsonArray()
        for (rowSpans in map.rows) {
            val rArr = JsonArray()
            for (sp in rowSpans) {
                val item = JsonArray()
                item.add(sp.startChar)
                item.add(sp.endChar)
                item.add(sp.groupId)
                item.add(sp.strength)
                rArr.add(item)
            }
            arr.add(rArr)
        }
        root.add("rows", arr)
        return gson.toJson(root)
    }

    private fun parseCached(json: String, expectedRows: Int): SongRhymeMap? {
        return try {
            val root = JsonParser.parseString(json).asJsonObject
            val arr = root.getAsJsonArray("rows") ?: return null
            if (arr.size() != expectedRows) return null
            val out = ArrayList<List<RhymeSpan>>(expectedRows)
            for (i in 0 until arr.size()) {
                val rArr = arr[i].asJsonArray
                val list = ArrayList<RhymeSpan>(rArr.size())
                for (j in 0 until rArr.size()) {
                    val it = rArr[j].asJsonArray
                    if (it.size() >= 3) {
                        list += RhymeSpan(
                            startChar = it[0].asInt,
                            endChar = it[1].asInt,
                            groupId = it[2].asInt,
                            strength = if (it.size() >= 4) it[3].asFloat else 0.95f,
                        )
                    }
                }
                out += list
            }
            SongRhymeMap(out, aiEnhanced = true)
        } catch (_: Throwable) {
            null
        }
    }

    private fun hashKey(trackKey: String, rows: List<LyricRow>): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update("v2-end-first:".toByteArray(StandardCharsets.UTF_8))
        md.update(trackKey.toByteArray(StandardCharsets.UTF_8))
        md.update(0)
        for (r in rows) {
            md.update(r.text.toByteArray(StandardCharsets.UTF_8))
            md.update('\n'.code.toByte())
        }
        return md.digest().take(12).joinToString("") { "%02x".format(it) }
    }
}
