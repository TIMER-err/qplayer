package dev.t1m3.qplayer.app.player.lyrics

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.LyricRow
import dev.t1m3.qplayer.app.bridge.LyricSyllable
import dev.t1m3.qplayer.app.bridge.LyricVocalChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClaudeCaptionTest {

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun usesSavedOffsetOnTheFirstCaptionFrameAndUpdatesWhilePaused() {
        val playback = mutableLongStateOf(2_000L)
        val offset = mutableIntStateOf(500)
        val row = LyricRow(1_900L, "The test light is on", "", endMs = 2_500L)
        val timeline = planClaudeTimeline(listOf(row), 3_000L, seed = 1, breakLabel = "")
        var shown: String? = null

        val scene = ImageComposeScene(1, 1) {
            val position = rememberCaptionPosition(playback, offset.intValue)
            val caption = timeline.main.captionAt(position.longValue)?.text
            SideEffect { shown = caption }
        }
        try {
            scene.render(1L).close()
            assertNull(shown)

            offset.intValue = -100
            scene.render(2L).close()
            assertEquals(row.text, shown)

            offset.intValue = 500
            scene.render(3L).close()
            assertNull(shown)
        } finally {
            scene.close()
        }
    }

    @Test
    fun detectsExtensiveIntroCreditsAndProducerLinesAsMontageLabel() {
        val rows = listOf(
            LyricRow(0, "Author: Kanye West", "", endMs = 600),
            LyricRow(600, "Producer: Mike Dean", "", endMs = 1200),
            LyricRow(1200, "Executive Producer: Jay-Z", "", endMs = 1800),
            LyricRow(1800, "Produced by Kanye West", "", endMs = 2400),
            LyricRow(2400, "Mixed & Mastered by Manny Marroquin", "", endMs = 3000),
            LyricRow(3000, "Backing Vocals: John Legend", "", endMs = 3600),
            LyricRow(3600, "录音室：Studio A", "", endMs = 4200),
            LyricRow(4200, "母带工程师：张三", "", endMs = 4800),
            LyricRow(4800, "OP/SP：环球音乐", "", endMs = 5400),
            LyricRow(5400, "Cello: Jane Doe", "", endMs = 6000),
            LyricRow(6000, "And this is family business", "", endMs = 8500),
        )
        val cues = planClaudeCaptions(rows, 8500, seed = 1, breakLabel = "间奏")
        for (i in 0..9) {
            assertEquals("Row $i (${rows[i].text}) should be Credit", CaptionKind.Credit, cues[i].kind)
            assertEquals("Row $i (${rows[i].text}) should use Label montage", CaptionEffect.Label, cues[i].effect)
        }
        assertEquals(CaptionKind.Line, cues[10].kind)
        assertNotEquals(CaptionEffect.Label, cues[10].effect)
    }

    @Test
    fun neverSplitsEnglishWordsAcrossGroupsOrSyllables() {
        val units = tokenizeCaptionUnits("And this is Kanye West's business.")
        assertEquals(
            listOf("And ", "this ", "is ", "Kanye ", "West's ", "business."),
            units,
        )
        // 即使只有两个英文单词，Heavy/Center/Map 也绝不能劈开 Kanye
        val shortCue = CaptionCue(0, 2000, "Kanye West", CaptionKind.Line, CaptionEffect.Heavy)
        val groups = captionGroupsFor(shortCue)!!
        assertEquals(listOf("Kanye ", "West"), groups)
        assertFalse(groups.any { it.trim().equals("Kan", ignoreCase = true) || it.trim().equals("ye", ignoreCase = true) })

        // 当句子词数 >= 3 时，Center / Heavy 每组都应包含 >= 3 个完整词，不再单蹦孤零零单个词
        val fourWordCue = CaptionCue(0, 2500, "And this is family", CaptionKind.Line, CaptionEffect.Center)
        assertEquals(listOf("And this is family"), captionGroupsFor(fourWordCue))
        val sixWordCue = CaptionCue(0, 2500, "All of the lights are bright", CaptionKind.Line, CaptionEffect.Heavy)
        val sixGroups = captionGroupsFor(sixWordCue)!!
        assertEquals(2, sixGroups.size)
        assertTrue(sixGroups.all { tokenizeCaptionUnits(it).size >= 3 })

        // 逐音节歌词把 "Kan" + "ye" 拆开时，规划阶段必须先合并为完整单词
        val row = LyricRow(
            startMs = 0,
            text = "All of Kanye tonight",
            translation = "",
            endMs = 3000,
            timed = true,
            syllables = listOf(
                LyricSyllable("All ", 0, 300),
                LyricSyllable("of ", 300, 300),
                LyricSyllable("Kan", 600, 300),
                LyricSyllable("ye ", 900, 350),
                LyricSyllable("tonight", 1250, 1400),
            ),
        )
        val cues = planClaudeCaptions(listOf(row), 3000, seed = 7, breakLabel = "间奏")
        assertTrue(cues.none { it.text.contains("Kan ") || it.text == "Kan" || it.text == "ye" })
        // 长音在最后一个词 tonight，应仅对「重音前词 Kanye + 重音词 tonight」触发句末长音特效
        val longEnd = cues.first { it.kind == CaptionKind.LongEnd }
        assertEquals("Kanye tonight", longEnd.text)
        assertTrue(longEnd.effect in longEndEffects)
        val prefix = cues.first { it.kind == CaptionKind.Line }
        assertEquals("All of", prefix.text)
    }

    @Test
    fun assignsExactRandomPoolsPerLyricRoleAndKeepsSeekDeterministic() {
        val rows = listOf(
            LyricRow(0, "作词：林川", "", endMs = 1000),
            // 4200 ms gap -> interlude break (前一句为演职员而非正式歌词，preBreakText 应为空)
            LyricRow(5200, "All of the lights are shining bright", "", endMs = 7500),
            // held syllable in the middle (with space boundaries) -> bridge
            LyricRow(
                startMs = 7500,
                text = "沿着 铁轨 向前",
                translation = "",
                endMs = 10200,
                timed = true,
                syllables = listOf(
                    LyricSyllable("沿着 ", 7500, 350),
                    LyricSyllable("铁轨 ", 7850, 1400),
                    LyricSyllable("向前", 9250, 600),
                ),
            ),
            // 4200 ms interlude after body lyric -> preBreakText 应为间奏前一句
            // held syllable at the end -> longEnd
            LyricRow(
                startMs = 14400,
                text = "Hold on",
                translation = "",
                endMs = 16200,
                timed = true,
                syllables = listOf(
                    LyricSyllable("Hold ", 14400, 300),
                    LyricSyllable("on", 14700, 1200),
                ),
            ),
        )

        val seenBreaks = mutableSetOf<CaptionEffect>()
        val seenLines = mutableSetOf<CaptionEffect>()
        val seenBridges = mutableSetOf<CaptionEffect>()
        val seenLongEnds = mutableSetOf<CaptionEffect>()

        repeat(240) { seed ->
            val cues = planClaudeCaptions(rows, 16200, seed, "间奏")
            assertEquals(CaptionKind.Credit, cues[0].kind)
            assertEquals(CaptionEffect.Label, cues[0].effect)

            val breakCue = cues.captionAt(2300)!!
            assertEquals("间奏", breakCue.text)
            assertEquals(CaptionKind.Break, breakCue.kind)
            assertEquals(CaptionEffect.Dots, breakCue.effect)
            assertNull(breakCue.preBreakText)
            seenBreaks += breakCue.effect

            val midBreakCue = cues.captionAt(12000)!!
            assertEquals(CaptionKind.Break, midBreakCue.kind)
            assertEquals(CaptionEffect.Dots, midBreakCue.effect)
            assertEquals("沿着 铁轨 向前", midBreakCue.preBreakText)

            val lineCue = cues.captionAt(6000)!!
            assertEquals("All of the lights are shining bright", lineCue.text)
            assertEquals(CaptionKind.Line, lineCue.kind)
            assertTrue(lineCue.effect in lineSegmentedEffects)
            seenLines += lineCue.effect

            val bridgeCue = cues.captionAt(8000)!!
            assertEquals(CaptionKind.Bridge, bridgeCue.kind)
            assertEquals("沿着 铁轨", bridgeCue.text)
            assertEquals(7850L, bridgeCue.accentMs)
            assertTrue(bridgeCue.effect in bridgeEffects)
            seenBridges += bridgeCue.effect

            val longEndCue = cues.captionAt(15000)!!
            assertEquals(CaptionKind.LongEnd, longEndCue.kind)
            assertEquals("Hold on", longEndCue.text)
            assertEquals(14700L, longEndCue.accentMs)
            assertTrue(longEndCue.effect in longEndEffects)
            seenLongEnds += longEndCue.effect

            assertEquals(cues, planClaudeCaptions(rows, 16200, seed, "间奏"))
            assertNull(cues.captionAt(16200))
        }

        assertEquals(breakEffects.toSet(), seenBreaks)
        assertEquals(lineSegmentedEffects.toSet(), seenLines)
        assertEquals(bridgeEffects.toSet(), seenBridges)
        assertEquals(longEndEffects.toSet(), seenLongEnds)
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun allThirteenEffectsRenderSmoothlyAcrossThemesAndRewindDeterministically() {
        val sampleText = mapOf(
            CaptionEffect.Label to "作词：林川",
            CaptionEffect.Step to "沿着铁轨向前",
            CaptionEffect.Jitter to "很远",
            CaptionEffect.Dots to "还有回声",
            CaptionEffect.Grow to "回响",
            CaptionEffect.Relay to "穿过雾里的灯",
            CaptionEffect.Punch to "向海",
            CaptionEffect.Gather to "慢慢散开",
            CaptionEffect.Resolve to "雨停在站台。",
            CaptionEffect.Couplet to "末班车走了，我还听得见海。",
            CaptionEffect.Center to "风从北边来",
            CaptionEffect.Heavy to "一班车擦肩而过",
            CaptionEffect.Map to "让灯火落在水面",
            CaptionEffect.WordBuild to "And this is family business",
            CaptionEffect.AnchorEcho to "I love you",
            CaptionEffect.HollowSketch to "在摇晃的墨迹里",
            CaptionEffect.WetBleed to "落笔太重",
            CaptionEffect.RisoTremor to "心跳失焦",
            CaptionEffect.DryBrush to "斑驳的飞白",
            CaptionEffect.InkCrumble to "晚风吹散墨点",
            CaptionEffect.DancingGlyphs to "手摆活字",
            CaptionEffect.NibCrosshatch to "钢笔排线草图",
            CaptionEffect.RhymeCadence to "His palms are sweaty, knees weak",
        )
        for (effect in CaptionEffect.entries) {
            val time = mutableLongStateOf(0L)
            val kind = when (effect) {
                CaptionEffect.Label -> CaptionKind.Credit
                CaptionEffect.Step, CaptionEffect.Jitter, CaptionEffect.Dots -> CaptionKind.Bridge
                CaptionEffect.Punch, CaptionEffect.Gather, CaptionEffect.Grow -> CaptionKind.LongEnd
                else -> CaptionKind.Line
            }
            val cue = CaptionCue(
                start = 0,
                end = 3600,
                text = sampleText.getValue(effect),
                kind = kind,
                effect = effect,
                anchorMatches = if (effect == CaptionEffect.AnchorEcho) {
                    listOf(
                        AnchorMatchLine("I ", "love", " you"),
                        AnchorMatchLine("he x ", "love", " xxxxxxxx"),
                        AnchorMatchLine("xxxx", "love", " xxxxxx"),
                    )
                } else null,
                rhymeSpans = if (effect == CaptionEffect.RhymeCadence || effect == CaptionEffect.Couplet ||
                    effect == CaptionEffect.DryBrush || effect == CaptionEffect.WordBuild
                ) {
                    val sample = sampleText.getValue(effect)
                    val s = (sample.length - 3).coerceAtLeast(0)
                    listOf(RhymeSpan(s, sample.length, groupId = 0, strength = 0.95f))
                } else emptyList(),
            )
            val theme = if (effect == CaptionEffect.Resolve) ClaudePaperTheme.Parchment else ClaudePaperTheme.Green
            val scene = ImageComposeScene(width = 640, height = 360) {
                CaptionFrame(cue, time, Modifier.fillMaxSize(), theme)
            }
            try {
                fun frameHash(ms: Long): Int {
                    time.longValue = ms
                    return scene.render().use { it.encodeToData()!!.use { data -> data.bytes.contentHashCode() } }
                }
                val startHash = frameHash(0)
                val midHash = frameHash(1500)
                val lateHash = frameHash(2400)
                assertTrue(
                    "Effect ${effect.name} should animate across timeline",
                    startHash != midHash || midHash != lateHash || startHash != lateHash,
                )
                assertEquals("Effect ${effect.name} should rewind deterministically", startHash, frameHash(0))
                assertEquals("Effect ${effect.name} should reproduce mid frame", midHash, frameHash(1500))
                if (effect == CaptionEffect.Gather || effect == CaptionEffect.Resolve ||
                    effect == CaptionEffect.AnchorEcho
                ) {
                    // 高帧率平滑插值：细微步进之间应当产生平滑过渡帧，而非长时间静止
                    assertNotEquals("${effect.name} should interpolate smoothly", frameHash(400), frameHash(460))
                }
            } finally {
                scene.close()
            }
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun claudeStartupSplashRevealsEmojisAndOpensApertureAtLetterE() {
        assertEquals(24.dp, claudeStartupBlurDp(0f))
        assertEquals(24.dp, claudeStartupBlurDp(CLAUDE_STARTUP_PHASE1_FRAC))
        assertTrue(claudeStartupBlurDp(0.80f) < 24.dp)
        assertEquals(0.dp, claudeStartupBlurDp(1f))

        ClaudeStartupGlyphPainter().use { painter ->
            val fontSize = painter.fontSizeFor(1280f, 720f)
            val eX = painter.eCenterX(1280f, fontSize)
            val eY = painter.eCenterY(720f, fontSize)
            val eW = painter.eWidth(fontSize)
            val eH = painter.eHeight(fontSize)
            // 'e' 是 QPlayer 的第 6 个字符，必然位于中线右侧
            assertTrue("Letter 'e' center should sit right of screen midpoint", eX > 640f)
            val closed = computeSplashAperture(1280f, 720f, 0.30f, eX, eY, eW, eH, dark = false)
            val opening = computeSplashAperture(1280f, 720f, 0.78f, eX, eY, eW, eH, dark = false)
            val opened = computeSplashAperture(1280f, 720f, 0.94f, eX, eY, eW, eH, dark = false)
            assertEquals(0f, closed.open, 1e-4f)
            assertTrue(opening.open in 0.1f..0.95f)
            assertTrue(opening.zoom > 1.5f)
            assertTrue("Aperture must cover full viewport width before completion", opened.left < 0f && opened.right > 1280f)
            assertTrue("Aperture must cover full viewport height before completion", opened.top < 0f && opened.bottom > 720f)
            assertEquals("Aperture corners must flatten to zero before completion", 0f, opened.cornerRadius, 1e-3f)
        }

        val progress = mutableFloatStateOf(0.05f)
        val scene = ImageComposeScene(width = 640, height = 360) {
            ClaudeStartupOverlay(progress = progress.floatValue, dark = false, onSkip = {})
        }
        try {
            fun hashAt(p: Float): Int {
                progress.floatValue = p
                return scene.render().use { it.encodeToData()!!.use { d -> d.bytes.contentHashCode() } }
            }
            val hEmoji = hashAt(0.22f)
            val hSettled = hashAt(0.58f)
            val hOpening = hashAt(0.78f)
            val hDone = hashAt(0.99f)
            assertNotEquals("Emoji reveal should differ from settled QPlayer", hEmoji, hSettled)
            assertNotEquals("Aperture opening should differ from settled QPlayer", hSettled, hOpening)
            assertNotEquals("Opening should progress toward clear viewport", hOpening, hDone)
        } finally {
            scene.close()
        }
    }

    @Test
    fun triggersAnchorEchoMontageForThreeSecondHeldWordAndContinuesSentence() {
        val rows = listOf(
            LyricRow(
                startMs = 0,
                text = "I love you tonight",
                translation = "",
                endMs = 4500,
                timed = true,
                syllables = listOf(
                    LyricSyllable("I ", 0, 300),
                    LyricSyllable("lo", 300, 1000),
                    LyricSyllable("ve ", 1300, 1600), // 合并后 "love " 持续 2600 ms >= 2500 ms
                    LyricSyllable("you ", 2900, 800),
                    LyricSyllable("tonight", 3700, 800),
                ),
            ),
            LyricRow(5000, "He x love xxxxxxxx", "", endMs = 7000),
            LyricRow(7000, "xxxxlove xxxxxx", "", endMs = 9000),
            LyricRow(9000, "Nothing matches here", "", endMs = 11000),
        )
        val cues = planClaudeCaptions(rows, 11000, seed = 42, breakLabel = "间奏")
        val echoCue = cues.first { it.effect == CaptionEffect.AnchorEcho }
        assertEquals(0L, echoCue.start)
        assertEquals(300L, echoCue.accentMs)
        assertEquals(2900L, echoCue.end)
        val matches = echoCue.anchorMatches!!
        assertEquals(3, matches.size)
        assertEquals(AnchorMatchLine("I ", "love", " you tonight"), matches[0])
        assertTrue(matches.any { it.prefix == "He x " && it.anchor == "love" && it.suffix == " xxxxxxxx" })
        assertTrue(matches.any { it.prefix == "xxxx" && it.anchor == "love" && it.suffix == " xxxxxx" })

        // 尾音结束后（2900..4500ms）应立刻继续播放本句剩余部分 "you tonight"
        val continuation = cues.captionAt(3100)!!
        assertEquals("you tonight", continuation.text)
        assertEquals(CaptionKind.Line, continuation.kind)
        assertNotEquals(CaptionEffect.AnchorEcho, continuation.effect)

        // 若全曲没有其他包含该词的句子，应自动回退为常规长音特效而非空蒙太奇
        val soloRows = listOf(
            LyricRow(
                startMs = 0,
                text = "Forevermore tonight",
                translation = "",
                endMs = 4500,
                timed = true,
                syllables = listOf(
                    LyricSyllable("Forevermore ", 0, 3400),
                    LyricSyllable("tonight", 3400, 1100),
                ),
            ),
            LyricRow(5000, "Walking down the avenue", "", endMs = 7000),
        )
        val soloCues = planClaudeCaptions(soloRows, 7000, seed = 11, breakLabel = "间奏")
        assertTrue(soloCues.none { it.effect == CaptionEffect.AnchorEcho })
    }

    @Test
    fun routesBackingAndParentheticalPhrasesToUpperRightTrackWithoutSplittingBrackets() {
        // 1) 并行和音轨 (BACKGROUND) 不得打断主句，而是浮现在右上角并行轨
        val rows = listOf(
            LyricRow(
                startMs = 0,
                text = "'Cause all I need is a beauty and a beat",
                translation = "",
                endMs = 4200,
                channel = LyricVocalChannel.MAIN,
            ),
            LyricRow(
                startMs = 2000,
                text = "(All I need is love)",
                translation = "",
                endMs = 4200,
                channel = LyricVocalChannel.BACKGROUND,
            ),
            // 2) 主句内联括号短句自动抽离至右上角，不拆到下一句
            LyricRow(
                startMs = 4200,
                text = "Who can make my life complete (yeah, yeah)",
                translation = "",
                endMs = 7500,
                channel = LyricVocalChannel.MAIN,
            ),
        )
        val timeline = planClaudeTimeline(rows, 7500, seed = 9, breakLabel = "间奏")
        assertEquals(2, timeline.main.size)
        assertEquals("'Cause all I need is a beauty and a beat", timeline.main[0].text)
        assertEquals(4200L, timeline.main[0].end)
        assertEquals("Who can make my life complete", timeline.main[1].text)

        assertEquals(2, timeline.backing.size)
        assertEquals("(All I need is love)", timeline.backing[0].text)
        assertEquals(1, timeline.backingAt(2600).size)
        assertEquals("(yeah, yeah)", timeline.backing[1].text)

        // 3) tokenizeCaptionUnits 绝不从括号中间拆断短句，且无空格无逗号绝不切割句子
        assertEquals(listOf("(All I need is love)"), tokenizeCaptionUnits("(All I need is love)"))
        assertEquals(listOf("沿着铁轨向前"), tokenizeCaptionUnits("沿着铁轨向前"))
        assertEquals(listOf("末班车走了，", "我还听得见海。"), tokenizeCaptionUnits("末班车走了，我还听得见海。"))
    }
}
