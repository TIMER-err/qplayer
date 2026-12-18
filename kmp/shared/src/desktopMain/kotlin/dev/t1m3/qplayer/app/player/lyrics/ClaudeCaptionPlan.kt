package dev.t1m3.qplayer.app.player.lyrics

import dev.t1m3.qplayer.app.bridge.LyricRow
import dev.t1m3.qplayer.app.bridge.LyricSyllable
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.random.Random

/**
 * 歌词位置分类（与参考表格和 cue-plan.js 一一对应）。
 */
internal enum class CaptionKind {
    /** 作者 / Credits：固定使用等宽标签蒙太奇，职务与姓名一起切换。 */
    Credit,
    /** 句间长音：阶梯错层接句、错位重影、点阵成字、居中渐大、跨镜头三处接词。 */
    Bridge,
    /** 句末长音：急推与字形扰动、散字归位、居中渐大。 */
    LongEnd,
    /** 普通句：以同行逐词渐现、两行递进、短语快切为主，少用模糊渐清。 */
    Line,
    /** 间奏：点阵成字、三点留词再收拢。 */
    Break,
}

/**
 * 参考 index.html / render/presets.js 中的 13 种歌词动效 + 同行逐词渐现（WordBuild）。
 */
internal enum class CaptionEffect(val frameCount: Int) {
    /** 等宽标签蒙太奇 (41.44s - 60.48s) */
    Label(476),
    /** 阶梯错层接句 (25.00s - 27.64s) */
    Step(66),
    /** 错位重影 (23.64s - 24.48s) */
    Jitter(21),
    /** 点阵成字 (14.84s - 15.76s) */
    Dots(23),
    /** 居中渐大 (11.56s - 13.36s) */
    Grow(45),
    /** 跨镜头三处接词 (22.24s - 24.48s) */
    Relay(56),
    /** 急推与字形扰动 (9.48s - 11.20s) */
    Punch(43),
    /** 散字归位 (7.00s - 8.08s) */
    Gather(27),
    /** 整句由虚入实 (60.48s - 61.48s)，渲染时提升至高帧率平滑步进 */
    Resolve(25),
    /** 两行递进收句 (64.96s - 66.96s) */
    Couplet(50),
    /** 居中逐词/短语硬切 (4.80s - 7.00s) */
    Center(55),
    /** 粗衬线快切 (32.80s - 34.72s) */
    Heavy(48),
    /** 三点留词再收拢 (15.76s - 19.20s) */
    Map(86),
    /** 同行逐词累积显现（普通句主力，高帧率平滑逐词补全整行） */
    WordBuild(96),
    /** 超长音（>=3s）锚点词单行全曲速切：固定中心锚点词，同位置极速替换全曲含该词句子的左右文并向两侧渐糊 */
    AnchorEcho(180),
    /** 炭笔空心勾勒：SDF 双道微颤空心描边（内带铅灰擦痕）向笔芯自然浸墨填实 */
    HollowSketch(56),
    /** 宣纸浓墨洇干：落笔饱墨粗胀、飞溅细墨点与水晕，随纸纤维吸水收束为锐利手印字 */
    WetBleed(50),
    /** 孔版套印错位：青绿/暖粉双色手绘错版重影与横向微拉扯抖动归位 */
    RisoTremor(46),
    /** 枯笔飞白皴擦：笔画内部横向鬃毛缺墨拉丝飞白，随后湿墨覆压填实 */
    DryBrush(54),
    /** 碎墨聚字风化：手点不规则墨渍凝结成字，尾拍沿风向干墨剥落 */
    InkCrumble(62),
    /** 活字手摆微跳：单字独立微倾角、基线高低差与蘸墨浓淡交错，两帧一拍呼吸微跳 */
    DancingGlyphs(56),
    /** 钢笔排线显字：字腔内 45° 手绘钢笔交叉排线隔帧重绘微颤，逐步加密融合为实心墨字 */
    NibCrosshatch(58),
    /** 说唱韵脚浮光落印：整句优雅衬线呈现，命中押韵词时同韵组扫过温润手刷墨晕与柔和浮光微抬 */
    RhymeCadence(72),
}

/** 锚点词在全曲某一句中的切分结果：保证每句的 [anchor] 严格对齐在同一中心位置。 */
internal data class AnchorMatchLine(
    val prefix: String,
    val anchor: String,
    val suffix: String,
)

/** 浮现在主特效右上角的并行句、和音或带括号短句。 */
internal data class BackingCaptionCue(
    val start: Long,
    val end: Long,
    val text: String,
)

/** 主歌词动效时间轴与右上角并行和音/括号短句时间轴。 */
internal data class ClaudeCaptionTimeline(
    val main: List<CaptionCue>,
    val backing: List<BackingCaptionCue>,
) {
    fun backingAt(ms: Long): List<BackingCaptionCue> =
        backing.filter { ms >= it.start && ms < it.end }
}

internal data class CaptionCue(
    val start: Long,
    val end: Long,
    val text: String,
    val kind: CaptionKind,
    val effect: CaptionEffect,
    val parts: List<String>? = null,
    val partStartFracs: List<Float>? = null,
    val accentMs: Long = start,
    val variant: Int = 0,
    val anchorMatches: List<AnchorMatchLine>? = null,
    val preBreakText: String? = null,
    val rhymeSpans: List<RhymeSpan> = emptyList(),
)

private data class WordSpan(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val peakDurationMs: Long,
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

private val creditRoleWithColonRegex = Regex(
    """^(?:""" +
        // 中文演职员与版权标签（支持斜杠/顿号/&组合，如 词/曲、混音/母带）
        """(?:作[词詞曲]|[词詞]曲|[词詞曲唱]|编曲|編曲|作者|演唱|原唱|翻唱|主唱|歌手|制作人?|製作人?|配唱制作人?|执行制作人?|监制|監製|总监制|出品人?|企划|企劃|统筹|統籌|宣发|發行|发行|版权|版權|录音师?|錄音師?|录音室|錄音室|混音师?|混音師?|混音室|母带(?:处理|工程[师師]?|後期|后期)?|母帶(?:處理|工程師)?|人声(?:编辑|录音|处理)?|和声(?:编写|编唱|演唱)?|和聲(?:編寫|演唱)?|伴唱|弦乐(?:编写|监制|录音)?|吉他|电吉他|木吉他|贝斯|貝斯|鼓|架子鼓|键盘|鍵盤|钢琴|鋼琴|合成器|小提琴|大提琴|萨克斯|长笛|笛子|古筝|琵琶|二胡|唢呐|设计|封面设计|视觉|文案|鸣谢|鳴謝|OP|SP|A&R)""" +
        """(?:[\s/／、&＋+]+(?:作[词詞曲]|[词詞]曲|[词詞曲唱]|编曲|編曲|作者|演唱|制作人?|製作人?|监制|录音师?|混音师?|母带(?:处理|工程[师師]?)?|和声|伴唱|吉他|贝斯|鼓|键盘|钢琴|合成器|OP|SP))*""" +
        """|""" +
        // 英文演职员标签（支持 & / / 组合，如 Mixed & Mastered、Producer、Author、Executive Producer 等）
        """(?:(?:co[\s-]?|executive\s+|vocal\s+|assistant\s+|associate\s+|lead\s+|backing\s+|background\s+|additional\s+|recording\s+|mixing\s+|mix\s+|mastering\s+|sound\s+|audio\s+|electric\s+|acoustic\s+|bass\s+)?""" +
        """(?:credits?|credict|author|artist|singer|vocalist|vocals?|lyrics?|lyricist|written(?:\s+by)?|writer|song\s*writer|composer|composed(?:\s+by)?|music(?:\s+by)?|producer|produced(?:\s+by)?|production|arranged(?:\s+by)?|arrangement|arranger|mixed(?:\s+by)?|mixing|mastered(?:\s+by)?|mastering|recorded(?:\s+by)?|recording|engineered(?:\s+by)?|engineer|performed(?:\s+by)?|performer|featuring|feat\.?|guitar|bass|drums?|percussion|keyboards?|keys|piano|strings?|violin|cello|synth(?:esizer)?|programming|programmer|horns?|sax(?:ophone)?|trumpet|flute|choir|chorus|studio|label|publisher|publishing|copyright|director|supervisor|manager|a&r|op|sp))""" +
        """(?:\s*(?:&|/|and)\s*(?:lyrics?|music|written|composed|produced|arranged|mixed|mastered|recorded|engineered|vocals?|guitar|bass|drums?|keys|piano|synth|op|sp))*(?:\s+by)?""" +
        """)\s*(?:[:：]|[-–—]\s+)""",
    RegexOption.IGNORE_CASE,
)

// 支持无冒号的英文署名句，例如 "Produced by Kanye West" / "Written by ..." / "Mixed & Mastered by ..."
private val creditEnglishByRegex = Regex(
    """^(?:(?:co[\s-]?|executive\s+|vocal\s+|additional\s+)?(?:written|lyrics|music|composed|produced|arranged|mixed|mastered|recorded|engineered|performed|sung|directed|edited|programmed)(?:\s*(?:&|/|and)\s*(?:written|lyrics|music|composed|produced|arranged|mixed|mastered|recorded|engineered|performed))*)\s+by\s+\S+""",
    RegexOption.IGNORE_CASE,
)

// 开场正式歌词之前的通用「短标签：姓名」署名行（捕获任意小众乐器/职务，例如 "Cello: ..."、"萨克斯：..."）
private val introGenericCreditRegex = Regex(
    """^[^\s:：。！？!?]{1,18}(?:\s+[^\s:：。！？!?]{1,14}){0,2}\s*[:：]\s*\S+""",
)

internal fun isCreditLine(text: String, inIntroSection: Boolean): Boolean {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return false
    if (creditRoleWithColonRegex.containsMatchIn(trimmed)) return true
    if (creditEnglishByRegex.containsMatchIn(trimmed)) return true
    if (inIntroSection && trimmed.length <= 64 && introGenericCreditRegex.matches(trimmed)) return true
    return false
}
private val interludeRegex = Regex(
    """^[（(\[【]?\s*(?:间奏|間奏|前奏|尾奏|instrumental(?: break)?|interlude|intro|outro)\s*[）)\]】]?$""",
    RegexOption.IGNORE_CASE,
)
private val coupletBreakRegex = Regex("""[，,、；;。！？!?]\s*""")
private val pureParenLineRegex = Regex("""^\s*[(（][^()（）]{1,64}[)）]\s*$""")
private val inlineParenRegex = Regex("""\s*[(（]([^()（）]{1,48})[)）]""")

internal val creditEffects = listOf(CaptionEffect.Label)
internal val bridgeEffects = listOf(
    CaptionEffect.Step,
    CaptionEffect.Jitter,
    CaptionEffect.Dots,
    CaptionEffect.Grow,
    CaptionEffect.Relay,
    CaptionEffect.HollowSketch,
    CaptionEffect.RisoTremor,
    CaptionEffect.DryBrush,
    CaptionEffect.NibCrosshatch,
)
private val bridgeWeighted: List<Pair<CaptionEffect, Int>> = listOf(
    CaptionEffect.Step to 4,
    CaptionEffect.Jitter to 4,
    CaptionEffect.Dots to 4,
    CaptionEffect.Grow to 4,
    CaptionEffect.Relay to 4,
    CaptionEffect.HollowSketch to 1,
    CaptionEffect.RisoTremor to 1,
    CaptionEffect.DryBrush to 1,
    CaptionEffect.NibCrosshatch to 1,
)
internal val longEndEffects = listOf(
    CaptionEffect.Punch,
    CaptionEffect.Gather,
    CaptionEffect.Grow,
    CaptionEffect.WetBleed,
    CaptionEffect.InkCrumble,
    CaptionEffect.HollowSketch,
)
private val longEndWeighted: List<Pair<CaptionEffect, Int>> = listOf(
    CaptionEffect.Punch to 4,
    CaptionEffect.Gather to 4,
    CaptionEffect.Grow to 4,
    CaptionEffect.WetBleed to 1,
    CaptionEffect.InkCrumble to 1,
    CaptionEffect.HollowSketch to 1,
)
internal val lineSegmentedEffects = listOf(
    CaptionEffect.WordBuild,
    CaptionEffect.Couplet,
    CaptionEffect.Center,
    CaptionEffect.Heavy,
    CaptionEffect.Resolve,
    CaptionEffect.Map,
    CaptionEffect.Relay,
    CaptionEffect.HollowSketch,
    CaptionEffect.WetBleed,
    CaptionEffect.RisoTremor,
    CaptionEffect.DryBrush,
    CaptionEffect.InkCrumble,
    CaptionEffect.DancingGlyphs,
    CaptionEffect.NibCrosshatch,
)
internal val breakEffects = listOf(
    CaptionEffect.Dots,
)

// 当整首歌没有任何逐词时间轴（纯整行 LRC）时，每行整句一起显示，不拆词也不假装逐词显现。
internal val untimedWholeLineWeighted: List<Pair<CaptionEffect, Int>> = listOf(
    CaptionEffect.Center to 7,
    CaptionEffect.Heavy to 5,
    CaptionEffect.Resolve to 4,
    CaptionEffect.DryBrush to 1,
    CaptionEffect.HollowSketch to 1,
    CaptionEffect.WetBleed to 1,
    CaptionEffect.RisoTremor to 1,
    CaptionEffect.NibCrosshatch to 1,
)

// 单段不可切分短句以原本经典特效为主（约 80%），少量穿插手绘墨迹特效。
private val singleUnitWeighted: List<Pair<CaptionEffect, Int>> = listOf(
    CaptionEffect.Center to 8,
    CaptionEffect.Heavy to 6,
    CaptionEffect.Resolve to 2,
    CaptionEffect.HollowSketch to 1,
    CaptionEffect.WetBleed to 1,
    CaptionEffect.DryBrush to 1,
    CaptionEffect.RisoTremor to 1,
    CaptionEffect.NibCrosshatch to 1,
)

// 普通句以原本经典动效（WordBuild / Couplet / Center / Heavy / Relay / Map）为主（约 80~86%），
// 新增手绘墨迹特效作为低频点缀（约 14~20%）。
private val lineTwoUnitWeighted: List<Pair<CaptionEffect, Int>> = listOf(
    CaptionEffect.WordBuild to 12,
    CaptionEffect.Couplet to 6,
    CaptionEffect.Center to 4,
    CaptionEffect.Resolve to 2,
    CaptionEffect.DryBrush to 1,
    CaptionEffect.HollowSketch to 1,
    CaptionEffect.WetBleed to 1,
    CaptionEffect.DancingGlyphs to 1,
    CaptionEffect.RisoTremor to 1,
    CaptionEffect.NibCrosshatch to 1,
)
private val lineThreeToFiveUnitWeighted: List<Pair<CaptionEffect, Int>> = listOf(
    CaptionEffect.WordBuild to 14,
    CaptionEffect.Couplet to 8,
    CaptionEffect.Resolve to 2,
    CaptionEffect.DryBrush to 1,
    CaptionEffect.HollowSketch to 1,
    CaptionEffect.WetBleed to 1,
    CaptionEffect.DancingGlyphs to 1,
    CaptionEffect.NibCrosshatch to 1,
    CaptionEffect.InkCrumble to 1,
)
private val lineSixPlusUnitWeighted: List<Pair<CaptionEffect, Int>> = listOf(
    CaptionEffect.WordBuild to 12,
    CaptionEffect.Couplet to 8,
    CaptionEffect.Center to 6,
    CaptionEffect.Heavy to 6,
    CaptionEffect.Relay to 4,
    CaptionEffect.Map to 4,
    CaptionEffect.Resolve to 2,
    CaptionEffect.DryBrush to 1,
    CaptionEffect.HollowSketch to 1,
    CaptionEffect.WetBleed to 1,
    CaptionEffect.DancingGlyphs to 1,
    CaptionEffect.NibCrosshatch to 1,
    CaptionEffect.InkCrumble to 1,
    CaptionEffect.RisoTremor to 1,
)
private val prefixCalmWeighted: List<Pair<CaptionEffect, Int>> = listOf(
    CaptionEffect.WordBuild to 12,
    CaptionEffect.Couplet to 6,
    CaptionEffect.Resolve to 2,
    CaptionEffect.DryBrush to 1,
    CaptionEffect.HollowSketch to 1,
)

internal fun graphemeClusters(text: String): List<String> {
    if (text.isEmpty()) return emptyList()
    val iter = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(text) }
    return buildList {
        var start = iter.first()
        var end = iter.next()
        while (end != BreakIterator.DONE) {
            add(text.substring(start, end))
            start = end
            end = iter.next()
        }
    }
}

private fun isCjkChar(ch: Char): Boolean {
    val block = Character.UnicodeBlock.of(ch)
    return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
        block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
        block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B ||
        block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS ||
        block == Character.UnicodeBlock.HIRAGANA ||
        block == Character.UnicodeBlock.KATAKANA ||
        block == Character.UnicodeBlock.HANGUL_SYLLABLES ||
        block == Character.UnicodeBlock.HANGUL_JAMO ||
        block == Character.UnicodeBlock.BOPOMOFO
}

private fun isNonCjkWordChar(ch: Char): Boolean = ch.isLetterOrDigit() && !isCjkChar(ch)

private fun isWordConnector(ch: Char): Boolean = ch == '\'' || ch == '’' || ch == '-'

private fun isTrailingPunct(ch: Char): Boolean =
    !ch.isLetterOrDigit() && !ch.isWhitespace() && ch !in charArrayOf('(', '（', '[', '【', '“', '‘', '《', '「')

private fun isClauseSplitPunct(ch: Char): Boolean =
    ch == ',' || ch == '，' || ch == '、' || ch == ';' || ch == '；' ||
        ch == '。' || ch == '!' || ch == '！' || ch == '?' || ch == '？'

/**
 * 秉持「无空格、无逗号/分句标点绝不切割」原则将歌词拆分为自然语义单元：
 * - 任何不含空格与逗号/句读的连续文本（无论中文还是英文）都保持完整，绝不拆成单字或半词；
 * - 括号短句 `(...)` / `（...）` 同样作为不可拆分的整体保留；
 * - 仅在空格或逗号/顿号/分号/句末标点处切分。
 */
internal fun tokenizeCaptionUnits(text: String): List<String> {
    if (text.isBlank()) return emptyList()
    val graphemes = graphemeClusters(text)
    val units = mutableListOf<String>()
    var i = 0
    while (i < graphemes.size) {
        val g = graphemes[i]
        val first = g[0]
        if (first.isWhitespace()) {
            if (units.isNotEmpty()) {
                units[units.lastIndex] = units.last() + g
            }
            i++
            continue
        }
        val sb = StringBuilder()
        if (first == '(' || first == '（') {
            val closeChar = if (first == '(') ')' else '）'
            var closeIdx = -1
            val limit = minOf(graphemes.size - 1, i + 40)
            for (k in i + 1..limit) {
                if (graphemes[k][0] == closeChar) {
                    closeIdx = k
                    break
                }
            }
            if (closeIdx > i) {
                for (k in i..closeIdx) sb.append(graphemes[k])
                i = closeIdx + 1
            } else {
                sb.append(g)
                i++
            }
        } else {
            // 连续读取直到遇到空白符、逗号/分句标点或括号起点；无空格无逗号绝不切割。
            while (i < graphemes.size) {
                val cur = graphemes[i]
                val c = cur[0]
                if (c.isWhitespace()) break
                if (sb.isNotEmpty() && (c == '(' || c == '（')) break
                sb.append(cur)
                i++
                if (isClauseSplitPunct(c)) break
            }
        }
        while (i < graphemes.size && isTrailingPunct(graphemes[i][0]) && !isClauseSplitPunct(graphemes[i][0])) {
            sb.append(graphemes[i])
            i++
        }
        while (i < graphemes.size && graphemes[i][0].isWhitespace()) {
            sb.append(graphemes[i])
            i++
        }
        val token = sb.toString()
        if (token.isNotBlank()) units += token
    }
    return units
}

/**
 * 按「无空格无逗号不切割」原则将逐音节歌词合并为自然词/短语单元：
 * 只要前一音节末尾既不是空白也不是逗号/分句标点，且当前音节不以空白开头，就合并为同一完整单元。
 */
private fun mergeSyllablesToWords(syllables: List<LyricSyllable>, lineEnd: Long): List<WordSpan> {
    if (syllables.isEmpty()) return emptyList()
    val merged = mutableListOf<WordSpan>()
    for (s in syllables) {
        val sEnd = (s.startMs + s.durationMs.coerceAtLeast(1L)).coerceAtMost(lineEnd)
        val cur = WordSpan(s.text, s.startMs, max(s.startMs + 1L, sEnd), s.durationMs)
        if (merged.isEmpty()) {
            merged += cur
            continue
        }
        val prev = merged.last()
        val prevLast = prev.text.lastOrNull()
        val curFirst = cur.text.firstOrNull()
        val hasSplitBoundary = prevLast == null || curFirst == null ||
            prevLast.isWhitespace() || curFirst.isWhitespace() ||
            isClauseSplitPunct(prevLast)
        val joinPunct = prevLast != null && curFirst != null &&
            !prevLast.isWhitespace() && cur.text.trim().all { isTrailingPunct(it) }
        if (!hasSplitBoundary || joinPunct) {
            merged[merged.lastIndex] = WordSpan(
                text = prev.text + cur.text,
                startMs = prev.startMs,
                endMs = max(prev.endMs, cur.endMs),
                peakDurationMs = max(prev.peakDurationMs, cur.peakDurationMs),
            )
        } else {
            merged += cur
        }
    }
    return merged
}

private fun pickEffect(
    options: List<CaptionEffect>,
    random: Random,
    lastEffect: CaptionEffect?,
): CaptionEffect {
    if (options.size <= 1) return options.first()
    val pool = options.filter { it != lastEffect }.ifEmpty { options }
    return pool.random(random)
}

private fun pickWeightedEffect(
    weighted: List<Pair<CaptionEffect, Int>>,
    random: Random,
    lastEffect: CaptionEffect?,
): CaptionEffect {
    val pool = weighted.filter { it.first != lastEffect }.ifEmpty { weighted }
    val total = pool.sumOf { it.second }.coerceAtLeast(1)
    var roll = random.nextInt(total)
    for ((effect, weight) in pool) {
        if (roll < weight) return effect
        roll -= weight
    }
    return pool.last().first
}

private fun naturalCoupletParts(text: String): List<String>? {
    val trimmed = text.trim()
    val len = trimmed.length
    if (len < 4) return null
    val match = coupletBreakRegex.findAll(trimmed)
        .filter { it.range.last + 1 in 2 until len - 1 }
        .minByOrNull { abs((it.range.last + 1) - len * 0.5) }
    if (match != null) {
        val splitAt = match.range.last + 1
        val first = trimmed.substring(0, splitAt)
        val rest = trimmed.substring(splitAt).trimStart()
        val restUnits = tokenizeCaptionUnits(rest)
        if (restUnits.size >= 2) {
            val mid = (restUnits.size / 2).coerceAtLeast(1)
            val second = restUnits.subList(0, mid).joinToString("")
            val ending = restUnits.subList(mid, restUnits.size).joinToString("")
            if (first.isNotBlank() && second.isNotBlank() && ending.isNotBlank()) {
                return listOf(first, second, ending)
            }
        }
    }
    return null
}

/**
 * 复刻 render/renderer.js 的 groupsFor(cue) 分段逻辑：
 * - 严格禁止截断英文单词；
 * - 对 Center / Heavy 快切：当句子词数 >= 3 时，每组尽量包含 >= 3 个词（例如 6+ 词按每组 3+ 词切分，
 *   3~5 词保持整段不拆成孤零零单个词），避免单字/单词乱蹦。
 */
internal fun captionGroupsFor(cue: CaptionCue): List<String>? {
    if (cue.effect == CaptionEffect.WordBuild) {
        val units = if (!cue.parts.isNullOrEmpty()) cue.parts else tokenizeCaptionUnits(cue.text)
        return units.ifEmpty { listOf(cue.text) }
    }
    val maxCount = when (cue.effect) {
        CaptionEffect.Step, CaptionEffect.Relay, CaptionEffect.Couplet -> 3
        CaptionEffect.Map, CaptionEffect.Center -> 4
        CaptionEffect.Heavy -> 5
        else -> return null
    }
    if ((cue.effect == CaptionEffect.Center || cue.effect == CaptionEffect.Heavy) && cue.kind != CaptionKind.Line) {
        return null
    }
    if (cue.effect == CaptionEffect.Couplet && cue.parts == null) {
        naturalCoupletParts(cue.text)?.let { return it }
    }
    val units: List<String> = if (!cue.parts.isNullOrEmpty()) {
        cue.parts
    } else {
        tokenizeCaptionUnits(cue.text)
    }
    if (units.isEmpty()) return listOf(cue.text)

    // Center / Heavy：若原句词数 >= 3，则确保每组至少 3 个词（6 词切 2 组×3 词，9 词切 3 组×3 词，3~5 词整段呈现）
    val count = if ((cue.effect == CaptionEffect.Center || cue.effect == CaptionEffect.Heavy) && units.size >= 3) {
        minOf(maxCount, max(1, units.size / 3))
    } else {
        maxCount
    }

    val n = minOf(count, units.size)
    val groups = List(n) { i ->
        val from = floor(i * units.size.toDouble() / n).toInt()
        val to = floor((i + 1) * units.size.toDouble() / n).toInt()
        units.subList(from, to).joinToString("")
    }
    // A held syllable can cross several positions without changing its spelling.
    if (cue.effect in listOf(CaptionEffect.Step, CaptionEffect.Map, CaptionEffect.Relay) && n == 1) {
        return List(maxCount) { cue.text }
    }
    if (cue.effect == CaptionEffect.Relay && n == 2) {
        return listOf(groups[0], groups[0], groups[1])
    }
    return groups
}

private const val ANCHOR_ECHO_MIN_MS = 2500L

private fun cleanAnchorToken(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    var start = 0
    var end = trimmed.length
    while (start < end && !trimmed[start].isLetterOrDigit()) start++
    while (end > start && !trimmed[end - 1].isLetterOrDigit()) end--
    return if (start < end) trimmed.substring(start, end) else ""
}

private fun findAnchorInLine(line: String, anchorToken: String, wholeWordOnly: Boolean): AnchorMatchLine? {
    if (line.isBlank() || anchorToken.isEmpty()) return null
    val isLatin = anchorToken.any { isNonCjkWordChar(it) }
    val regex = if (isLatin && wholeWordOnly) {
        Regex("""(?<![\p{L}\p{N}_])${Regex.escape(anchorToken)}(?![\p{L}\p{N}_])""", RegexOption.IGNORE_CASE)
    } else if (isLatin) {
        Regex(Regex.escape(anchorToken), RegexOption.IGNORE_CASE)
    } else {
        Regex(Regex.escape(anchorToken))
    }
    val m = regex.find(line) ?: return null
    return AnchorMatchLine(
        prefix = line.substring(0, m.range.first),
        anchor = line.substring(m.range.first, m.range.last + 1),
        suffix = line.substring(m.range.last + 1),
    )
}

private fun buildCurrentAnchorLine(
    wordSpans: List<WordSpan>,
    heldIdx: Int,
    anchorToken: String,
    fallbackLine: String,
): AnchorMatchLine {
    val heldRaw = wordSpans[heldIdx].text
    val localMatch = findAnchorInLine(heldRaw, anchorToken, wholeWordOnly = false)
    if (localMatch != null) {
        val before = wordSpans.subList(0, heldIdx).joinToString("") { it.text } + localMatch.prefix
        val after = localMatch.suffix + wordSpans.subList(heldIdx + 1, wordSpans.size).joinToString("") { it.text }
        return AnchorMatchLine(
            prefix = before.trimStart(),
            anchor = localMatch.anchor,
            suffix = after.trimEnd(),
        )
    }
    return findAnchorInLine(fallbackLine, anchorToken, wholeWordOnly = true)
        ?: findAnchorInLine(fallbackLine, anchorToken, wholeWordOnly = false)
        ?: AnchorMatchLine("", anchorToken, "")
}

/**
 * 在整首歌的正式歌词中检索所有包含 [anchorToken] 的句子（[currentLine] 排在首位），
 * 优先全词边界匹配，若不足则补充子串匹配（适配如 "xxxxlove xxxxxx" 或中文含词句）。
 */
private fun collectSongAnchorMatches(
    ordered: List<LyricRow>,
    currentIndex: Int,
    currentLine: AnchorMatchLine,
    anchorToken: String,
    random: Random,
): List<AnchorMatchLine> {
    if (anchorToken.isEmpty()) return emptyList()
    val isLatin = anchorToken.any { isNonCjkWordChar(it) }
    // 单字母英文词（如 "a" / "I"）过于泛滥且不适合子串匹配；中文单字（如 "爱"）允许。
    if (isLatin && anchorToken.length < 2) return emptyList()

    val seenNorm = LinkedHashSet<String>()
    fun normKey(m: AnchorMatchLine): String =
        (m.prefix + m.anchor + m.suffix).trim().lowercase(Locale.ROOT)
    seenNorm += normKey(currentLine)

    val othersWhole = mutableListOf<AnchorMatchLine>()
    val othersSub = mutableListOf<AnchorMatchLine>()
    var seenBody = false
    for ((idx, r) in ordered.withIndex()) {
        val t = r.text.trim()
        if (t.isEmpty()) continue
        val inIntro = !seenBody && idx < 20 && r.startMs < 45_000L
        if (isCreditLine(t, inIntro) || interludeRegex.matches(t)) continue
        seenBody = true
        if (idx == currentIndex) continue
        val whole = findAnchorInLine(t, anchorToken, wholeWordOnly = true)
        if (whole != null) {
            if (seenNorm.add(normKey(whole))) othersWhole += whole
        } else if (!isLatin || anchorToken.length >= 3) {
            val sub = findAnchorInLine(t, anchorToken, wholeWordOnly = false)
            if (sub != null && seenNorm.add(normKey(sub))) othersSub += sub
        }
    }

    val combined = (othersWhole + othersSub).toMutableList()
    if (combined.isEmpty()) return listOf(currentLine)
    combined.shuffle(random)
    return listOf(currentLine) + combined.take(15)
}

private fun spanFractions(spans: List<WordSpan>, segStart: Long, segEnd: Long): List<Float> {
    val spanLen = max(1L, segEnd - segStart).toFloat()
    return spans.map { ((it.startMs - segStart).toFloat() / spanLen).coerceIn(0f, 0.985f) }
}

private data class StrippedInlineParen(
    val mainText: String,
    val mainSyllables: List<LyricSyllable>,
    val extracted: List<BackingCaptionCue>,
)

/**
 * 若主歌词句中夹带括号和音/附注短句（例如 `'Cause all I need is a beat (All I need is love)`），
 * 将括号短句提取到右上角并行轨，并同步剥离对应音节，避免括号被拆散到下一句。
 */
private fun extractInlineParentheticals(
    text: String,
    syllables: List<LyricSyllable>,
    start: Long,
    end: Long,
): StrippedInlineParen {
    val matches = inlineParenRegex.findAll(text).toList()
    if (matches.isEmpty()) return StrippedInlineParen(text, syllables, emptyList())
    val strippedText = inlineParenRegex.replace(text, " ").replace(Regex("""\s{2,}"""), " ").trim()
    if (strippedText.isEmpty()) return StrippedInlineParen(text, syllables, emptyList())

    val removedRanges = matches.map { it.range }
    val extracted = mutableListOf<BackingCaptionCue>()
    val keptSyllables = mutableListOf<LyricSyllable>()

    if (syllables.isNotEmpty()) {
        // 将音节逐个映射回原文区间，精确定位括号短句的演唱起止时刻。
        val sylRanges = mutableListOf<Pair<LyricSyllable, IntRange>>()
        var cursor = 0
        for (s in syllables) {
            val trimmed = s.text.trim()
            val found = if (trimmed.isNotEmpty()) text.indexOf(trimmed, cursor) else cursor
            if (found >= 0) {
                val rEnd = (found + trimmed.length - 1).coerceAtLeast(found)
                sylRanges += s to (found..rEnd)
                cursor = found + trimmed.length
            } else {
                sylRanges += s to (cursor..cursor)
            }
        }
        for (m in matches) {
            val inside = sylRanges.filter { (_, r) -> r.first >= m.range.first && r.last <= m.range.last }
            val bStart = inside.minOfOrNull { it.first.startMs } ?: (start + ((end - start) * 0.42f).toLong())
            val bEnd = inside.maxOfOrNull { it.first.startMs + it.first.durationMs.coerceAtLeast(180L) }
                ?.coerceAtLeast(bStart + 450L)
                ?.coerceAtMost(max(end, bStart + 450L))
                ?: max(end, bStart + 600L)
            extracted += BackingCaptionCue(bStart, bEnd, m.value.trim())
        }
        for ((s, r) in sylRanges) {
            val inRemoved = removedRanges.any { rem -> r.first >= rem.first && r.last <= rem.last }
            if (!inRemoved) keptSyllables += s
        }
    } else {
        for (m in matches) {
            val frac = (m.range.first.toFloat() / max(1, text.length)).coerceIn(0f, 0.7f)
            val bStart = start + ((end - start) * frac).toLong()
            val bEnd = max(end, bStart + 600L)
            extracted += BackingCaptionCue(bStart, bEnd, m.value.trim())
        }
    }
    return StrippedInlineParen(strippedText, keptSyllables, extracted)
}

internal fun planClaudeCaptions(
    rows: List<LyricRow>,
    duration: Long,
    seed: Int,
    breakLabel: String,
    rhymeMap: SongRhymeMap = SongRhymeMap.Empty,
): List<CaptionCue> = planClaudeTimeline(rows, duration, seed, breakLabel, rhymeMap).main

internal fun planClaudeTimeline(
    rows: List<LyricRow>,
    duration: Long,
    seed: Int,
    breakLabel: String,
    rhymeMap: SongRhymeMap = SongRhymeMap.Empty,
): ClaudeCaptionTimeline {
    val random = Random(seed)
    val sorted = rows.withIndex().filter { it.value.text.isNotBlank() }
        .sortedWith(compareBy<IndexedValue<LyricRow>> { it.value.startMs }.thenBy { it.value.channel.background })

    // 将和音轨（channel.background）、与主句并行的重叠对唱/短句、以及重叠于主句中的括号短句
    // 独立分离到右上角并行小字轨，避免打断主句或被 distinctBy 丢弃。
    val ordered = mutableListOf<LyricRow>()
    val orderedOrigIndices = mutableListOf<Int>()
    val backing = mutableListOf<BackingCaptionCue>()
    for ((idx, entry) in sorted.withIndex()) {
        val r = entry.value
        val t = r.text.trim()
        val prevLead = ordered.lastOrNull()
        val prevLeadEnd = if (prevLead != null && prevLead.endMs > prevLead.startMs) prevLead.endMs else -1L
        val sameOnsetAsPrev = prevLead != null && r.startMs == prevLead.startMs
        val overlapsPrevLead = prevLeadEnd > 0L && r.startMs < prevLeadEnd - 150L
        val isParen = pureParenLineRegex.matches(t)
        val isBackingChannel = r.channel.background
        val routeToBacking = isBackingChannel || sameOnsetAsPrev || (overlapsPrevLead && (isParen || r.channel != prevLead?.channel || t.length <= 36))
        if (routeToBacking) {
            val nextStart = sorted.getOrNull(idx + 1)?.value?.startMs
            val bStart = r.startMs.coerceAtLeast(0L)
            val rawEnd = when {
                r.endMs > bStart -> r.endMs
                prevLeadEnd > bStart -> prevLeadEnd
                nextStart != null && nextStart > bStart -> minOf(nextStart, bStart + 2800L)
                duration > bStart -> minOf(duration, bStart + 2600L)
                else -> bStart + 2400L
            }
            backing += BackingCaptionCue(bStart, max(bStart + 450L, rawEnd), t)
        } else {
            ordered += r
            orderedOrigIndices += entry.index
        }
    }

    val result = mutableListOf<CaptionCue>()
    var covered = 0L
    var lastEffect: CaptionEffect? = null
    var lastBodyLyricText = ""

    fun emitBreak(start: Long, end: Long, label: String) {
        val chosen = pickEffect(breakEffects, random, lastEffect)
        lastEffect = chosen
        result += CaptionCue(
            start = start,
            end = end,
            text = label,
            kind = CaptionKind.Break,
            effect = chosen,
            variant = random.nextInt(4),
            preBreakText = lastBodyLyricText.takeIf { it.isNotBlank() },
        )
    }

    fun emitCalmLine(
        start: Long,
        end: Long,
        text: String,
        spans: List<WordSpan>? = null,
        rhymeSpans: List<RhymeSpan> = emptyList(),
    ) {
        if (end <= start || text.isBlank()) return
        val parts = spans?.map { it.text }
        val units = parts ?: tokenizeCaptionUnits(text)
        val chosen = when {
            units.size <= 1 -> pickWeightedEffect(singleUnitWeighted, random, lastEffect)
            units.size == 2 -> pickWeightedEffect(
                listOf(CaptionEffect.WordBuild to 6, CaptionEffect.Resolve to 1),
                random,
                lastEffect,
            )
            else -> pickWeightedEffect(prefixCalmWeighted, random, lastEffect)
        }
        lastEffect = chosen
        val fracs = if (!spans.isNullOrEmpty()) {
            spanFractions(spans, start, end)
        } else null
        result += CaptionCue(
            start = start,
            end = end,
            text = text,
            kind = CaptionKind.Line,
            effect = chosen,
            parts = parts,
            partStartFracs = fracs,
            variant = random.nextInt(4),
            rhymeSpans = rhymeSpans,
        )
    }

    fun gap(end: Long) {
        if (end - covered >= 4000L) emitBreak(covered, end, breakLabel)
    }

    // 若整首歌没有任何一句具备真实逐词时间轴（纯整行 LRC），沉浸式歌词每行整句一起显示。
    val songHasTimedWords = ordered.any { r ->
        r.timed && r.syllables.asSequence()
            .filter { it.text.isNotBlank() }
            .map { it.startMs }
            .distinct()
            .take(2)
            .count() >= 2
    }

    var seenBodyLyric = false
    for ((index, row) in ordered.withIndex()) {
        val start = row.startMs.coerceAtLeast(0L)
        val next = ordered.getOrNull(index + 1)?.startMs ?: duration.takeIf { it > 0L }
        val end = if (row.endMs > start) minOf(row.endMs, next ?: row.endMs) else next ?: (start + 4000L)
        if (end <= start) continue
        gap(start)
        covered = end
        val text = row.text.trim()
        val rawSyllables = row.syllables.filter { it.text.isNotBlank() && it.startMs in start until end }
        val inIntroSection = !seenBodyLyric && index < 20 && start < 45_000L
        when {
            isCreditLine(text, inIntroSection) -> {
                lastEffect = CaptionEffect.Label
                result += CaptionCue(start, end, text, CaptionKind.Credit, CaptionEffect.Label)
            }
            interludeRegex.matches(text) -> {
                emitBreak(start, end, text)
            }
            else -> {
                seenBodyLyric = true
                val inlineStripped = extractInlineParentheticals(text, rawSyllables, start, end)
                val mainText = inlineStripped.mainText
                val mainSyllables = inlineStripped.mainSyllables
                if (mainText.isNotBlank()) lastBodyLyricText = mainText
                if (inlineStripped.extracted.isNotEmpty()) {
                    backing += inlineStripped.extracted
                }
                val wordSpans = if (songHasTimedWords && row.timed) mergeSyllablesToWords(mainSyllables, end) else emptyList()
                // 优先检测「单个词长音 >= 2.5 秒」的超长音；对无空格无逗号的中文连续句，也支持从原始音节中抓取 >= 2.5s 的拖音词作为锚点。
                val superHeldIdx = wordSpans.indices
                    .filter { idx -> max(wordSpans[idx].durationMs, wordSpans[idx].peakDurationMs) >= ANCHOR_ECHO_MIN_MS }
                    .maxByOrNull { idx -> max(wordSpans[idx].durationMs, wordSpans[idx].peakDurationMs) }
                    ?: -1
                val superCjkSyllable = if (superHeldIdx >= 0 && wordSpans.size == 1 && mainSyllables.size > 1) {
                    mainSyllables.filter { it.durationMs >= ANCHOR_ECHO_MIN_MS }.maxByOrNull { it.durationMs }
                } else null
                val superMatches = if (superHeldIdx >= 0) {
                    val token = cleanAnchorToken(superCjkSyllable?.text ?: wordSpans[superHeldIdx].text)
                    val curMatch = if (superCjkSyllable != null) {
                        findAnchorInLine(mainText, token, wholeWordOnly = false)
                            ?: AnchorMatchLine("", token, "")
                    } else {
                        buildCurrentAnchorLine(wordSpans, superHeldIdx, token, mainText)
                    }
                    collectSongAnchorMatches(ordered, index, curMatch, token, random)
                } else emptyList()

                val origRowIdx = orderedOrigIndices[index]
                val rowRhymes = remapRhymeSpansToMain(row.text, mainText, rhymeMap.spansFor(origRowIdx))

                if (superHeldIdx >= 0 && superMatches.size >= 2) {
                    val heldSpan = wordSpans[superHeldIdx]
                    val accentOnsetMs = superCjkSyllable?.startMs ?: heldSpan.startMs
                    val hasLongPrefix = superCjkSyllable == null && superHeldIdx > 0 && heldSpan.startMs - start >= 420L
                    var echoStartMs = start
                    if (hasLongPrefix) {
                        val splitMs = heldSpan.startMs.coerceIn(start, end)
                        val prefixSpans = wordSpans.subList(0, superHeldIdx)
                        val prefixText = prefixSpans.joinToString("") { it.text }.trim()
                        if (prefixText.isNotBlank() && splitMs > start) {
                            emitCalmLine(start, splitMs, prefixText, prefixSpans, remapRhymeSpansToMain(mainText, prefixText, rowRhymes))
                            echoStartMs = splitMs
                        }
                    }

                    val hasSuffix = superCjkSyllable == null && superHeldIdx < wordSpans.lastIndex
                    val suffixStartMs = if (hasSuffix) {
                        wordSpans[superHeldIdx + 1].startMs.coerceIn(echoStartMs, end)
                    } else end
                    val suffixSpans = if (hasSuffix) wordSpans.subList(superHeldIdx + 1, wordSpans.size) else emptyList()
                    val suffixText = suffixSpans.joinToString("") { it.text }.trim()
                    // 尾音结束后只要句尾还有剩余词，立刻继续播放本句剩余部分。
                    val emitSuffix = hasSuffix && end - suffixStartMs >= 140L && suffixText.isNotBlank()
                    val echoEndMs = if (emitSuffix) suffixStartMs else end
                    val isLongEnd = superHeldIdx == wordSpans.lastIndex
                    lastEffect = CaptionEffect.AnchorEcho
                    if (echoEndMs > echoStartMs) {
                        result += CaptionCue(
                            start = echoStartMs,
                            end = echoEndMs,
                            text = mainText,
                            kind = if (isLongEnd) CaptionKind.LongEnd else CaptionKind.Bridge,
                            effect = CaptionEffect.AnchorEcho,
                            accentMs = accentOnsetMs.coerceIn(echoStartMs, echoEndMs),
                            variant = random.nextInt(3),
                            anchorMatches = superMatches,
                            rhymeSpans = rowRhymes,
                        )
                    }
                    if (emitSuffix) {
                        emitCalmLine(suffixStartMs, end, suffixText, suffixSpans, remapRhymeSpansToMain(mainText, suffixText, rowRhymes))
                    }
                    continue
                }

                val times = wordSpans.map { it.durationMs }.sorted()
                val median = if (times.isEmpty()) 0.0 else {
                    (times[(times.size - 1) / 2] + times[times.size / 2]) / 2.0
                }
                val heldIdx = wordSpans.indexOfLast { w ->
                    val d = max(w.durationMs, w.peakDurationMs)
                    d >= 1100L || (d >= 650L && d >= median * 1.45)
                }

                if (heldIdx >= 0) {
                    // 仅对「重音前一个词 + 重音词」这 1~2 个完整词触发长音/重音特效，
                    // 前后缀保持规整呈现，避免整长句跟着炸裂或散字。
                    val isLongEnd = heldIdx == wordSpans.lastIndex
                    val focusStartIdx = max(0, heldIdx - 1)
                    val heldSpan = wordSpans[heldIdx]

                    var focusStartMs = start
                    if (focusStartIdx > 0) {
                        val splitMs = wordSpans[focusStartIdx].startMs.coerceIn(start, end)
                        val prefixSpans = wordSpans.subList(0, focusStartIdx)
                        val prefixText = prefixSpans.joinToString("") { it.text }.trim()
                        if (splitMs - start >= 260L && prefixText.isNotBlank()) {
                            emitCalmLine(start, splitMs, prefixText, prefixSpans, remapRhymeSpansToMain(mainText, prefixText, rowRhymes))
                            focusStartMs = splitMs
                        }
                    }

                    val hasSuffix = heldIdx < wordSpans.lastIndex
                    val suffixStartMs = if (hasSuffix) {
                        wordSpans[heldIdx + 1].startMs.coerceIn(focusStartMs, end)
                    } else end
                    val suffixSpans = if (hasSuffix) wordSpans.subList(heldIdx + 1, wordSpans.size) else emptyList()
                    val suffixText = suffixSpans.joinToString("") { it.text }.trim()
                    val emitSuffix = hasSuffix && end - suffixStartMs >= 260L && suffixText.isNotBlank()
                    val focusEndMs = if (emitSuffix) suffixStartMs else end

                    val focusEndIdx = if (emitSuffix) heldIdx + 1 else wordSpans.size
                    val focusSpans = wordSpans.subList(focusStartIdx, focusEndIdx)
                    val focusText = focusSpans.joinToString("") { it.text }.trim()
                    val kind = if (isLongEnd) CaptionKind.LongEnd else CaptionKind.Bridge
                    val chosen = pickWeightedEffect(if (isLongEnd) longEndWeighted else bridgeWeighted, random, lastEffect)
                    lastEffect = chosen
                    if (focusEndMs > focusStartMs && focusText.isNotBlank()) {
                        result += CaptionCue(
                            start = focusStartMs,
                            end = focusEndMs,
                            text = focusText,
                            kind = kind,
                            effect = chosen,
                            parts = focusSpans.map { it.text },
                            partStartFracs = spanFractions(focusSpans, focusStartMs, focusEndMs),
                            accentMs = heldSpan.startMs,
                            variant = random.nextInt(4),
                            rhymeSpans = remapRhymeSpansToMain(mainText, focusText, rowRhymes),
                        )
                    }
                    if (emitSuffix) {
                        emitCalmLine(suffixStartMs, end, suffixText, suffixSpans, remapRhymeSpansToMain(mainText, suffixText, rowRhymes))
                    }
                } else if (!songHasTimedWords) {
                    val useRhymeEffect = rowRhymes.isNotEmpty() && lastEffect != CaptionEffect.RhymeCadence && random.nextFloat() < 0.42f
                    val chosen = if (useRhymeEffect) CaptionEffect.RhymeCadence else pickWeightedEffect(untimedWholeLineWeighted, random, lastEffect)
                    lastEffect = chosen
                    result += CaptionCue(
                        start = start,
                        end = end,
                        text = mainText,
                        kind = CaptionKind.Line,
                        effect = chosen,
                        parts = listOf(mainText),
                        partStartFracs = null,
                        accentMs = start,
                        variant = random.nextInt(4),
                        rhymeSpans = rowRhymes,
                    )
                } else {
                    val hasValidSpans = row.timed && wordSpans.size >= 2 &&
                        wordSpans.joinToString("") { it.text }.trim() == mainText
                    val unitCount = if (hasValidSpans) wordSpans.size else tokenizeCaptionUnits(mainText).size
                    val useRhymeEffect = rowRhymes.isNotEmpty() && lastEffect != CaptionEffect.RhymeCadence && random.nextFloat() < 0.34f
                    val chosen = if (useRhymeEffect) {
                        CaptionEffect.RhymeCadence
                    } else when {
                        unitCount <= 1 -> pickWeightedEffect(singleUnitWeighted, random, lastEffect)
                        unitCount == 2 -> pickWeightedEffect(lineTwoUnitWeighted, random, lastEffect)
                        unitCount <= 5 -> pickWeightedEffect(lineThreeToFiveUnitWeighted, random, lastEffect)
                        else -> pickWeightedEffect(lineSixPlusUnitWeighted, random, lastEffect)
                    }
                    lastEffect = chosen
                    val mergedParts = if (hasValidSpans) {
                        wordSpans.map { it.text }
                    } else null
                    val fracs = if (hasValidSpans) {
                        spanFractions(wordSpans, start, end)
                    } else null
                    result += CaptionCue(
                        start = start,
                        end = end,
                        text = mainText,
                        kind = CaptionKind.Line,
                        effect = chosen,
                        parts = mergedParts,
                        partStartFracs = fracs,
                        accentMs = start,
                        variant = random.nextInt(4),
                        rhymeSpans = rowRhymes,
                    )
                }
            }
        }
    }
    if (result.isNotEmpty()) gap(duration)
    return ClaudeCaptionTimeline(result, backing.sortedBy { it.start })
}

internal fun List<CaptionCue>.captionAt(ms: Long): CaptionCue? {
    val found = binarySearchBy(ms) { it.start }
    return getOrNull(if (found >= 0) found else -found - 2)?.takeIf { ms < it.end }
}

private fun remapRhymeSpansToMain(
    rawText: String,
    mainText: String,
    spans: List<RhymeSpan>,
): List<RhymeSpan> {
    if (spans.isEmpty() || mainText.isBlank()) return emptyList()
    if (rawText == mainText) return spans
    val out = ArrayList<RhymeSpan>(spans.size)
    var searchFrom = 0
    for (sp in spans) {
        if (sp.startChar < 0 || sp.endChar > rawText.length || sp.endChar <= sp.startChar) continue
        val phrase = rawText.substring(sp.startChar, sp.endChar)
        val idx = mainText.indexOf(phrase, searchFrom).takeIf { it >= 0 }
            ?: mainText.indexOf(phrase)
        if (idx >= 0) {
            out += sp.copy(startChar = idx, endChar = idx + phrase.length)
            searchFrom = idx + phrase.length
        }
    }
    return out
}
