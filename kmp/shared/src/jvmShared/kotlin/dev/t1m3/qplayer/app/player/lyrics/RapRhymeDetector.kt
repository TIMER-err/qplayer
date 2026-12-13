package dev.t1m3.qplayer.app.player.lyrics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import dev.t1m3.qplayer.app.bridge.LyricRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * 单个押韵片段在 [LyricRow.text] 中的字符区间（左闭右开 `[startChar, endChar)`）。
 *
 * - [groupId] 相同代表属于同一组韵脚（用于在普通歌词页同色发光、在沉浸式歌词页触发同色韵脚特效）。
 * - [strength] 表示押韵置信度 / 多押强度（`0f..1f`，双押及以上更高）。
 */
data class RhymeSpan(
    val startChar: Int,
    val endChar: Int,
    val groupId: Int,
    val strength: Float = 1f,
)

/** 整首歌的押韵标注结果，[rows] 与 `LyricRenderTimeline.rows` 一一对应。 */
data class SongRhymeMap(
    val rows: List<List<RhymeSpan>>,
    val aiEnhanced: Boolean = false,
) {
    fun spansFor(rowIndex: Int): List<RhymeSpan> = rows.getOrNull(rowIndex).orEmpty()

    companion object {
        val Empty = SongRhymeMap(emptyList(), aiEnhanced = false)
    }
}

/**
 * 可选 AI 韵脚精标增强器（由桌面端在已配置 AI 且开启开关时通过 CompositionLocal 注入）。
 * 返回 `null` 时保持本地 Raplyzer 结果不变。
 */
typealias RhymeAiEnhancer = suspend (trackKey: String, rows: List<LyricRow>, base: SongRhymeMap) -> SongRhymeMap?

val LocalRhymeAiEnhancer = staticCompositionLocalOf<RhymeAiEnhancer?> { null }

/**
 * 组合本地 Raplyzer（秒出）与可选 AI 加持（后台异步精标 + 磁盘缓存）。
 */
@Composable
fun rememberSongRhymeMap(
    trackKey: String,
    rows: List<LyricRow>,
    enabled: Boolean,
    aiEnabled: Boolean,
): SongRhymeMap {
    val enhancer = LocalRhymeAiEnhancer.current
    var state by remember(trackKey, rows, enabled) { mutableStateOf(SongRhymeMap.Empty) }

    LaunchedEffect(trackKey, rows, enabled, aiEnabled, enhancer) {
        if (!enabled || rows.isEmpty()) {
            state = SongRhymeMap.Empty
            return@LaunchedEffect
        }
        val local = withContext(Dispatchers.Default) {
            ensureActive()
            RapRhymeDetector.detect(rows)
        }
        state = local
        if (aiEnabled && enhancer != null) {
            val refined = try {
                enhancer(trackKey, rows, local)
            } catch (_: Throwable) {
                null
            }
            if (refined != null && refined.rows.size == rows.size) {
                state = refined
            }
        }
    }
    return state
}

/**
 * 移植自 `ekQ/raplysaattori`（Raplyzer）核心思想的说唱歌词韵脚检测引擎：
 *
 * 1. **音素元音流抽取**：将英文词（内置说唱/高频不规则发音表 + 俚语还原 + 规则 G2P）与中文汉字
 *    （内置现代说唱十四韵部表，去声母去介音，支持前后鼻音宽韵）映射到同一套统一元音空间（顺带支持中英混押）。
 * 2. **Raplysaattori 跨词元音链对齐**：在局部 Bar 窗口（相邻 1~4 行）内，优先匹配跨词多音节元音链
 *    （4 押 → 3 押 → 2 押），同时覆盖句尾押韵与句内押韵（Internal Rhymes），再匹配句尾单押；
 *    天然支持说唱最常见的近似押韵（Assonance / Slant Rhyme）与多音节复合押韵。
 * 3. **噪声抑制**：过滤纯虚词单押与纯重复同词单押，对跨 Bar 韵脚簇通过并查集聚合分配稳定 `groupId`。
 */
object RapRhymeDetector {

    // ---- 统一听感元音桶（英文 ARPAbet 元音 + 中文现代说唱十四韵部） ----
    private const val V_AA = 1   // a / ia / ua / ah / aa (father, block, 妈/花)
    private const val V_AE = 2   // ae (cat, trap, rap, back)
    private const val V_EH = 3   // eh / ie / ue (bed, head, 街/雪)
    private const val V_IH = 4   // ih / i (sit, drip, hit)
    private const val V_IY = 5   // iy / i (me, street, 迷/机)
    private const val V_ZI = 6   // 支思辙 (zi/ci/si/zhi/chi/shi/ri)
    private const val V_OW = 7   // ow / ou / o / uo (flow, cold, 走/手/火)
    private const val V_UW = 8   // uw / u / v (blue, crew, 路/书/去)
    private const val V_UH = 9   // uh / ah-schwa (love, blood, up, run)
    private const val V_AI = 10  // ay / ai / uai (high, time, 来/爱/帅)
    private const val V_EI = 11  // ey / ei / ui (day, play, 飞/黑/谁)
    private const val V_AO = 12  // aw / ao / iao (now, loud, 高/笑/道)
    private const val V_OI = 13  // oy (boy, noise)
    private const val V_ER = 14  // er / ir / ur / or (world, girl, bird)
    private const val V_AN = 15  // an / ian / uan / van (山/天/看/远)
    private const val V_EN = 16  // en / in / un / vn / eng / ing (人/心/风/听，说唱宽韵)
    private const val V_ANG = 17 // ang / iang / uang (光/想/唱)
    private const val V_ONG = 18 // ong / iong (梦/痛/空/穷)

    // 粗尾辅音族（用于增强单押与近似押韵的尾音打分）
    private const val C_NONE = 0
    private const val C_STOP = 1   // p b t d k g
    private const val C_NASAL = 2  // m n ng
    private const val C_FRIC = 3   // f v s z sh ch j th
    private const val C_LIQ = 4    // l r

    private data class SyllableNode(
        val globalIndex: Int,
        val rowIdx: Int,
        val wordIdx: Int,
        val startChar: Int,
        val endChar: Int,
        val wordLower: String,
        val vowel: Int,
        val coda: Int,
        val isLineEndWord: Boolean,
        val isWordFinalSyllable: Boolean,
        val isStopWord: Boolean,
        val isCjk: Boolean,
    )

    // 仅在句内匹配时过滤的高频弱虚词（句末位置绝不跳过 you / me / up / no / so / it / on 等实唱韵脚）
    private val EN_INTERNAL_STOP_WORDS = setOf(
        "a", "an", "the", "to", "of", "in", "on", "at", "for", "and", "or", "but",
        "is", "am", "are", "was", "were", "be", "been", "with", "from", "by", "as",
        "it", "its", "this", "that", "if", "so", "my", "your", "his", "her", "our",
        "i", "you", "he", "she", "we", "they", "me", "no", "not", "do", "up", "ya",
        "uh", "yeah", "oh", "ooh", "ah", "ayy", "aye", "hey", "ha", "la", "im", "i'm",
        "got", "get", "like", "just", "all", "can", "can't", "don't", "ain't",
    )

    // 句末仅过滤纯无意义感叹语气词
    private val EN_END_IGNORE_WORDS = setOf(
        "uh", "oh", "ooh", "ah", "ayy", "aye", "hey", "ha", "la", "yeah", "yea", "yo", "woah", "whoa",
    )

    private val ZH_STOP_CHARS = setOf(
        '的', '了', '着', '过', '呢', '吧', '吗', '啊', '呀', '哦', '嗯', '噢', '哇', '啦', '嘛',
    )

    // 高频英文/说唱不规则词发音表 -> 音节元音序列 + 词尾辅音族
    private val EN_DICT: Map<String, Pair<IntArray, Int>> = buildMap {
        fun add(w: String, vararg v: Int, coda: Int = C_NONE) {
            put(w, v to coda)
        }
        // 高频单音节不规则词 & 说唱高频词
        add("through", V_UW)
        add("though", V_OW)
        add("tho", V_OW)
        add("to", V_UH)
        add("into", V_IH, V_UW)
        add("me", V_IY)
        add("he", V_IY)
        add("she", V_IY)
        add("we", V_IY)
        add("be", V_IY)
        add("free", V_IY)
        add("see", V_IY)
        add("key", V_IY)
        add("knee", V_IY)
        add("knees", V_IY, coda = C_FRIC)
        add("my", V_AI)
        add("by", V_AI)
        add("why", V_AI)
        add("try", V_AI)
        add("fly", V_AI)
        add("cry", V_AI)
        add("sky", V_AI)
        add("dry", V_AI)
        add("die", V_AI)
        add("lie", V_AI)
        add("life", V_AI, coda = C_FRIC)
        add("wife", V_AI, coda = C_FRIC)
        add("knife", V_AI, coda = C_FRIC)
        add("tonight", V_UH, V_AI, coda = C_STOP)
        add("alright", V_AA, V_AI, coda = C_STOP)
        add("thought", V_AA, coda = C_STOP)
        add("tough", V_UH, coda = C_FRIC)
        add("rough", V_UH, coda = C_FRIC)
        add("enough", V_IH, V_UH, coda = C_FRIC)
        add("love", V_UH, coda = C_FRIC)
        add("above", V_UH, V_UH, coda = C_FRIC)
        add("dove", V_UH, coda = C_FRIC)
        add("glove", V_UH, coda = C_FRIC)
        add("blood", V_UH, coda = C_STOP)
        add("flood", V_UH, coda = C_STOP)
        add("come", V_UH, coda = C_NASAL)
        add("some", V_UH, coda = C_NASAL)
        add("done", V_UH, coda = C_NASAL)
        add("none", V_UH, coda = C_NASAL)
        add("one", V_UH, coda = C_NASAL)
        add("son", V_UH, coda = C_NASAL)
        add("won", V_UH, coda = C_NASAL)
        add("ton", V_UH, coda = C_NASAL)
        add("front", V_UH, coda = C_STOP)
        add("month", V_UH, coda = C_FRIC)
        add("young", V_UH, coda = C_NASAL)
        add("touch", V_UH, coda = C_FRIC)
        add("double", V_UH, V_UH, coda = C_LIQ)
        add("trouble", V_UH, V_UH, coda = C_LIQ)
        add("couple", V_UH, V_UH, coda = C_LIQ)
        add("move", V_UW, coda = C_FRIC)
        add("prove", V_UW, coda = C_FRIC)
        add("groove", V_UW, coda = C_FRIC)
        add("lose", V_UW, coda = C_FRIC)
        add("choose", V_UW, coda = C_FRIC)
        add("whose", V_UW, coda = C_FRIC)
        add("shoes", V_UW, coda = C_FRIC)
        add("two", V_UW)
        add("who", V_UW)
        add("you", V_UW)
        add("do", V_UW)
        add("too", V_UW)
        add("true", V_UW)
        add("blue", V_UW)
        add("crew", V_UW)
        add("knew", V_UW)
        add("new", V_UW)
        add("few", V_UW)
        add("view", V_UW)
        add("truth", V_UW, coda = C_FRIC)
        add("youth", V_UW, coda = C_FRIC)
        add("heart", V_AA, coda = C_STOP)
        add("heard", V_ER, coda = C_STOP)
        add("word", V_ER, coda = C_STOP)
        add("world", V_ER, coda = C_STOP)
        add("work", V_ER, coda = C_STOP)
        add("worth", V_ER, coda = C_FRIC)
        add("worse", V_ER, coda = C_FRIC)
        add("worst", V_ER, coda = C_STOP)
        add("girl", V_ER, coda = C_LIQ)
        add("first", V_ER, coda = C_STOP)
        add("earth", V_ER, coda = C_FRIC)
        add("learn", V_ER, coda = C_NASAL)
        add("early", V_ER, V_IY)
        add("eye", V_AI)
        add("eyes", V_AI, coda = C_FRIC)
        add("buy", V_AI)
        add("guy", V_AI)
        add("high", V_AI)
        add("sigh", V_AI)
        add("night", V_AI, coda = C_STOP)
        add("light", V_AI, coda = C_STOP)
        add("right", V_AI, coda = C_STOP)
        add("fight", V_AI, coda = C_STOP)
        add("flight", V_AI, coda = C_STOP)
        add("sight", V_AI, coda = C_STOP)
        add("tight", V_AI, coda = C_STOP)
        add("might", V_AI, coda = C_STOP)
        add("bright", V_AI, coda = C_STOP)
        add("mind", V_AI, coda = C_STOP)
        add("find", V_AI, coda = C_STOP)
        add("blind", V_AI, coda = C_STOP)
        add("grind", V_AI, coda = C_STOP)
        add("kind", V_AI, coda = C_STOP)
        add("sign", V_AI, coda = C_NASAL)
        add("time", V_AI, coda = C_NASAL)
        add("rhyme", V_AI, coda = C_NASAL)
        add("crime", V_AI, coda = C_NASAL)
        add("prime", V_AI, coda = C_NASAL)
        add("climb", V_AI, coda = C_NASAL)
        add("fire", V_AI, V_ER)
        add("higher", V_AI, V_ER)
        add("wire", V_AI, V_ER)
        add("liar", V_AI, V_ER)
        add("choir", V_AI, V_ER)
        add("desire", V_IH, V_AI, V_ER)
        add("great", V_EI, coda = C_STOP)
        add("break", V_EI, coda = C_STOP)
        add("steak", V_EI, coda = C_STOP)
        add("they", V_EI)
        add("hey", V_EI)
        add("grey", V_EI)
        add("prey", V_EI)
        add("weigh", V_EI)
        add("weight", V_EI, coda = C_STOP)
        add("eight", V_EI, coda = C_STOP)
        add("straight", V_EI, coda = C_STOP)
        add("ain't", V_EI, coda = C_STOP)
        add("aint", V_EI, coda = C_STOP)
        add("said", V_EH, coda = C_STOP)
        add("head", V_EH, coda = C_STOP)
        add("dead", V_EH, coda = C_STOP)
        add("bread", V_EH, coda = C_STOP)
        add("spread", V_EH, coda = C_STOP)
        add("thread", V_EH, coda = C_STOP)
        add("sweat", V_EH, coda = C_STOP)
        add("breath", V_EH, coda = C_FRIC)
        add("death", V_EH, coda = C_FRIC)
        add("friend", V_EH, coda = C_STOP)
        add("friends", V_EH, coda = C_FRIC)
        add("again", V_UH, V_EH, coda = C_NASAL)
        add("against", V_UH, V_EH, coda = C_STOP)
        add("many", V_EH, V_IY)
        add("any", V_EH, V_IY)
        add("heavy", V_EH, V_IY)
        add("ready", V_EH, V_IY)
        add("steady", V_EH, V_IY)
        add("sweaty", V_EH, V_IY)
        add("spaghetti", V_UH, V_EH, V_IY)
        add("already", V_AA, V_EH, V_IY)
        add("money", V_UH, V_IY)
        add("honey", V_UH, V_IY)
        add("funny", V_UH, V_IY)
        add("sunny", V_UH, V_IY)
        add("nothing", V_UH, V_IH, coda = C_NASAL)
        add("something", V_UH, V_IH, coda = C_NASAL)
        add("mother", V_UH, V_ER)
        add("brother", V_UH, V_ER)
        add("other", V_UH, V_ER)
        add("another", V_UH, V_UH, V_ER)
        add("cover", V_UH, V_ER)
        add("lover", V_UH, V_ER)
        add("color", V_UH, V_ER)
        add("dollar", V_AA, V_ER)
        add("collar", V_AA, V_ER)
        add("water", V_AA, V_ER)
        add("daughter", V_AA, V_ER)
        add("slaughter", V_AA, V_ER)
        add("father", V_AA, V_ER)
        add("bother", V_AA, V_ER)
        add("people", V_IY, V_UH, coda = C_LIQ)
        add("evil", V_IY, V_UH, coda = C_LIQ)
        add("devil", V_EH, V_UH, coda = C_LIQ)
        add("level", V_EH, V_UH, coda = C_LIQ)
        add("rebel", V_EH, V_UH, coda = C_LIQ)
        add("metal", V_EH, V_UH, coda = C_LIQ)
        add("pedal", V_EH, V_UH, coda = C_LIQ)
        add("medal", V_EH, V_UH, coda = C_LIQ)
        add("bottle", V_AA, V_UH, coda = C_LIQ)
        add("model", V_AA, V_UH, coda = C_LIQ)
        add("throttle", V_AA, V_UH, coda = C_LIQ)
        add("purple", V_ER, V_UH, coda = C_LIQ)
        add("circle", V_ER, V_UH, coda = C_LIQ)
        add("know", V_OW)
        add("show", V_OW)
        add("flow", V_OW)
        add("glow", V_OW)
        add("slow", V_OW)
        add("snow", V_OW)
        add("grow", V_OW)
        add("throw", V_OW)
        add("blow", V_OW)
        add("low", V_OW)
        add("go", V_OW)
        add("no", V_OW)
        add("so", V_OW)
        add("hoe", V_OW)
        add("hoes", V_OW, coda = C_FRIC)
        add("bro", V_OW)
        add("cold", V_OW, coda = C_STOP)
        add("gold", V_OW, coda = C_STOP)
        add("hold", V_OW, coda = C_STOP)
        add("sold", V_OW, coda = C_STOP)
        add("told", V_OW, coda = C_STOP)
        add("soul", V_OW, coda = C_LIQ)
        add("roll", V_OW, coda = C_LIQ)
        add("control", V_UH, V_OW, coda = C_LIQ)
        add("whole", V_OW, coda = C_LIQ)
        add("only", V_OW, V_IY)
        add("lonely", V_OW, V_IY)
        add("homie", V_OW, V_IY)
        add("brodie", V_OW, V_IY)
        add("rosary", V_OW, V_ER, V_IY)
        add("poetry", V_OW, V_IH, V_IY)
        add("grocery", V_OW, V_ER, V_IY)
        add("overseas", V_OW, V_ER, V_IY, coda = C_FRIC)
        add("nobody", V_OW, V_AA, V_IY)
        add("somebody", V_UH, V_AA, V_IY)
        add("everybody", V_EH, V_IY, V_AA, V_IY)
        add("memory", V_EH, V_ER, V_IY)
        add("enemy", V_EH, V_UH, V_IY)
        add("energy", V_EH, V_ER, V_IY)
        add("melody", V_EH, V_UH, V_IY)
        add("remedy", V_EH, V_UH, V_IY)
        add("legacy", V_EH, V_UH, V_IY)
        add("jealousy", V_EH, V_UH, V_IY)
        add("hennessy", V_EH, V_UH, V_IY)
        add("ecstasy", V_EH, V_UH, V_IY)
        add("destiny", V_EH, V_UH, V_IY)
        add("century", V_EH, V_ER, V_IY)
        add("family", V_AE, V_UH, V_IY)
        add("fantasy", V_AE, V_UH, V_IY)
        add("tragedy", V_AE, V_UH, V_IY)
        add("strategy", V_AE, V_UH, V_IY)
        add("gravity", V_AE, V_UH, V_IY)
        add("reality", V_IY, V_AE, V_UH, V_IY)
        add("mentality", V_EH, V_AE, V_UH, V_IY)
        add("luxury", V_UH, V_ER, V_IY)
        add("history", V_IH, V_ER, V_IY)
        add("mystery", V_IH, V_ER, V_IY)
        add("victory", V_IH, V_ER, V_IY)
        add("misery", V_IH, V_ER, V_IY)
        add("industry", V_IH, V_UH, V_IY)
        add("symmetry", V_IH, V_UH, V_IY)
        add("finna", V_IH, V_UH)
        add("tryna", V_AI, V_UH)
        add("gonna", V_UH, V_UH)
        add("wanna", V_AA, V_UH)
        add("gotta", V_AA, V_UH)
        add("kinda", V_AI, V_UH)
        add("outta", V_AO, V_UH)
        add("shawty", V_AA, V_IY)
        add("shorty", V_AA, V_IY)
        add("forty", V_AA, V_IY)
        add("party", V_AA, V_IY)
        add("carti", V_AA, V_IY)
        add("rarri", V_AA, V_IY)
        add("ferrari", V_ER, V_AA, V_IY)
        add("sorry", V_AA, V_IY)
        add("worry", V_ER, V_IY)
        add("hurry", V_ER, V_IY)
        add("curry", V_ER, V_IY)
        add("blurry", V_ER, V_IY)
        add("story", V_OW, V_IY)
        add("glory", V_OW, V_IY)
        add("busy", V_IH, V_IY)
        add("dizzy", V_IH, V_IY)
        add("city", V_IH, V_IY)
        add("pretty", V_IH, V_IY)
        add("gritty", V_IH, V_IY)
        add("fifty", V_IH, V_IY)
        add("guilty", V_IH, V_IY)
        add("filthy", V_IH, V_IY)
        add("women", V_IH, V_IH, coda = C_NASAL)
        add("woman", V_UH, V_UH, coda = C_NASAL)
        add("human", V_UW, V_UH, coda = C_NASAL)
        add("music", V_UW, V_IH, coda = C_STOP)
        add("future", V_UW, V_ER)
        add("picture", V_IH, V_ER)
        add("culture", V_UH, V_ER)
        add("pressure", V_EH, V_ER)
        add("pleasure", V_EH, V_ER)
        add("treasure", V_EH, V_ER)
        add("measure", V_EH, V_ER)
        add("diamond", V_AI, V_UH, coda = C_STOP)
        add("diamonds", V_AI, V_UH, coda = C_FRIC)
        add("silence", V_AI, V_UH, coda = C_FRIC)
        add("violence", V_AI, V_UH, coda = C_FRIC)
        add("sirens", V_AI, V_UH, coda = C_FRIC)
        add("quiet", V_AI, V_IH, coda = C_STOP)
        add("riot", V_AI, V_IH, coda = C_STOP)
        add("diet", V_AI, V_IH, coda = C_STOP)
        add("giant", V_AI, V_UH, coda = C_STOP)
        add("lion", V_AI, V_UH, coda = C_NASAL)
        add("iron", V_AI, V_ER, coda = C_NASAL)
        add("ocean", V_OW, V_UH, coda = C_NASAL)
        add("motion", V_OW, V_UH, coda = C_NASAL)
        add("potion", V_OW, V_UH, coda = C_NASAL)
        add("emotion", V_IH, V_OW, V_UH, coda = C_NASAL)
        add("devotion", V_IH, V_OW, V_UH, coda = C_NASAL)
        add("nation", V_EI, V_UH, coda = C_NASAL)
        add("station", V_EI, V_UH, coda = C_NASAL)
        add("patience", V_EI, V_UH, coda = C_FRIC)
        add("ancient", V_EI, V_UH, coda = C_STOP)
        add("angel", V_EI, V_UH, coda = C_LIQ)
        add("danger", V_EI, V_ER)
        add("stranger", V_EI, V_ER)
        add("change", V_EI, coda = C_FRIC)
        add("range", V_EI, coda = C_FRIC)
        add("strange", V_EI, coda = C_FRIC)
        add("bloody", V_UH, V_IY)
        add("study", V_UH, V_IY)
        add("buddy", V_UH, V_IY)
        add("muddy", V_UH, V_IY)
        add("em", V_UH, coda = C_NASAL)
        add("perc", V_ER, coda = C_STOP)
        add("percs", V_ER, coda = C_FRIC)
        add("skrrt", V_ER, coda = C_STOP)
        add("drip", V_IH, coda = C_STOP)
        add("guap", V_AA, coda = C_STOP)
        add("opps", V_AA, coda = C_FRIC)
        add("glock", V_AA, coda = C_STOP)
    }

    // 现代中文说唱高频汉字十四韵部表（按韵腹+韵尾归类，去声母去介音；前后鼻音归同宽韵桶）
    private val ZH_RHYME_MAP: Map<Char, Int> = buildMap {
        fun addChars(bucket: Int, chars: String) {
            for (c in chars) put(c, bucket)
        }
        addChars(V_AA, "啊阿巴八把爸吧霸罢拔白百柏拜败擦叉差茶查察大打达答搭发法罚伐乏嘎哈家加佳假架价驾嫁驾夹甲卡拉啦辣腊马妈吗麻骂码拿那哪纳帕怕爬趴恰卡撒洒萨杀沙啥傻刹他她它踏塔塌瓦娃挖袜下夏吓侠狭峡匣压呀雅亚牙芽鸦哑扎炸渣闸眨咱杂砸花华话画化划滑抓刷耍夸跨瓜挂刮寡")
        addChars(V_OW, "波播拨玻博伯脖泊驳破坡颇婆迫魄泼摸磨魔默末莫沫漠墨陌佛多夺躲朵舵堕拖脱托妥驼陀拓落罗萝逻螺洛络骆乐诺挪懦弱若锅国果过裹郭阔扩括火活货或获祸伙霍窝我握卧沃作做坐座左佐错措搓挫撮所索锁缩说硕勺灼桌捉拙卓浊啄着哥歌割鸽格阁隔革葛各个人克科颗壳咳可渴客刻课喝河合何和盒核荷贺赫饿额恶厄鄂扼车扯彻撤舍社设涉射摄蛇舌折哲者这浙遮热惹特德得色涩瑟泽责择则策测册侧册欧偶呕沤斗豆抖兜陡兜都偷头投透楼漏搂陋露口扣抠寇狗够构购勾沟钩猴后厚候喉侯吼走奏揍凑搜艘瘦兽受授寿售手守首收熟手周洲舟州昼皱咒宙轴抽仇筹酬愁丑臭柔肉揉优忧幽尤由邮游油友有又右幼诱休修羞朽秀袖锈秋丘邱求球囚酒久九救旧就究纠舅牛扭纽钮流留刘柳六陆丢")
        addChars(V_EH, "别憋鳖撇瞥灭蔑跌爹叠碟蝶贴贴铁帖列烈裂猎劣切且怯窃茄接街阶结节劫杰洁捷截竭姐解戒界借介届写谢泄卸屑鞋携斜邪谐协胁页叶夜业爷野也冶液耶咽咽咽咽越月悦阅跃岳粤乐缺却确雀鹊绝决觉掘倔爵雪血靴穴学约跃略掠虐")
        addChars(V_AI, "哀挨埃矮爱碍艾白摆百败拜采彩菜蔡猜才财材裁代带待袋戴呆歹贷大该改盖概钙海害孩还骇开凯慨楷来莱赖买迈卖麦脉乃奶耐奈拍排牌派赛晒杀筛帅衰摔甩台抬太态泰胎外歪在再载灾栽宰哉债寨摘宅窄快块筷怪乖拐怀坏淮拽揣踹")
        addChars(V_EI, "悲杯碑卑北背贝倍辈备被惫飞非啡菲肥匪费废肺黑嘿给累雷泪类擂妹美每梅煤媒眉魅没内配陪赔佩沛岁碎虽随遂髓推腿退追坠缀嘴醉最罪水谁睡税吹垂锤追瑞锐味未位卫慰胃伪微维违围为危尾伟委威灰挥辉恢回毁会汇惠慧绘悔贿亏盔魁愧溃规归鬼贵桂跪追")
        addChars(V_AO, "熬敖傲奥澳包胞宝保饱抱报暴爆跑泡炮抛袍飘票漂瓢猫毛矛茅茂帽貌冒刀导岛倒道到盗稻淘逃桃陶讨套高搞稿告膏考烤靠好号浩豪毫耗老劳牢捞脑闹挠骚扫嫂梢稍烧少哨绍招朝昭着找沼照召赵超抄吵炒潮嘲饶绕扰早枣澡造噪燥槽草操曹遭糟交郊娇骄焦椒教角脚觉搅叫较轿轿消肖硝销宵小晓笑效校孝条调挑跳飘漂妙苗描庙秒表标彪料聊辽疗燎鸟尿要妖腰邀摇遥谣姚咬药耀耀")
        addChars(V_UW, "不布步部补捕捕怖簿扑铺普谱葡菩瀑木目幕墓牧慕母亩拇毒独读堵赌肚度渡杜妒突图徒途涂吐土兔路露录陆鹿禄鲁炉芦卢怒努奴姑孤古谷股鼓故固顾雇哭苦库裤酷呼乎忽胡湖壶狐糊虎护互户沪乌无巫屋污吴吾五午伍武舞务物误悟雾租祖组阻粗促醋苏素诉速宿肃塑猪珠诸朱逐竹烛主煮嘱住注柱驻助筑铸初出除厨楚储处触书舒叔输殊熟暑署鼠树束数述术如儒乳入辱去区驱曲屈趋取娶趣居车拘局菊橘举巨句具俱剧距聚拒虚须需徐许序叙绪续蓄鱼渔于余愚与语雨宇羽玉域育欲狱浴预遇御愈喻女旅履律绿虑滤")
        addChars(V_IY, "逼鼻比笔彼必毕币闭避壁臂碧批皮披疲脾匹屁辟屁迷米眯密秘蜜低滴敌笛迪抵底地第帝弟递踢梯提题体替涕剃屉离梨黎礼李理里鲤力历立丽利励例厉泥尼你拟逆机鸡积基绩激击及极急级即疾集辑己挤几记技计际季剂济继寄寂祭系七妻欺漆期奇骑棋齐旗祈起启企气汽弃泣契器西希昔惜稀溪息悉膝习席袭洗喜戏系细隙一衣医依伊仪宜移遗疑乙已以椅蚁义艺议亦异译易意益亿翼忆逸役疫")
        addChars(V_ZI, "资姿滋咨紫子籽字自渍次刺赐辞慈磁瓷词司丝私思斯撕死四寺似伺肆知之芝枝支肢脂织汁直值职执殖植止只址旨纸指至致志制置治质智滞痴吃池驰迟持匙齿耻尺斥赤翅炽诗师狮施失湿十石时识实食拾史使始驶士世事市势室视试饰适释是逝誓日")
        addChars(V_AN, "安按案暗岸氨班般斑搬板版办半伴扮瓣拌潘攀盘盼判叛满慢漫曼蛮瞒丹单担胆淡蛋弹但诞叹贪摊滩谈坛弹炭探碳蓝兰篮栏拦懒烂滥难男南干肝杆甘感敢赶干赣看刊堪砍坎汉汗旱寒含函韩喊悍捍三散伞山删衫闪陕善扇膳单占战站沾粘斩展盏颤产铲惨残蚕餐参灿灿赞暂咱然燃染关观官冠管馆惯贯灌宽款欢还环缓换唤患幻完玩顽晚碗万腕弯湾端短段断锻团暖乱软算酸蒜钻赚转传穿川船串喘栓拴专砖转软边编鞭贬变便辨辩遍篇偏片骗眠棉绵免勉面点典电店殿垫天添甜田填连联怜莲脸练炼恋链年念碾间兼坚肩艰监剪减检简见件建健剑渐践鉴箭千铅迁签前钱潜浅欠歉纤先仙鲜闲贤弦嫌显险现线限献县宪烟淹延严言沿研盐演眼掩验艳厌宴燕雁冤渊元原员园圆源缘远院愿怨全泉权拳劝券宣轩悬旋选炫眩捐卷倦圈")
        addChars(V_EN, "恩本奔笨盆喷门闷们分芬纷粉份奋愤粪根跟很狠恨痕肯恳嫩森参深身伸申神审沈慎渗真针珍振镇阵震尘臣晨陈沉趁衬人仁忍认任刃韧森怎岑宾滨彬斌拼贫品聘民敏悯您林临淋邻凛今斤金筋津仅紧锦进近尽劲禁浸亲侵钦琴勤禽寝心辛新薪欣信寻因音阴银引饮印隐崩绷蹦朋鹏棚蓬捧碰蒙梦猛孟风封峰锋蜂丰枫疯逢缝奉凤登灯等瞪疼腾藤冷能更耕梗耿坑横衡恒亨哼曾增憎赠层僧生升声胜圣剩省绳整正证政郑争挣征症呈程成城诚承乘惩称秤撑扔仍冰兵并病柄屏瓶平评凭明名鸣铭命丁盯顶定订听厅停亭庭廷挺零灵铃龄陵凌领令另宁凝京经精晶惊景警井净静敬镜境竞青轻清倾情晴请庆星兴猩腥形型刑行醒性姓幸英应鹰迎营赢影映硬春纯唇醇蠢村存寸顿盾蹲钝滚棍昏婚魂浑混坤困昆伦轮论沦润顺瞬孙损笋吞屯温文纹闻稳吻问准尊遵")
        addChars(V_ANG, "昂帮邦绑棒傍旁庞胖忙盲芒茫当挡党荡汤糖唐堂躺烫狼廊郎朗浪囊钢刚纲岗港杠抗康慷扛行航杭桑丧嗓伤商赏上尚张章彰掌涨丈仗账障昌唱畅倡常尝场肠长厂让嚷脏葬藏仓苍舱光广逛狂框况矿荒慌黄皇煌晃谎网往忘旺望汪王亡庄装妆壮撞窗床闯创双爽江姜将僵讲奖降酱枪腔墙强抢香乡箱相湘想响向象像项巷央秧扬阳羊洋杨养氧样量良凉粮梁亮辆谅娘")
        addChars(V_ONG, "东冬懂动冻洞栋通同童铜统桶痛龙隆笼拢弄公工功攻宫弓供共贡空控恐孔红宏洪虹鸿轰哄总宗纵综棕聪从丛松送宋颂中忠终钟钟肿种众重冲充虫宠崇荣融容溶熔用拥庸永泳勇涌穷穹兄胸凶雄熊穷")
    }

    fun detect(rows: List<LyricRow>): SongRhymeMap {
        if (rows.isEmpty()) return SongRhymeMap.Empty

        val nodes = ArrayList<SyllableNode>(rows.size * 8)
        for (rowIdx in rows.indices) {
            val text = rows[rowIdx].text
            if (text.isBlank()) continue
            extractRowSyllables(rowIdx, text, nodes)
        }
        if (nodes.size < 2) return SongRhymeMap(List(rows.size) { emptyList() })

        // 按行索引建范围表，方便在局部 Bar 窗口内做 Raplysaattori 元音链对齐
        val rowRanges = IntArray(rows.size * 2) { -1 }
        for (idx in nodes.indices) {
            val r = nodes[idx].rowIdx
            if (rowRanges[r * 2] == -1) rowRanges[r * 2] = idx
            rowRanges[r * 2 + 1] = idx + 1
        }
        val nonEmptyRows = (rows.indices).filter { rowRanges[it * 2] != -1 }
        if (nonEmptyRows.size < 2) return SongRhymeMap(List(rows.size) { emptyList() })

        // 每个音节节点归属的韵脚组（直接记录 groupId，避免全局并查集误把无关位置串成一大片）
        val nodeGroup = IntArray(nodes.size) { -1 }
        val nodeStrength = FloatArray(nodes.size) { 0f }
        var nextGroupId = 0

        fun assignPair(aStart: Int, bStart: Int, len: Int, score: Float) {
            // 若其中任一端已有组，复用其组号（且仅当尾元音一致时复用，防止跨韵串组）
            var gid = -1
            for (o in 0 until len) {
                if (nodeGroup[aStart + o] >= 0) { gid = nodeGroup[aStart + o]; break }
            }
            if (gid < 0) {
                for (o in 0 until len) {
                    if (nodeGroup[bStart + o] >= 0) { gid = nodeGroup[bStart + o]; break }
                }
            }
            if (gid < 0) gid = nextGroupId++

            // 把整段多音节链（包括英文多音节词的全部音节）统一赋同一个 groupId
            fun markChain(startIdx: Int) {
                val r = nodes[startIdx].rowIdx
                val rFrom = rowRanges[r * 2]
                val rTo = rowRanges[r * 2 + 1]
                val minWord = nodes[startIdx].wordIdx
                val maxWord = nodes[startIdx + len - 1].wordIdx
                for (idx in rFrom until rTo) {
                    val w = nodes[idx].wordIdx
                    if (w in minWord..maxWord) {
                        if (nodeGroup[idx] < 0 || score > nodeStrength[idx]) {
                            nodeGroup[idx] = gid
                            nodeStrength[idx] = max(nodeStrength[idx], score)
                        }
                    }
                }
            }
            markChain(aStart)
            markChain(bStart)
        }

        // 记录每行真正的句末音节索引（剥离尾端纯语气词）
        val rowEndNode = IntArray(rows.size) { -1 }
        for (r in nonEmptyRows) {
            rowEndNode[r] = findLineEndAnchor(nodes, rowRanges[r * 2], rowRanges[r * 2 + 1]) ?: -1
        }

        // =========================================================================
        // 阶段 1（绝对优先）：Raplysaattori 句末多音节 & 单音节押韵（相邻 1..4 Bar）
        // 从行尾倒着比对元音序列：优先抓 4 押 -> 3 押 -> 2 押 -> 1 押（支持近似元音押韵）
        // =========================================================================
        val endWindowBars = 4
        for (iPos in nonEmptyRows.indices) {
            val rA = nonEmptyRows[iPos]
            val endA = rowEndNode[rA]
            if (endA < 0) continue
            val aFrom = rowRanges[rA * 2]
            val maxJ = min(nonEmptyRows.lastIndex, iPos + endWindowBars)

            for (jPos in (iPos + 1)..maxJ) {
                val rB = nonEmptyRows[jPos]
                val endB = rowEndNode[rB]
                if (endB < 0) continue
                val bFrom = rowRanges[rB * 2]

                val matchLen = matchEndSuffixLength(nodes, aFrom, endA, bFrom, endB)
                if (matchLen >= 1) {
                    val codaBonus = if (nodes[endA].coda == nodes[endB].coda) 0.08f else 0f
                    val score = when {
                        matchLen >= 3 -> 1.0f
                        matchLen == 2 -> 0.94f
                        else -> (0.80f + codaBonus).coerceAtMost(0.92f)
                    }
                    assignPair(endA - matchLen + 1, endB - matchLen + 1, matchLen, score)
                }
            }
        }

        // =========================================================================
        // 阶段 2（严格克制）：仅补充“句内呼应本句句末主韵脚”（Internal-to-End）
        // 绝不在句首/句中凭空匹配与句末无关的词，杜绝整行乱亮
        // =========================================================================
        for (iPos in nonEmptyRows.indices) {
            val rA = nonEmptyRows[iPos]
            val aFrom = rowRanges[rA * 2]
            val endA = rowEndNode[rA]
            if (endA < 0) continue

            val endGroup = nodeGroup[endA]
            if (endGroup >= 0 && endA - aFrom >= 4) {
                val endNode = nodes[endA]
                val prevEndVowel = if (endA - 1 >= aFrom) nodes[endA - 1].vowel else -1
                // 跳过句首第一个词，仅在句中实词处检查是否呼应本句句末主韵脚
                for (idx in (aFrom + 2)..(endA - 2)) {
                    val cand = nodes[idx]
                    if (cand.wordIdx == endNode.wordIdx) continue
                    if (cand.isStopWord || !cand.isWordFinalSyllable) continue
                    if (cand.wordLower == endNode.wordLower) continue
                    if (!vowelsCompatible(cand.vowel, endNode.vowel, middlePosition = false)) continue
                    // 仅保留强双音节呼应，避免单字偶然同元音在句中乱亮
                    val twoSylMatch = prevEndVowel >= 0 && idx - 1 >= aFrom &&
                        vowelsCompatible(nodes[idx - 1].vowel, prevEndVowel, middlePosition = false)
                    if (twoSylMatch) {
                        assignPair(idx - 1, endA - 1, 2, 0.86f)
                        break
                    }
                }
            }
        }

        // 3) 按首次出现顺序压缩 groupId，并合并同一行内紧邻且同组的字符区间
        val groupRemap = LinkedHashMap<Int, Int>()
        val perRow = MutableList(rows.size) { ArrayList<RhymeSpan>() }

        var i = 0
        while (i < nodes.size) {
            val rawG = nodeGroup[i]
            if (rawG < 0) {
                i++
                continue
            }
            val rowIdx = nodes[i].rowIdx
            val groupId = groupRemap.getOrPut(rawG) { groupRemap.size }
            var spanStart = nodes[i].startChar
            var spanEnd = nodes[i].endChar
            var maxStr = nodeStrength[i]

            var j = i + 1
            while (j < nodes.size && nodes[j].rowIdx == rowIdx && nodeGroup[j] == rawG) {
                val gap = nodes[j].startChar - spanEnd
                if (gap <= 2) {
                    spanEnd = max(spanEnd, nodes[j].endChar)
                    maxStr = max(maxStr, nodeStrength[j])
                    j++
                } else {
                    break
                }
            }
            val textLen = rows[rowIdx].text.length
            val s = spanStart.coerceIn(0, textLen)
            val e = spanEnd.coerceIn(s, textLen)
            if (e > s) {
                perRow[rowIdx] += RhymeSpan(s, e, groupId, maxStr.coerceIn(0.45f, 1f))
            }
            i = j
        }

        val groupCounts = HashMap<Int, Int>()
        for (list in perRow) {
            for (sp in list) groupCounts[sp.groupId] = (groupCounts[sp.groupId] ?: 0) + 1
        }
        val cleaned = perRow.map { list ->
            list.filter { (groupCounts[it.groupId] ?: 0) >= 2 }
        }
        return SongRhymeMap(cleaned, aiEnhanced = false)
    }

    /**
     * Raplysaattori 核心行尾倒序元音链匹配：
     * 从两行句末锚点倒推，计算最长连续押韵音节数（0..4）。
     * - 句末最后 1 个音节要求主元音一致（英文放开尾辅音限制，完整支持说唱 Slant/Assonance Rhyme）；
     * - 倒数第 2~4 个音节允许弱读元音宽容（如 `rosary [OW-ER-IY]` 匹配 `cold to me [OW-UH-IY]`）。
     */
    private fun matchEndSuffixLength(
        nodes: List<SyllableNode>,
        aFrom: Int,
        endA: Int,
        bFrom: Int,
        endB: Int,
    ): Int {
        val naLast = nodes[endA]
        val nbLast = nodes[endB]
        // 最后一个音节必须元音一致
        if (!vowelsCompatible(naLast.vowel, nbLast.vowel, middlePosition = false)) return 0

        val maxLen = min(4, min(endA - aFrom + 1, endB - bFrom + 1))
        var matchedLen = 1
        var hasDifferentWord = naLast.wordLower != nbLast.wordLower

        while (matchedLen < maxLen) {
            val na = nodes[endA - matchedLen]
            val nb = nodes[endB - matchedLen]
            // 中间弱读位（第 2 位，且前面还有第 3 位强元音匹配时）允许 schwa/er/ih 宽容
            val exact = vowelsCompatible(na.vowel, nb.vowel, middlePosition = false)
            val weakBridge = !exact && matchedLen == 1 && matchedLen + 1 < maxLen &&
                isWeakReducedVowel(na.vowel) && isWeakReducedVowel(nb.vowel) &&
                vowelsCompatible(nodes[endA - 2].vowel, nodes[endB - 2].vowel, middlePosition = false)
            if (exact || weakBridge) {
                if (na.wordLower != nb.wordLower) hasDifferentWord = true
                matchedLen++
            } else {
                break
            }
        }

        // 若完全是同一个重复词（如两句都以 "yeah" 或 "you" 结尾且前面不押韵），不标为押韵
        if (!hasDifferentWord) return 0
        return matchedLen
    }

    private fun vowelsCompatible(v1: Int, v2: Int, middlePosition: Boolean): Boolean {
        if (v1 == v2) return true
        // 说唱常见近似元音：中文/英文长短 i（IH/IY），以及低元音 AA/UH 在弱读位
        if ((v1 == V_IH && v2 == V_IY) || (v1 == V_IY && v2 == V_IH)) return true
        if (middlePosition && isWeakReducedVowel(v1) && isWeakReducedVowel(v2)) return true
        return false
    }

    private fun isWeakReducedVowel(v: Int): Boolean =
        v == V_UH || v == V_ER || v == V_IH || v == V_EH

    private fun matchStrongInternalMulti(
        nodes: List<SyllableNode>,
        aFrom: Int,
        aTo: Int,
        bFrom: Int,
        bTo: Int,
        minK: Int,
        assign: (Int, Int, Int, Float) -> Unit,
    ) {
        val lenA = aTo - aFrom
        val lenB = bTo - bFrom
        if (lenA < minK || lenB < minK) return

        for (k in min(4, min(lenA, lenB)) downTo minK) {
            for (ia in aFrom..(aTo - k)) {
                val endA = nodes[ia + k - 1]
                // 句内多押必须落在词尾音节，且末尾词不能是停用词
                if (!endA.isWordFinalSyllable || endA.isStopWord) continue
                for (ib in bFrom..(bTo - k)) {
                    val endB = nodes[ib + k - 1]
                    if (!endB.isWordFinalSyllable || endB.isStopWord) continue
                    var ok = true
                    var allSame = true
                    for (o in 0 until k) {
                        val na = nodes[ia + o]
                        val nb = nodes[ib + o]
                        if (!vowelsCompatible(na.vowel, nb.vowel, middlePosition = (o > 0 && o < k - 1))) {
                            ok = false
                            break
                        }
                        if (na.wordLower != nb.wordLower) allSame = false
                    }
                    if (!ok || allSame) continue
                    // 英文 2 押在句内额外要求尾辅音一致或其中一方在句末，避免高频词组误报
                    if (k == 2 && !endA.isCjk && !endB.isCjk && !endA.isLineEndWord && !endB.isLineEndWord) {
                        if (endA.coda != endB.coda) continue
                    }
                    val score = if (k >= 3) 0.90f else 0.82f
                    assign(ia, ib, k, score)
                    return // 每对相邻行句内只取最强一组，防止整行发花
                }
            }
        }
    }

    private fun findLineEndAnchor(nodes: List<SyllableNode>, from: Int, to: Int): Int? {
        for (idx in (to - 1) downTo from) {
            val n = nodes[idx]
            val ignore = if (n.isCjk) n.wordLower[0] in ZH_STOP_CHARS else n.wordLower in EN_END_IGNORE_WORDS
            if (!ignore) return idx
        }
        return if (to > from) to - 1 else null
    }

    private fun extractRowSyllables(rowIdx: Int, text: String, out: MutableList<SyllableNode>) {
        // 剥离括号里的和声标签如 (Yeah) [Chorus]，避免干扰主句句末韵脚锚点
        val tokens = ArrayList<Triple<Int, Int, Boolean>>() // start, end, isCjk
        var i = 0
        var wordIdx = 0
        var parenDepth = 0
        var bracketDepth = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                ch == '(' || ch == '（' -> { parenDepth++; i++ }
                ch == ')' || ch == '）' -> { if (parenDepth > 0) parenDepth--; i++ }
                ch == '[' || ch == '【' -> { bracketDepth++; i++ }
                ch == ']' || ch == '】' -> { if (bracketDepth > 0) bracketDepth--; i++ }
                parenDepth > 0 || bracketDepth > 0 -> i++
                isCjkChar(ch) -> {
                    tokens += Triple(i, i + 1, true)
                    i++
                }
                ch.isLetter() -> {
                    val start = i
                    i++
                    while (i < text.length && (text[i].isLetter() || text[i] == '\'' || text[i] == '’')) {
                        i++
                    }
                    tokens += Triple(start, i, false)
                }
                else -> i++
            }
        }
        if (tokens.isEmpty()) return

        // 找到本行最后一个非纯语气词 token 作为 lineEndWord（不跳过 you/me/up/no/so 等真实句末押韵词）
        var lastContentToken = tokens.lastIndex
        while (lastContentToken >= 0) {
            val (s, e, isCjk) = tokens[lastContentToken]
            val raw = text.substring(s, e)
            val ignore = if (isCjk) raw[0] in ZH_STOP_CHARS else raw.lowercase(Locale.ROOT).replace("’", "'").trim('\'') in EN_END_IGNORE_WORDS
            if (!ignore) break
            lastContentToken--
        }

        for (tIdx in tokens.indices) {
            val (s, e, isCjk) = tokens[tIdx]
            val raw = text.substring(s, e)
            val isEnd = tIdx >= lastContentToken && lastContentToken >= 0
            if (isCjk) {
                val ch = raw[0]
                val bucket = ZH_RHYME_MAP[ch] ?: continue
                out += SyllableNode(
                    globalIndex = out.size,
                    rowIdx = rowIdx,
                    wordIdx = wordIdx,
                    startChar = s,
                    endChar = e,
                    wordLower = raw,
                    vowel = bucket,
                    coda = if (bucket == V_AN || bucket == V_EN || bucket == V_ANG || bucket == V_ONG) C_NASAL else C_NONE,
                    isLineEndWord = isEnd,
                    isWordFinalSyllable = true,
                    isStopWord = ch in ZH_STOP_CHARS,
                    isCjk = true,
                )
            } else {
                val lower = raw.lowercase(Locale.ROOT).replace("’", "'").trim('\'')
                if (lower.isEmpty()) continue
                val (vowels, coda) = englishWordPhonetics(lower)
                if (vowels.isEmpty()) continue
                val stop = lower in EN_INTERNAL_STOP_WORDS
                for (vIdx in vowels.indices) {
                    out += SyllableNode(
                        globalIndex = out.size,
                        rowIdx = rowIdx,
                        wordIdx = wordIdx,
                        startChar = s,
                        endChar = e,
                        wordLower = lower,
                        vowel = vowels[vIdx],
                        coda = if (vIdx == vowels.lastIndex) coda else C_NONE,
                        isLineEndWord = isEnd,
                        isWordFinalSyllable = vIdx == vowels.lastIndex,
                        isStopWord = stop,
                        isCjk = false,
                    )
                }
            }
            wordIdx++
        }
    }

    /** 英文说唱词 -> (音节元音数组, 尾辅音族)。优先查词典，未命中走规则 G2P。 */
    internal fun englishWordPhonetics(rawLower: String): Pair<IntArray, Int> {
        EN_DICT[rawLower]?.let { return it }

        // 常见说唱省略尾音：lookin' / runnin' -> looking / running；去掉所有格 's / 'd
        val strippedContraction = when {
            rawLower.endsWith("'s") && rawLower.length > 3 -> rawLower.dropLast(2)
            rawLower.endsWith("'d") && rawLower.length > 3 -> rawLower.dropLast(2)
            else -> rawLower
        }
        EN_DICT[strippedContraction]?.let { return it }

        val norm = when {
            strippedContraction.endsWith("in'") && strippedContraction.length > 3 -> strippedContraction.dropLast(1) + "g"
            strippedContraction.endsWith("in") && strippedContraction.length >= 5 && EN_DICT.containsKey(strippedContraction + "g") -> strippedContraction + "g"
            else -> strippedContraction.replace("'", "")
        }
        EN_DICT[norm]?.let { return it }

        // 递归剥离不影响主元音的屈折词尾：
        // 1) 复数/三单 -s / -es（vibes -> vibe, games -> game, bones -> bone, tries -> try）
        if (norm.endsWith("ies") && norm.length > 4) {
            val (v, _) = englishWordPhonetics(norm.dropLast(3) + "y")
            if (v.isNotEmpty()) return v to C_FRIC
        }
        if (norm.endsWith("s") && norm.length > 3 && !norm.endsWith("ss") && !norm.endsWith("us") && !norm.endsWith("is")) {
            val base = norm.dropLast(1)
            val (v, _) = englishWordPhonetics(base)
            if (v.isNotEmpty()) return v to C_FRIC
        }
        // 2) 过去式静音 -ed（played -> play, stopped -> stop, tried -> try, loved -> love），仅 t/d 后 -ed 独立成音节
        if (norm.endsWith("ied") && norm.length > 4) {
            val (v, _) = englishWordPhonetics(norm.dropLast(3) + "y")
            if (v.isNotEmpty()) return v to C_STOP
        }
        if (norm.endsWith("ed") && norm.length > 4) {
            val beforeEd = norm[norm.length - 3]
            if (beforeEd != 't' && beforeEd != 'd') {
                val baseDropD = norm.dropLast(1) // loved -> love, moved -> move, faded handled above
                val baseDropEd = norm.dropLast(2) // played -> play, stopped -> stopp
                val cleanDropEd = if (baseDropEd.length >= 3 && baseDropEd.last() == baseDropEd[baseDropEd.length - 2]) {
                    baseDropEd.dropLast(1)
                } else baseDropEd
                EN_DICT[baseDropD]?.let { (v, _) -> return v to C_STOP }
                EN_DICT[cleanDropEd]?.let { (v, _) -> return v to C_STOP }
                val stem = if (baseDropEd.endsWith("a") || baseDropEd.endsWith("o") || baseDropEd.endsWith("y") || baseDropEd.endsWith("w")) {
                    baseDropEd
                } else if (baseDropEd.length >= 3 && baseDropEd.last() == baseDropEd[baseDropEd.length - 2]) {
                    baseDropEd.dropLast(1)
                } else {
                    baseDropD
                }
                val (v, _) = englishWordPhonetics(stem)
                if (v.isNotEmpty()) return v to C_STOP
            }
        }
        if (norm.endsWith("ing") && norm.length > 4) {
            val stem = norm.dropLast(3)
            EN_DICT[stem]?.let { (v, _) -> return (v + V_IH) to C_NASAL }
        }

        val vowels = ArrayList<Int>(4)
        var i = 0
        val n = norm.length
        // 识别末尾静音 e（如 make / time / home / cube）
        val hasSilentE = n >= 3 && norm.endsWith('e') && !norm.endsWith("ee") &&
            !norm.endsWith("ie") && !norm.endsWith("ye") && !norm.endsWith("le") &&
            norm[n - 2] !in "aeiouy" && norm.substring(0, n - 1).any { it in "aeiouy" }
        val limit = if (hasSilentE) n - 1 else n

        // 处理常见后缀 -tion / -sion
        val hasTion = norm.endsWith("tion") || norm.endsWith("sion")
        val scanLimit = if (hasTion && n > 4) n - 4 else limit

        while (i < scanLimit) {
            val c = norm[i]
            if (c !in "aeiouy") {
                i++
                continue
            }
            // 词首 y 是辅音（yes / you / young）
            if (c == 'y' && i == 0) {
                i++
                continue
            }
            val next = if (i + 1 < scanLimit) norm[i + 1] else '\u0000'
            val next2 = if (i + 2 < n) norm[i + 2] else '\u0000'
            val digram = "$c$next"
            val isLastVowelGroup = (i + 2 >= scanLimit) || norm.substring(min(i + 2, scanLimit), scanLimit).none { it in "aeiouy" }

            when {
                digram == "ai" || digram == "ay" || digram == "ei" || digram == "ey" -> {
                    vowels += V_EI; i += 2
                }
                digram == "ee" || digram == "ea" -> {
                    vowels += V_IY; i += 2
                }
                digram == "ie" -> {
                    vowels += if (isLastVowelGroup && n <= 4) V_AI else V_IY; i += 2
                }
                digram == "oa" || digram == "oe" -> {
                    vowels += V_OW; i += 2
                }
                digram == "oi" || digram == "oy" -> {
                    vowels += V_OI; i += 2
                }
                digram == "oo" || digram == "ew" || digram == "ue" || digram == "ui" -> {
                    vowels += V_UW; i += 2
                }
                digram == "ou" || digram == "ow" -> {
                    vowels += if (norm.endsWith("ow") && n <= 5) V_OW else V_AO; i += 2
                }
                digram == "au" || digram == "aw" -> {
                    vowels += V_AA; i += 2
                }
                c == 'i' && i + 2 < n && norm.startsWith("igh", i) -> {
                    vowels += V_AI; i += 3
                }
                (c == 'e' || c == 'i' || c == 'u') && next == 'r' && (i + 2 >= n || norm[i + 2] !in "aeiouy") -> {
                    vowels += V_ER; i += 2
                }
                c == 'a' && next == 'r' && (i + 2 >= n || norm[i + 2] !in "aeiouy") -> {
                    vowels += V_AA; i += 2
                }
                c == 'o' && next == 'r' && (i + 2 >= n || norm[i + 2] !in "aeiouy") -> {
                    vowels += V_OW; i += 2
                }
                c == 'a' && (next == 'l' && next2 == 'l' || next == 'l' && next2 == 'k') -> {
                    vowels += V_AA; i++
                }
                else -> {
                    val atWordEnd = (i == scanLimit - 1) && !hasSilentE && !hasTion
                    val v = when (c) {
                        'a' -> if (hasSilentE && isLastVowelGroup) V_EI else if (atWordEnd) V_UH else V_AE
                        'e' -> if ((hasSilentE && isLastVowelGroup) || atWordEnd) V_IY else V_EH
                        'i' -> if ((hasSilentE && isLastVowelGroup) || atWordEnd) V_AI else V_IH
                        'o' -> if ((hasSilentE && isLastVowelGroup) || atWordEnd) V_OW else V_AA
                        'u' -> if ((hasSilentE && isLastVowelGroup) || atWordEnd) V_UW else V_UH
                        'y' -> if (n <= 3) V_AI else V_IY
                        else -> V_UH
                    }
                    vowels += v
                    i++
                }
            }
        }

        if (hasTion) {
            vowels += V_UH
        } else if (norm.endsWith("le") && n >= 4 && norm[n - 3] !in "aeiouy") {
            vowels += V_UH
        }

        val codaChar = if (hasSilentE && n >= 2) norm[n - 2] else norm.lastOrNull() ?: '\u0000'
        val coda = when {
            hasTion || codaChar in "mn" -> C_NASAL
            codaChar in "pbtdkgc" -> C_STOP
            codaChar in "fvszxj" -> C_FRIC
            codaChar in "lr" -> C_LIQ
            else -> C_NONE
        }
        return vowels.toIntArray() to coda
    }

    private fun isCjkChar(c: Char): Boolean {
        val code = c.code
        return code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF
    }
}
