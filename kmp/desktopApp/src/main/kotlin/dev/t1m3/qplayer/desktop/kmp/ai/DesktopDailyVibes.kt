package dev.t1m3.qplayer.desktop.kmp.ai

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.t1m3.qplayer.ai.AiEndpoint
import dev.t1m3.qplayer.ai.DailyVibeCuration
import dev.t1m3.qplayer.ai.TimeVibePeriod
import dev.t1m3.qplayer.app.ControllerBridge
import dev.t1m3.qplayer.app.components.*
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.dialogs.DialogTextField
import dev.t1m3.qplayer.app.dialogs.MiuixDialog
import dev.t1m3.qplayer.netease.dto.NeteaseSong
import kotlinx.coroutines.*
import kotlinx.coroutines.future.await
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class DesktopDailyVibeState(
    val configured: Boolean = false,
    val day: String = "",
    val periodKey: String = "",
    val periodLabel: String = "",
    val dailyPlaylists: Map<Int, DailyVibeCuration.Playlist> = emptyMap(),
    val timedPlaylist: DailyVibeCuration.Playlist? = null,
    val loadingSlot: Int? = null,
    val statusText: String = "",
    val errorText: String = "",
) {
    fun playlistFor(slot: Int): DailyVibeCuration.Playlist? =
        if (slot == 3) timedPlaylist else dailyPlaylists[slot]
}

/**
 * 桌面端首页每日 AI 歌单管理器（参考 md3e 分支 `Md3eDailyVibes`）：
 * 只要配置了 AI，即在首页自动恢复/生成今天的 3 组每日歌单（slot 0..2）与当前时段歌单（slot 3），
 * 并支持对任意单个槽位按用户自定义提示词修订重生成。
 */
internal class DesktopDailyVibeManager(
    private val service: DesktopMusicAi,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeJob: Job? = null
    private var lastAutoIdentity: String = ""

    var state by mutableStateOf(DesktopDailyVibeState())
        private set

    fun ensureForToday(configRevision: Int, ownerId: String, forceManual: Boolean = false) {
        val today = LocalDate.now().toString()
        val period = TimeVibePeriod.at(LocalDateTime.now())
        val identity = "$configRevision|$ownerId|$today|${period.key}"
        if (!forceManual && identity == lastAutoIdentity && state.errorText.isBlank()) return
        if (activeJob?.isActive == true) return

        activeJob = scope.launch {
            val cfg = withContext(Dispatchers.IO) { AiConfigStore.read() }
            if (!cfg.configured) {
                lastAutoIdentity = identity
                state = DesktopDailyVibeState(configured = false)
                return@launch
            }
            val (dailyCat, timedCat) = service.loadCachedHomeCatalogs(ownerId)
            val dailyMap = dailyCat.playlists.associateBy { it.slot }.toMutableMap()
            var timed = timedCat.playlists.firstOrNull { it.slot == 3 }
            state = DesktopDailyVibeState(
                configured = true,
                day = today,
                periodKey = period.key,
                periodLabel = period.name,
                dailyPlaylists = dailyMap.toMap(),
                timedPlaylist = timed,
                loadingSlot = null,
                statusText = "",
                errorText = "",
            )
            lastAutoIdentity = identity

            val missingSlots = buildList {
                for (s in 0..2) if (!dailyMap.containsKey(s)) add(s)
                if (timed == null) add(3)
            }
            if (missingSlots.isEmpty()) return@launch

            for (slot in missingSlots) {
                ensureActive()
                val label = if (slot == 3) "当前时段歌单（${period.name}）" else "今日第 ${slot + 1}/3 组歌单"
                state = state.copy(loadingSlot = slot, statusText = "正在自动生成$label…", errorText = "")
                try {
                    val generated = service.generateOrReviseHomeSlot(
                        c = cfg,
                        slot = slot,
                        fresh = false,
                        progress = { matched, total ->
                            scope.launch {
                                state = state.copy(statusText = "正在匹配$label（$matched/$total 首）…")
                            }
                        },
                    )
                    if (slot == 3) timed = generated else dailyMap[slot] = generated
                    state = state.copy(
                        dailyPlaylists = dailyMap.toMap(),
                        timedPlaylist = timed,
                        statusText = "",
                    )
                } catch (c: CancellationException) {
                    throw c
                } catch (e: Exception) {
                    val err = describeAiError(e, cfg)
                    state = state.copy(errorText = "$label 生成失败：$err", statusText = "")
                    if (AiEndpoint.isConnectionFailure(e)) break
                }
            }
            state = state.copy(loadingSlot = null, statusText = "")
        }
    }

    fun regenerateSlot(slot: Int, customPrompt: String = "") {
        if (activeJob?.isActive == true) return
        activeJob = scope.launch {
            val cfg = withContext(Dispatchers.IO) { AiConfigStore.read() }
            if (!cfg.configured) return@launch
            val period = TimeVibePeriod.at(LocalDateTime.now())
            val label = if (slot == 3) "时段歌单" else "今日第 ${slot + 1} 组歌单"
            val action = if (customPrompt.isNotBlank()) "按新提示词修订" else "重新生成"
            state = state.copy(loadingSlot = slot, statusText = "正在$action$label…", errorText = "")
            try {
                val updated = service.generateOrReviseHomeSlot(
                    c = cfg,
                    slot = slot,
                    fresh = customPrompt.isBlank(),
                    revisePrompt = customPrompt.trim(),
                    progress = { matched, total ->
                        scope.launch {
                            state = state.copy(statusText = "$action$label：已匹配 $matched/$total 首…")
                        }
                    },
                )
                state = if (slot == 3) {
                    state.copy(
                        timedPlaylist = updated,
                        periodKey = period.key,
                        periodLabel = period.name,
                        loadingSlot = null,
                        statusText = "",
                        errorText = "",
                    )
                } else {
                    state.copy(
                        dailyPlaylists = state.dailyPlaylists + (slot to updated),
                        loadingSlot = null,
                        statusText = "",
                        errorText = "",
                    )
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                state = state.copy(
                    loadingSlot = null,
                    statusText = "",
                    errorText = "$label $action 失败：${describeAiError(e, cfg)}",
                )
            }
        }
    }

    fun regenerateAll() {
        if (activeJob?.isActive == true) return
        activeJob = scope.launch {
            val cfg = withContext(Dispatchers.IO) { AiConfigStore.read() }
            if (!cfg.configured) return@launch
            val period = TimeVibePeriod.at(LocalDateTime.now())
            val dailyMap = state.dailyPlaylists.toMutableMap()
            var timed = state.timedPlaylist
            for (slot in 0..3) {
                ensureActive()
                val label = if (slot == 3) "时段歌单（${period.name}）" else "今日第 ${slot + 1}/3 组歌单"
                state = state.copy(loadingSlot = slot, statusText = "正在重新生成$label…", errorText = "")
                try {
                    val generated = service.generateOrReviseHomeSlot(
                        c = cfg,
                        slot = slot,
                        fresh = true,
                        progress = { matched, total ->
                            scope.launch {
                                state = state.copy(statusText = "正在匹配$label（$matched/$total 首）…")
                            }
                        },
                    )
                    if (slot == 3) timed = generated else dailyMap[slot] = generated
                    state = state.copy(dailyPlaylists = dailyMap.toMap(), timedPlaylist = timed)
                } catch (c: CancellationException) {
                    throw c
                } catch (e: Exception) {
                    state = state.copy(errorText = "$label 重新生成失败：${describeAiError(e, cfg)}")
                    if (AiEndpoint.isConnectionFailure(e)) break
                }
            }
            state = state.copy(loadingSlot = null, statusText = "")
        }
    }

    fun dispose() {
        scope.cancel()
    }
}

internal fun describeAiError(error: Exception, cfg: AiConfig): String {
    AiEndpoint.connectionFailureMessage(error).takeIf { it.isNotBlank() }?.let { return it }
    var detail = error.cause?.localizedMessage ?: error.localizedMessage.orEmpty()
    for (secret in listOf(cfg.key, cfg.searchKey).filter(String::isNotBlank)) {
        detail = detail.replace(secret, "•••")
    }
    return detail.take(220).ifBlank { "请求失败，请检查 AI 连接与网络" }
}

/**
 * 首页每日三组 AI 歌单 + 当前时段歌单货架：
 * - 已配置 AI 时自动渲染并后台补齐缺失槽位；
 * - 单击卡片打开预览/播放，点击播放按钮直接切入播放界面；
 * - 右键卡片可编辑修改 AI 提示词并重生成该歌单、立即播放、重新生成或保存为歌单。
 */
@Composable
internal fun HomeAiDailyShelf(
    bridge: ControllerBridge,
    session: DjSession,
    horizontalPad: Dp,
    onOpenChat: () -> Unit,
) {
    val accounts by bridge.account.state.collectAsState()
    val ownerId = remember(accounts.userName, accounts.sourceAccounts) { session.service.owner().toString() }
    val manager = session.dailyVibes
    val state = manager.state
    val scope = rememberCoroutineScope()

    LaunchedEffect(session.configRevision, ownerId) {
        while (true) {
            manager.ensureForToday(session.configRevision, ownerId)
            delay(60_000L)
        }
    }

    if (!state.configured) return

    var previewSlot by remember { mutableStateOf<Int?>(null) }
    var editPromptSlot by remember { mutableStateOf<Int?>(null) }
    var editPromptText by remember { mutableStateOf("") }
    var actionNotice by remember { mutableStateOf("") }
    var playingSlot by remember { mutableStateOf<Int?>(null) }

    fun playPlaylist(slot: Int, songs: List<NeteaseSong>, startIndex: Int = 0) {
        if (songs.isEmpty() || playingSlot != null) return
        playingSlot = slot
        scope.launch {
            try {
                val tracks = session.service.resolvePlayableTracks(songs)
                if (tracks.isNotEmpty()) {
                    bridge.playDj(tracks, startIndex.coerceIn(0, tracks.lastIndex))
                    bridge.lyrics.setLyricsOpen(true)
                } else {
                    actionNotice = "未能匹配到可播放歌曲，请稍后重试"
                }
            } finally {
                playingSlot = null
            }
        }
    }

    fun savePlaylist(playlist: DailyVibeCuration.Playlist) {
        scope.launch {
            try {
                val tracks = session.service.resolvePlayableTracks(playlist.songs)
                if (tracks.isNotEmpty() && bridge.saveDj(playlist.name, tracks).await()) {
                    actionNotice = "已保存歌单「${playlist.name}」"
                } else {
                    actionNotice = "保存歌单失败，请检查登录状态"
                }
            } catch (_: Exception) {
                actionNotice = "保存歌单失败"
            }
        }
    }

    val colors = Ui.colors
    val settings by bridge.settings.state.collectAsState()
    val isClaude = settings.int("desktopInterfaceMode") == 2
    val formattedDate = remember(state.day) {
        runCatching {
            LocalDate.parse(state.day).format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH))
        }.getOrElse { LocalDate.now().format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)) }
    }
    var claudePage by remember { mutableIntStateOf(0) }
    var openPopoverSlot by remember { mutableStateOf<Int?>(null) }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = horizontalPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicText("✦", style = uiText(16.sp, bold = true, color = colors.brandAccent))
            BasicText(
                "今日 AI 歌单",
                Modifier.weight(1f),
                style = uiText(Ui.textTitle2, bold = true, color = colors.textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (state.statusText.isNotBlank()) {
                BasicText(
                    state.statusText,
                    style = uiText(Ui.textCaption, color = colors.brandAccent),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            GlyphIconButton(
                icon = "refresh",
                onClick = { manager.regenerateAll() },
                enabled = state.loadingSlot == null,
                width = 34.dp,
                height = 34.dp,
                iconSize = 19.dp,
            )
        }

        if (state.errorText.isNotBlank()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = horizontalPad)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceSunken)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BasicText(
                    state.errorText,
                    Modifier.weight(1f),
                    style = uiText(Ui.textCaption, color = colors.danger),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                MiuixButton(
                    text = "重试",
                    onClick = { manager.ensureForToday(session.configRevision, ownerId, forceManual = true) },
                    type = ButtonType.Text,
                    enabled = state.loadingSlot == null,
                )
            }
        }
        if (actionNotice.isNotBlank()) {
            BasicText(
                actionNotice,
                Modifier.padding(horizontal = horizontalPad),
                style = uiText(Ui.textCaption, color = colors.hint),
            )
        }

        val slots = listOf(0, 1, 2, 3)
        if (isClaude) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = horizontalPad)) {
                val cols = when {
                    maxWidth >= 1040.dp -> 4
                    maxWidth >= 740.dp -> 3
                    maxWidth >= 480.dp -> 2
                    else -> 1
                }
                val totalPages = ((slots.size + cols - 1) / cols).coerceAtLeast(1)
                val safePage = claudePage.coerceIn(0, totalPages - 1)
                val visibleSlots = slots.drop(safePage * cols).take(cols)

                Box(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        visibleSlots.forEach { slot ->
                            val playlist = state.playlistFor(slot)
                            val isTimed = slot == 3
                            val category = if (isTimed) state.periodLabel.ifBlank { "时段推荐" } else "今日 AI 歌单"
                            val loading = state.loadingSlot == slot
                            val playing = playingSlot == slot
                            AnthropicAiElementCard(
                                slot = slot,
                                category = category,
                                dateLabel = formattedDate,
                                isTimed = isTimed,
                                playlist = playlist,
                                loading = loading || playing,
                                popoverOpen = openPopoverSlot == slot,
                                onOpenPopover = { openPopoverSlot = slot },
                                onClosePopover = { if (openPopoverSlot == slot) openPopoverSlot = null },
                                onClick = {
                                    if (playlist != null) previewSlot = slot
                                    else if (state.loadingSlot == null) manager.regenerateSlot(slot)
                                },
                                onPlayNow = {
                                    if (playlist != null) playPlaylist(slot, playlist.songs, 0)
                                },
                                onEditPrompt = {
                                    editPromptText = ""
                                    editPromptSlot = slot
                                },
                                onRegenerate = { manager.regenerateSlot(slot) },
                                onSave = { if (playlist != null) savePlaylist(playlist) },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        }
                        repeat((cols - visibleSlots.size).coerceAtLeast(0)) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                    if (totalPages > 1 && safePage > 0) {
                        AnthropicRowEdgeArrow(
                            direction = -1,
                            onClick = { claudePage = (safePage - 1).coerceAtLeast(0) },
                            modifier = Modifier.align(Alignment.CenterStart).padding(start = 6.dp),
                        )
                    }
                    if (totalPages > 1 && safePage < totalPages - 1) {
                        AnthropicRowEdgeArrow(
                            direction = 1,
                            onClick = { claudePage = (safePage + 1).coerceAtMost(totalPages - 1) },
                            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 6.dp),
                        )
                    }
                }
            }
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = horizontalPad),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(slots, key = { it }) { slot ->
                    val playlist = state.playlistFor(slot)
                    val isTimed = slot == 3
                    val badge = if (isTimed) state.periodLabel.ifBlank { "时段 · 10 首" } else "今日 ${slot + 1}/3"
                    val loading = state.loadingSlot == slot
                    val playing = playingSlot == slot
                    HomeAiVibeCard(
                        slot = slot,
                        badge = badge,
                        isTimed = isTimed,
                        playlist = playlist,
                        loading = loading || playing,
                        onClick = {
                            if (playlist != null) previewSlot = slot
                            else if (state.loadingSlot == null) manager.regenerateSlot(slot)
                        },
                        onPlayNow = {
                            if (playlist != null) playPlaylist(slot, playlist.songs, 0)
                        },
                        onEditPrompt = {
                            editPromptText = ""
                            editPromptSlot = slot
                        },
                        onRegenerate = { manager.regenerateSlot(slot) },
                        onSave = { if (playlist != null) savePlaylist(playlist) },
                    )
                }
            }
        }
    }

    // 歌单详情预览弹窗
    previewSlot?.let { slot ->
        val playlist = state.playlistFor(slot)
        if (playlist != null) {
            MiuixDialog(
                show = true,
                onDismissRequest = { previewSlot = null },
                title = playlist.name.ifBlank { if (slot == 3) "时段歌单" else "今日 AI 歌单 ${slot + 1}" },
                showAcceptButton = false,
                rejectText = bridge.text("common.close"),
                onReject = { previewSlot = null },
            ) {
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (playlist.summary.isNotBlank()) {
                        BasicText(playlist.summary, style = uiText(Ui.textCallout, color = colors.textSecondary))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MiuixButton(
                            text = bridge.text("list.playAll"),
                            onClick = {
                                previewSlot = null
                                playPlaylist(slot, playlist.songs, 0)
                            },
                            icon = "play_arrow",
                            cornerRadius = Ui.radiusFull,
                        )
                        MiuixButton(
                            text = "修改提示词",
                            onClick = {
                                previewSlot = null
                                editPromptText = ""
                                editPromptSlot = slot
                            },
                            icon = "edit",
                            type = ButtonType.Outlined,
                            cornerRadius = Ui.radiusFull,
                            enabled = state.loadingSlot == null,
                        )
                        MiuixButton(
                            text = "收藏歌单",
                            onClick = { savePlaylist(playlist) },
                            icon = "bookmark_border",
                            type = ButtonType.Outlined,
                            cornerRadius = Ui.radiusFull,
                        )
                    }
                    playlist.songs.forEachIndexed { idx, song ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    previewSlot = null
                                    playPlaylist(slot, playlist.songs, idx)
                                }
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            BasicText(
                                "${idx + 1}. ${song.name.orEmpty()} · ${song.artist.orEmpty()}",
                                style = uiText(Ui.textBody, bold = true, color = colors.textPrimary),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!song.recommendReason.isNullOrBlank()) {
                                BasicText(
                                    song.recommendReason,
                                    style = uiText(Ui.textCaption, color = colors.textSecondary),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // 右键「修改 AI 提示词」弹窗（支持 Ctrl+C / Ctrl+V 与粘贴按钮）
    editPromptSlot?.let { slot ->
        val current = state.playlistFor(slot)
        MiuixDialog(
            show = true,
            onDismissRequest = { editPromptSlot = null },
            title = if (slot == 3) "修改时段歌单提示词" else "修改今日第 ${slot + 1} 组提示词",
            showAcceptButton = false,
            rejectText = bridge.text("common.cancel"),
            onReject = { editPromptSlot = null },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (current != null) {
                    BasicText(
                        "当前歌单：${current.name}（${current.songs.size} 首）",
                        style = uiText(Ui.textCaption, color = colors.textSecondary),
                    )
                }
                DialogTextField(
                    value = editPromptText,
                    onValueChange = { editPromptText = it },
                    label = "输入修改要求，例如：换成深夜 R&B 氛围，多加一点 The Weeknd",
                    allowPasteButton = true,
                    onAccepted = {
                        val req = editPromptText.trim()
                        if (req.isNotBlank() && state.loadingSlot == null) {
                            editPromptSlot = null
                            manager.regenerateSlot(slot, customPrompt = req)
                        }
                    },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    MiuixButton(
                        text = "按提示重新生成",
                        onClick = {
                            val req = editPromptText.trim()
                            editPromptSlot = null
                            if (req.isNotBlank()) manager.regenerateSlot(slot, customPrompt = req)
                        },
                        enabled = editPromptText.isNotBlank() && state.loadingSlot == null,
                        cornerRadius = Ui.radiusFull,
                    )
                }
            }
        }
    }
}

/** 将 AI 歌单简介精简为单行短句（最多 22 字），避免出现长段落有声书观感。 */
private fun conciseVibeTagline(summary: String, fallback: String): String {
    val cleaned = summary.trim().replace(Regex("\\s+"), " ")
    if (cleaned.isEmpty()) return fallback
    val firstClause = cleaned.split(Regex("[。；;!！\\n]")).firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    val candidate = firstClause.ifBlank { cleaned }
    return if (candidate.length <= 22) candidate else candidate.take(21).trimEnd('，', ',', '、', ' ') + "…"
}

/**
 * 第一行 Anthropic 元素框样式的今日 AI 歌单卡片：
 * - 顶部为精简标题与单行短评 + `···` DNA 弹层按钮；
 * - 中间由大幅歌单封面直接铺满视觉主体（带轻微悬停缩放与左下艺人角标），彻底告别文字堆砌感；
 * - 底部为简洁全宽「播放歌单 →」按钮，保留右键编辑 AI 提示词与单击曲目预览。
 */
@Composable
private fun AnthropicAiElementCard(
    slot: Int,
    category: String,
    dateLabel: String,
    isTimed: Boolean,
    playlist: DailyVibeCuration.Playlist?,
    loading: Boolean,
    popoverOpen: Boolean,
    onOpenPopover: () -> Unit,
    onClosePopover: () -> Unit,
    onClick: () -> Unit,
    onPlayNow: () -> Unit,
    onEditPrompt: () -> Unit,
    onRegenerate: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = anthropicPalette()
    val mono = anthropicMonoFont()
    val hoverSource = remember { MutableInteractionSource() }
    val hovered by hoverSource.collectIsHoveredAsState()
    val coverZoom by animateFloatAsState(if (hovered) 1.04f else 1f, tween(300, easing = Ui.easeEnter))
    var menuOpen by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    val coverUrl = playlist?.songs?.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl
        ?: playlist?.songs?.firstOrNull { !it.coverThumbPath.isNullOrBlank() }?.coverThumbPath
        ?: ""
    val topArtists = remember(playlist) {
        playlist?.songs.orEmpty()
            .mapNotNull { it.artist?.split(" / ", "、", ",")?.firstOrNull()?.trim()?.takeIf(String::isNotBlank) }
            .distinct()
            .take(2)
    }
    val titleText = when {
        loading -> "正在生成…"
        playlist != null -> playlist.name.ifBlank { "今日 AI 歌单 ${slot + 1}" }
        else -> if (isTimed) "等待生成时段歌单" else "等待生成今日歌单 ${slot + 1}"
    }
    val shortTagline = remember(playlist, loading) {
        when {
            loading -> "正在匹配曲库与排序…"
            playlist != null -> conciseVibeTagline(playlist.summary, "${playlist.songs.size} 首连贯精选")
            else -> "点击生成 · 右键可改提示词"
        }
    }
    val trackBadge = if (playlist != null) "${playlist.songs.size} 首" else if (loading) "…" else "AI"

    val graphData = remember(playlist, titleText, shortTagline, category, dateLabel) {
        val songNodes = playlist?.songs.orEmpty().take(5).mapIndexed { idx, s ->
            ConstellationNode(
                id = "ai-${slot}-$idx",
                imageUrl = s.coverUrl.orEmpty().ifBlank { s.coverThumbPath.orEmpty() },
                label = s.name.orEmpty(),
                eyebrow = if (idx == 0) "开场曲" else "第 ${idx + 1} 首",
                detail = s.artist.orEmpty(),
                date = dateLabel,
                fallbackInitial = s.name.orEmpty().take(1),
            )
        }
        ConstellationGraphData(
            currentId = songNodes.firstOrNull()?.id.orEmpty(),
            headline = titleText,
            summary = shortTagline,
            nodes = songNodes,
            edges = (0 until (songNodes.size - 1).coerceAtLeast(0)).map { i ->
                ConstellationEdge(songNodes[i].id, songNodes[i + 1].id, 0.94 - i * 0.05)
            },
            ctaLabel = "Play now",
            loading = loading,
        )
    }

    Box(modifier) {
        Column(
            Modifier
                .fillMaxSize()
                .clip(shape)
                .background(p.bgSecondary)
                .border(1.dp, if (hovered) p.borderPrimary else p.borderTertiary, shape)
                .hoverable(hoverSource)
                .pointerHoverIcon(PointerIcon.Hand)
                .pointerInput(slot, playlist) {
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent()
                            if (ev.type == PointerEventType.Press && ev.buttons.isSecondaryPressed) {
                                ev.changes.forEach { it.consume() }
                                menuOpen = true
                            }
                        }
                    }
                }
                .clickable(onClick = onClick)
                .padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 顶部：··· 按钮 + 简短分类 + 曲目数
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AnthropicMoreTriggerWithPopover(
                        open = popoverOpen,
                        data = graphData,
                        onOpen = onOpenPopover,
                        onClose = onClosePopover,
                        onPlayNow = onPlayNow,
                        cardHovered = hovered && playlist != null && !loading,
                        hoverOpenDelayMs = 2000L,
                    )
                    BasicText(
                        text = category,
                        style = uiText(11.5.sp, color = if (isTimed) p.clay else p.fgTertiary),
                        maxLines = 1,
                    )
                }
                BasicText(
                    text = trackBadge,
                    style = uiText(10.5.sp, color = p.fgQuaternary).copy(fontFamily = mono),
                    maxLines = 1,
                )
            }

            // 精简标题 + 单行短评
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BasicText(
                    text = titleText,
                    style = uiText(15.5.sp, bold = true, color = p.fgPrimary).copy(lineHeight = 20.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                BasicText(
                    text = shortTagline,
                    style = uiText(11.5.sp, color = p.fgTertiary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 中间主体：封面大图直接铺满元素框中央区域（紧凑比例）
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.32f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(p.bgTertiary)
                    .border(1.dp, p.borderSecondary, RoundedCornerShape(10.dp)),
            ) {
                CoverImage(
                    source = coverUrl,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        scaleX = coverZoom
                        scaleY = coverZoom
                    },
                    radius = 10.dp,
                    icon = if (isTimed) "schedule" else "auto_awesome",
                    crop = true,
                )
                if (topArtists.isNotEmpty()) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(44.dp)
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    1f to Color(0xAA141413),
                                ),
                            ),
                    )
                    BasicText(
                        text = topArtists.joinToString(" · "),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                        style = uiText(11.sp, bold = true, color = Color(0xFFF6F5EF)),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // 底部全宽紧凑播放按钮
            AnthropicSecondaryButton(
                label = if (loading) "正在载入" else "播放歌单",
                onClick = { if (playlist != null) onPlayNow() else onClick() },
                compact = true,
                enabled = !loading,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        MiuixMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            entries = buildList {
                if (playlist != null) {
                    add(MenuEntry.Item("立即播放", "play_arrow") { onPlayNow() })
                }
                add(MenuEntry.Item("修改 AI 提示词并重新生成", "edit") { onEditPrompt() })
                add(MenuEntry.Item("重新生成此歌单", "refresh") { onRegenerate() })
                if (playlist != null) {
                    add(MenuEntry.Item("保存为歌单", "bookmark_border") { onSave() })
                }
            },
        )
    }
}

@Composable
private fun HomeAiVibeCard(
    slot: Int,
    badge: String,
    isTimed: Boolean,
    playlist: DailyVibeCuration.Playlist?,
    loading: Boolean,
    onClick: () -> Unit,
    onPlayNow: () -> Unit,
    onEditPrompt: () -> Unit,
    onRegenerate: () -> Unit,
    onSave: () -> Unit,
) {
    val colors = Ui.colors
    val hoverSource = remember { MutableInteractionSource() }
    val hovered by hoverSource.collectIsHoveredAsState()
    var menuOpen by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    val coverUrl = playlist?.songs?.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl
        ?: playlist?.songs?.firstOrNull { !it.coverThumbPath.isNullOrBlank() }?.coverThumbPath
        ?: ""

    Box {
        Column(
            Modifier
                .width(214.dp)
                .clip(shape)
                .background(if (hovered) colors.surfaceHover else colors.surfaceRaised)
                .border(
                    width = 1.dp,
                    color = if (isTimed) colors.brandAccent.copy(alpha = 0.40f) else colors.hairline,
                    shape = shape,
                )
                .hoverable(hoverSource)
                .pointerHoverIcon(PointerIcon.Hand)
                .pointerInput(slot, playlist) {
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent()
                            if (ev.type == PointerEventType.Press && ev.buttons.isSecondaryPressed) {
                                ev.changes.forEach { it.consume() }
                                menuOpen = true
                            }
                        }
                    }
                }
                .clickable(onClick = onClick)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(12.dp)).background(colors.surfaceSunken)) {
                CoverImage(
                    source = coverUrl,
                    modifier = Modifier.fillMaxSize(),
                    radius = 12.dp,
                    icon = if (isTimed) "schedule" else "auto_awesome",
                    crop = true,
                )
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(CircleShape)
                        .background(if (isTimed) colors.brandAccent else Color(0xB8141413))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                ) {
                    BasicText(
                        badge,
                        style = uiText(10.sp, bold = true, color = Color.White),
                        maxLines = 1,
                    )
                }
                if (playlist != null && !loading) {
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(colors.accent)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(onClick = onPlayNow),
                        contentAlignment = Alignment.Center,
                    ) {
                        Glyph("play_arrow", size = 20.dp, color = colors.onAccent)
                    }
                }
            }
            BasicText(
                text = when {
                    loading -> "正在生成…"
                    playlist != null -> playlist.name.ifBlank { "今日 AI 歌单 ${slot + 1}" }
                    else -> if (isTimed) "等待生成时段歌单" else "等待生成今日歌单 ${slot + 1}"
                },
                style = uiText(Ui.textBody, bold = true, color = colors.textPrimary),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                text = when {
                    loading -> "AI 正在匹配曲库与排序…"
                    playlist != null -> playlist.summary.ifBlank { "${playlist.songs.size} 首歌曲 · 右键可修改提示词" }
                    else -> "点击开始生成或右键自定义提示词"
                },
                style = uiText(Ui.textCaption, color = colors.textSecondary),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.height(32.dp),
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                BasicText(
                    text = if (playlist != null) "${playlist.songs.size} 首歌曲" else "未生成",
                    style = uiText(Ui.textMicro, color = if (isTimed) colors.brandAccent else colors.textTertiary),
                )
                BasicText(
                    text = "右键编辑",
                    style = uiText(Ui.textMicro, color = colors.textTertiary),
                )
            }
        }

        MiuixMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            entries = buildList {
                if (playlist != null) {
                    add(MenuEntry.Item("立即播放", "play_arrow") { onPlayNow() })
                }
                add(MenuEntry.Item("修改 AI 提示词并重新生成", "edit") { onEditPrompt() })
                add(MenuEntry.Item("重新生成此歌单", "refresh") { onRegenerate() })
                if (playlist != null) {
                    add(MenuEntry.Item("保存为歌单", "bookmark_border") { onSave() })
                }
            },
        )
    }
}
