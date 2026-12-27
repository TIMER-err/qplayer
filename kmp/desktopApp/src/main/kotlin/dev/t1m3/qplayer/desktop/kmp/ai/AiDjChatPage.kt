package dev.t1m3.qplayer.desktop.kmp.ai

import dev.t1m3.qplayer.app.components.textInputFocus
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.t1m3.qplayer.ai.AiConversationHistory
import dev.t1m3.qplayer.app.ControllerBridge
import dev.t1m3.qplayer.app.components.*
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.LocalNativeTextClipboard
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.netease.dto.NeteaseSong
import kotlinx.coroutines.*
import kotlinx.coroutines.future.await
import java.util.UUID

/**
 * AI DJ 对话界面（Claude 风格 1:1 复刻）：
 * - 可收起/展开的「最近使用」历史会话侧栏（按账号持久化，可新建、切换、删除）；
 * - 居中单栏 680dp 纸面排布：AI 歌单以 Artifact 卡片形式呈现，卡片下方直接排布
 *   推荐说明、逐曲推荐理由、轻量操作图标与 AI 提示，点击卡片或歌曲即刻播放并进入播放页；
 * - 底部 1:1 复刻悬浮大圆角白底胶囊输入框：左侧「+」、居中无边框输入（原生 Ctrl+C/V/X + 回车发送）、
 *   右侧浅灰功能圆钮与实心黑白声波/发送主圆钮。
 */
@Composable
internal fun AiDjChatPage(
    host: PageHost,
    bridge: ControllerBridge,
    session: DjSession,
    modifier: Modifier = Modifier,
) {
    val colors = Ui.colors
    val dark = colors.dark
    val scope = rememberCoroutineScope()
    val service = session.service
    val clipboard = LocalNativeTextClipboard.current
    val accounts by bridge.account.state.collectAsState()
    val settings by bridge.settings.state.collectAsState()
    val isClaudeMode = settings.int("desktopInterfaceMode") == 2
    val accountId = remember(accounts.userName, accounts.sourceAccounts) { service.owner() }

    val pageBg = if (dark) Color(0xFF1F1E1B) else Color(0xFFF5F4EF)
    val drawerBg = if (dark) Color(0xFF242320) else Color(0xFFF0EFE9)
    val hairline = if (dark) Color(0xFF35342F) else Color(0xFFE5E4DD)

    var config by remember { mutableStateOf(AiConfig()) }
    var configDialogOpen by remember { mutableStateOf(false) }
    var sessions by remember { mutableStateOf<List<AiConversationHistory.Session>>(emptyList()) }
    var currentSessionId by remember { mutableStateOf<String?>(null) }
    var historyOpen by remember { mutableStateOf(false) }
    var inputField by remember { mutableStateOf(TextFieldValue("")) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var statusText by remember { mutableStateOf("") }
    var errorBanner by remember { mutableStateOf("") }
    var noticeText by remember { mutableStateOf("") }
    var playingCardKey by remember { mutableStateOf<String?>(null) }
    val busy = activeJob != null
    val listState = rememberLazyListState()

    fun persistSessions(list: List<AiConversationHistory.Session>) {
        val archive = AiConversationHistory.Archive().apply {
            this.sessions = ArrayList(list)
        }
        scope.launch {
            try {
                service.saveArchive(accountId, archive)
            } catch (_: Exception) {
            }
        }
    }

    LaunchedEffect(accountId, session.configRevision) {
        config = withContext(Dispatchers.IO) { AiConfigStore.read() }
        val loaded = service.loadArchive(accountId).sessions.sortedByDescending { it.updatedAt }
        sessions = loaded
        if (currentSessionId == null || loaded.none { it.id == currentSessionId }) {
            currentSessionId = loaded.firstOrNull()?.id
        }
    }

    val currentSession = remember(sessions, currentSessionId) {
        sessions.firstOrNull { it.id == currentSessionId }
    }
    val messages = currentSession?.messages.orEmpty()

    LaunchedEffect(messages.size, busy) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem((messages.size - 1).coerceAtLeast(0))
        }
    }

    fun startNewSession() {
        if (busy) return
        val fresh = AiConversationHistory.Session().apply {
            id = UUID.randomUUID().toString()
            title = "新对话"
            updatedAt = System.currentTimeMillis()
        }
        val next = listOf(fresh) + sessions
        sessions = next
        currentSessionId = fresh.id
        errorBanner = ""
        noticeText = ""
        persistSessions(next)
    }

    fun deleteSession(id: String) {
        if (busy) return
        val next = sessions.filterNot { it.id == id }
        sessions = next
        if (currentSessionId == id) {
            currentSessionId = next.firstOrNull()?.id
        }
        persistSessions(next)
    }

    fun playPlaylistCard(cardKey: String, songs: List<NeteaseSong>, startIndex: Int = 0) {
        if (songs.isEmpty() || playingCardKey != null) return
        playingCardKey = cardKey
        noticeText = ""
        scope.launch {
            try {
                val tracks = service.resolvePlayableTracks(songs)
                if (tracks.isNotEmpty()) {
                    bridge.playDj(tracks, startIndex.coerceIn(0, tracks.lastIndex))
                    bridge.lyrics.setLyricsOpen(true)
                } else {
                    noticeText = "未能解析出可播放歌曲，请稍后重试"
                }
            } finally {
                playingCardKey = null
            }
        }
    }

    fun savePlaylistCard(playlist: AiConversationHistory.Playlist) {
        scope.launch {
            try {
                val tracks = service.resolvePlayableTracks(playlist.songs)
                if (tracks.isNotEmpty() && bridge.saveDj(playlist.name.ifBlank { "AI 推荐歌单" }, tracks).await()) {
                    noticeText = "已收藏歌单「${playlist.name}」"
                } else {
                    noticeText = "收藏失败，请检查账号登录状态"
                }
            } catch (_: Exception) {
                noticeText = "收藏失败"
            }
        }
    }

    fun sendMessage(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty() || busy) return
        if (!config.configured) {
            configDialogOpen = true
            return
        }
        errorBanner = ""
        noticeText = ""
        inputField = TextFieldValue("")

        val targetSession = currentSession ?: AiConversationHistory.Session().apply {
            id = UUID.randomUUID().toString()
            title = prompt.take(22)
            updatedAt = System.currentTimeMillis()
        }
        val existingHistory = targetSession.messages.takeLast(10).joinToString("\n") { m ->
            buildString {
                append(if (m.user) "用户：" else "AI：")
                append(m.text)
                val pl = m.playlist
                if (pl != null && pl.songs.isNotEmpty()) {
                    append("\n歌单「").append(pl.name).append("」：")
                    append(pl.songs.joinToString("；") { "${it.name} — ${it.artist}" })
                }
            }
        }

        val now = System.currentTimeMillis()
        val userMsg = AiConversationHistory.Message().apply {
            id = now
            user = true
            text = prompt
        }
        val updatedSession = AiConversationHistory.Session().apply {
            id = targetSession.id
            title = if (targetSession.messages.isEmpty() || targetSession.title == "新对话" || targetSession.title == "新会话") {
                prompt.take(24)
            } else targetSession.title
            updatedAt = now
            this.messages = ArrayList(targetSession.messages + userMsg)
            this.suggestions = ArrayList(targetSession.suggestions)
        }
        val listWithUser = (listOf(updatedSession) + sessions.filterNot { it.id == updatedSession.id })
        sessions = listWithUser
        currentSessionId = updatedSession.id
        persistSessions(listWithUser)

        statusText = "正在思考并编排歌单…"
        activeJob = scope.launch {
            try {
                val result = service.chatTurn(config, prompt, existingHistory) { matched, total ->
                    scope.launch {
                        statusText = "正在匹配曲库歌曲（$matched/$total 首）…"
                    }
                }
                val replyMsg = AiConversationHistory.Message().apply {
                    id = System.currentTimeMillis()
                    user = false
                    text = result.summary.ifBlank {
                        if (result.songs.isNotEmpty()) "为你整理了「${result.name}」，共 ${result.songs.size} 首歌曲：" else "已完成。"
                    }
                    if (result.songs.isNotEmpty()) {
                        playlist = AiConversationHistory.Playlist().apply {
                            name = result.name.ifBlank { prompt.take(24) }
                            summary = result.summary
                            songs = ArrayList(result.songs)
                        }
                    }
                }
                val finishedSession = AiConversationHistory.Session().apply {
                    id = updatedSession.id
                    title = if (updatedSession.title.isBlank() || updatedSession.title == "新对话" || updatedSession.title == "新会话") {
                        result.name.ifBlank { prompt.take(24) }
                    } else updatedSession.title
                    updatedAt = System.currentTimeMillis()
                    this.messages = ArrayList(updatedSession.messages + replyMsg)
                    this.suggestions = ArrayList(result.suggestions)
                }
                val finalList = listOf(finishedSession) + sessions.filterNot { it.id == finishedSession.id }
                sessions = finalList
                persistSessions(finalList)
                statusText = ""
            } catch (c: CancellationException) {
                statusText = ""
                throw c
            } catch (e: Exception) {
                statusText = ""
                errorBanner = describeAiError(e, config)
            } finally {
                activeJob = null
            }
        }
    }

    fun pasteFromClipboard() {
        val clip = clipboard?.getText().orEmpty()
        if (clip.isEmpty()) return
        val cur = inputField
        val s = cur.selection.min.coerceIn(0, cur.text.length)
        val e = cur.selection.max.coerceIn(s, cur.text.length)
        val merged = cur.text.substring(0, s) + clip + cur.text.substring(e)
        val caret = (s + clip.length).coerceIn(0, merged.length)
        inputField = TextFieldValue(merged, TextRange(caret))
    }

    val lastUserPrompt = remember(messages) {
        messages.lastOrNull { it.user }?.text.orEmpty()
    }

    BoxWithConstraints(modifier.fillMaxSize().background(pageBg)) {
        val wideEnoughForSplit = maxWidth >= 820.dp
        val showHistoryPane = historyOpen && wideEnoughForSplit
        val showHistorySheet = historyOpen && !wideEnoughForSplit

        Row(Modifier.fillMaxSize()) {
            // ---- 左侧可展开的「最近使用」历史会话栏（图一风格） ----
            if (showHistoryPane) {
                ClaudeHistoryDrawer(
                    sessions = sessions,
                    currentSessionId = currentSessionId,
                    busy = busy,
                    bottomInset = host.bottomContentInset,
                    drawerBg = drawerBg,
                    onSelect = { id ->
                        currentSessionId = id
                        errorBanner = ""
                    },
                    onDelete = ::deleteSession,
                    onNewChat = ::startNewSession,
                    modifier = Modifier.width(248.dp).fillMaxHeight(),
                )
                Box(Modifier.width(1.dp).fillMaxHeight().background(hairline))
            }

            // ---- 右侧主对话区（1:1 复刻图二） ----
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(bottom = host.bottomContentInset),
            ) {
                // 顶栏（极简纸面顶栏：左双横线菜单 + 会话标题，右新建/配置）
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ClaudeTwoLineMenuButton(
                        active = historyOpen,
                        onClick = { historyOpen = !historyOpen },
                    )
                    BasicText(
                        text = currentSession?.title?.takeIf { it.isNotBlank() && it != "新对话" && it != "新会话" }
                            ?: if (isClaudeMode) "Claude" else "AI DJ 对话",
                        modifier = Modifier.weight(1f).padding(start = 4.dp),
                        style = uiText(16.sp, bold = true, color = colors.textPrimary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    GlyphIconButton(
                        icon = "edit",
                        onClick = ::startNewSession,
                        enabled = !busy,
                        width = 36.dp,
                        height = 36.dp,
                        iconSize = 20.dp,
                        contentColor = colors.textPrimary,
                    )
                    GlyphIconButton(
                        icon = "tune",
                        onClick = { configDialogOpen = true },
                        width = 36.dp,
                        height = 36.dp,
                        iconSize = 20.dp,
                        contentColor = colors.textPrimary,
                    )
                }

                // 主体消息流（居中 680dp 单栏）
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (!config.configured) {
                        Column(
                            Modifier.align(Alignment.Center).widthIn(max = 460.dp).padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            BasicText("✦", style = uiText(34.sp, color = colors.brandAccent))
                            BasicText("尚未配置 AI 连接", style = uiText(Ui.textTitle2, bold = true, color = colors.textPrimary))
                            BasicText(
                                "填写模型 API 地址和模型名称后，即可开始对话点歌。仅在服务要求鉴权时填写 API 密钥。",
                                style = uiText(Ui.textCallout, color = colors.textSecondary),
                            )
                            MiuixButton(
                                text = "立即配置 AI",
                                onClick = { configDialogOpen = true },
                                icon = "tune",
                                cornerRadius = Ui.radiusFull,
                            )
                        }
                    } else if (messages.isEmpty() && !busy) {
                        Column(
                            Modifier.align(Alignment.Center).widthIn(max = 560.dp).padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            BasicText("✦", style = uiText(32.sp, color = colors.brandAccent))
                            BasicText("想听点什么？", style = uiText(28.sp, bold = true, color = colors.textPrimary))
                            BasicText(
                                "告诉我歌手、风格、情绪或场景，我会为你生成不少于 10 首的可播放歌单卡片并附带推荐理由。",
                                style = uiText(Ui.textCallout, color = colors.textSecondary),
                            )
                            val starters = listOf(
                                "我要听 The Weeknd",
                                "来一份适合深夜专注的 R&B 与氛围电子",
                                "按我最近听歌风格编排一份连贯心流歌单",
                            )
                            Column(
                                Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                starters.forEach { sample ->
                                    val shape = RoundedCornerShape(16.dp)
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(shape)
                                            .background(if (dark) Color(0xFF2A2925) else Color(0xFFFFFFFF))
                                            .border(1.dp, hairline, shape)
                                            .pointerHoverIcon(PointerIcon.Hand)
                                            .clickable { sendMessage(sample) }
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        BasicText(sample, style = uiText(Ui.textBody, color = colors.textPrimary))
                                        Glyph("chevron_right", size = 18.dp, color = colors.textTertiary)
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            state = listState,
                            horizontalAlignment = Alignment.CenterHorizontally,
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            itemsIndexed(messages, key = { idx, m -> "${currentSessionId}_${m.id}_$idx" }) { idx, msg ->
                                Box(Modifier.fillMaxWidth().widthIn(max = 680.dp)) {
                                    if (msg.user) {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                            Box(
                                                Modifier
                                                    .widthIn(max = 520.dp)
                                                    .clip(RoundedCornerShape(20.dp))
                                                    .background(if (dark) Color(0xFF32312C) else Color(0xFFE9E8E2))
                                                    .clickable {
                                                        clipboard?.setText(msg.text)
                                                        noticeText = "已复制消息"
                                                    }
                                                    .padding(horizontal = 16.dp, vertical = 11.dp),
                                            ) {
                                                BasicText(
                                                    msg.text,
                                                    style = uiText(15.sp, color = colors.textPrimary).copy(lineHeight = 23.sp),
                                                )
                                            }
                                        }
                                    } else {
                                        val cardKey = "${currentSessionId}_${msg.id}_$idx"
                                        ClaudeEditorialReplyBlock(
                                            message = msg,
                                            isClaudeMode = isClaudeMode,
                                            loadingPlay = playingCardKey == cardKey,
                                            onPlayPlaylist = { pl, startIdx -> playPlaylistCard(cardKey, pl.songs, startIdx) },
                                            onSavePlaylist = ::savePlaylistCard,
                                            onCopySummary = {
                                                val copied = buildString {
                                                    append(msg.text)
                                                    msg.playlist?.songs?.forEachIndexed { sIdx, s ->
                                                        append("\n").append(sIdx + 1).append(". ").append(s.name).append(" - ").append(s.artist)
                                                        if (!s.recommendReason.isNullOrBlank()) append("：").append(s.recommendReason)
                                                    }
                                                }
                                                clipboard?.setText(copied)
                                                noticeText = "已复制到剪贴板"
                                            },
                                            onRegenerate = {
                                                if (!busy && lastUserPrompt.isNotBlank()) sendMessage(lastUserPrompt)
                                            },
                                        )
                                    }
                                }
                            }
                            if (busy) {
                                item(key = "generating-status") {
                                    Box(Modifier.fillMaxWidth().widthIn(max = 680.dp)) {
                                        Row(
                                            Modifier
                                                .clip(RoundedCornerShape(16.dp))
                                                .background(if (dark) Color(0xFF2A2925) else Color(0xFFFFFFFF))
                                                .border(1.dp, hairline, RoundedCornerShape(16.dp))
                                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            BasicText("✦", style = uiText(16.sp, color = colors.brandAccent))
                                            BasicText(
                                                statusText.ifBlank { "正在编排推荐歌单…" },
                                                style = uiText(Ui.textCallout, color = colors.textSecondary),
                                            )
                                            MiuixButton(
                                                text = "停止",
                                                onClick = { activeJob?.cancel() },
                                                type = ButtonType.Text,
                                            )
                                        }
                                    }
                                }
                            }
                            val suggestions = currentSession?.suggestions.orEmpty()
                            if (!busy && suggestions.isNotEmpty()) {
                                item(key = "suggestions") {
                                    Row(
                                        Modifier.fillMaxWidth().widthIn(max = 680.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        suggestions.take(3).forEach { s ->
                                            Box(
                                                Modifier
                                                    .clip(CircleShape)
                                                    .background(if (dark) Color(0xFF2A2925) else Color(0xFFFFFFFF))
                                                    .border(1.dp, hairline, CircleShape)
                                                    .pointerHoverIcon(PointerIcon.Hand)
                                                    .clickable { sendMessage(s) }
                                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                                            ) {
                                                BasicText(
                                                    s,
                                                    style = uiText(Ui.textCaption, color = colors.textPrimary),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (errorBanner.isNotBlank()) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        BasicText(
                            errorBanner,
                            Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                            style = uiText(Ui.textCaption, color = colors.danger),
                        )
                    }
                }
                if (noticeText.isNotBlank()) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        BasicText(
                            noticeText,
                            Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                            style = uiText(Ui.textCaption, color = colors.textSecondary),
                        )
                    }
                }

                // ---- 底部 1:1 复刻图二悬浮大圆角胶囊输入框 ----
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    ClaudeCapsuleComposer(
                        value = inputField,
                        onValueChange = { inputField = it },
                        placeholder = if (isClaudeMode) "回复 Claude" else "回复 AI DJ",
                        busy = busy,
                        dark = dark,
                        onPlusClick = ::startNewSession,
                        onPasteClick = ::pasteFromClipboard,
                        onSendOrAction = {
                            when {
                                busy -> activeJob?.cancel()
                                inputField.text.isNotBlank() -> sendMessage(inputField.text)
                                else -> sendMessage("按我最近的听歌风格，即兴编排一份 12 首连贯歌单")
                            }
                        },
                        onCopy = { selected -> if (selected.isNotEmpty()) clipboard?.setText(selected) },
                        onPaste = { clipboard?.getText().orEmpty() },
                        modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                    )
                }
            }
        }

        // 窄屏时历史会话以抽屉覆盖层弹出
        if (showHistorySheet) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x44000000))
                    .clickable(interactionSource = null, indication = null) { historyOpen = false },
            )
            ClaudeHistoryDrawer(
                sessions = sessions,
                currentSessionId = currentSessionId,
                busy = busy,
                bottomInset = host.bottomContentInset,
                drawerBg = drawerBg,
                onSelect = { id ->
                    currentSessionId = id
                    errorBanner = ""
                    historyOpen = false
                },
                onDelete = ::deleteSession,
                onNewChat = {
                    startNewSession()
                    historyOpen = false
                },
                modifier = Modifier
                    .width(268.dp)
                    .fillMaxHeight()
                    .shadow(16.dp, RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp)),
            )
        }
    }

    if (configDialogOpen) {
        AiConfigDialog(
            bridge = bridge,
            session = session,
            onDismiss = { configDialogOpen = false },
        )
    }
}

/**
 * 底部 1:1 复刻图二的胶囊输入框：
 * 白底圆角胶囊 + 柔和阴影 + 左「+」圆钮 + 中间无边框输入 + 右侧浅灰圆钮（粘贴）与纯黑实心圆钮（声波/发送/停止）。
 */
@Composable
private fun ClaudeCapsuleComposer(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    placeholder: String,
    busy: Boolean,
    dark: Boolean,
    onPlusClick: () -> Unit,
    onPasteClick: () -> Unit,
    onSendOrAction: () -> Unit,
    onCopy: (String) -> Unit,
    onPaste: () -> String,
    modifier: Modifier = Modifier,
) {
    val capsuleShape = RoundedCornerShape(28.dp)
    val capsuleBg = if (dark) Color(0xFF2B2A26) else Color(0xFFFFFFFF)
    val capsuleBorder = if (dark) Color(0xFF3E3D37) else Color(0xFFE7E6E0)
    val ink = if (dark) Color(0xFFF3F1EA) else Color(0xFF141413)
    val placeholderColor = if (dark) Color(0xFF8B8880) else Color(0xFF8F8D86)
    val secondaryCircleBg = if (dark) Color(0xFF393833) else Color(0xFFEFEEEA)
    val primaryCircleBg = if (dark) Color(0xFFFFFFFF) else Color(0xFF141413)
    val primaryCircleFg = if (dark) Color(0xFF141413) else Color(0xFFFFFFFF)

    val hasText = value.text.isNotBlank()

    Row(
        modifier = modifier
            .heightIn(min = 56.dp)
            .shadow(
                elevation = if (dark) 4.dp else 8.dp,
                shape = capsuleShape,
                clip = false,
                ambientColor = Color(0x14000000),
                spotColor = Color(0x18000000),
            )
            .clip(capsuleShape)
            .background(capsuleBg)
            .border(1.dp, capsuleBorder, capsuleShape)
            .padding(start = 8.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 最左「+」新建对话按钮
        val plusHover = remember { MutableInteractionSource() }
        val plusHovered by plusHover.collectIsHoveredAsState()
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (plusHovered) secondaryCircleBg else Color.Transparent)
                .hoverable(plusHover)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(enabled = !busy, interactionSource = plusHover, indication = null, onClick = onPlusClick),
            contentAlignment = Alignment.Center,
        ) {
            Glyph("add", size = 22.dp, color = ink)
        }

        // 中间无边框文本输入（原生支持 Ctrl+C/V/X/A 与 Enter 发送）
        Box(
            Modifier.weight(1f).padding(vertical = 4.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.text.isEmpty()) {
                BasicText(
                    text = placeholder,
                    style = uiText(15.sp, color = placeholderColor),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = !busy,
                maxLines = 4,
                textStyle = uiText(15.sp, color = ink).copy(lineHeight = 22.sp),
                cursorBrush = SolidColor(ink),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (value.text.isNotBlank()) onSendOrAction() }),
                modifier = Modifier
                    .textInputFocus()
                    .fillMaxWidth()
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val mod = event.isCtrlPressed || event.isMetaPressed
                        when {
                            event.key == Key.Enter && !event.isShiftPressed -> {
                                if (value.text.isNotBlank()) onSendOrAction()
                                true
                            }
                            mod && event.key == Key.A -> {
                                onValueChange(value.copy(selection = TextRange(0, value.text.length)))
                                true
                            }
                            mod && event.key == Key.C -> {
                                val s = value.selection.min.coerceIn(0, value.text.length)
                                val e = value.selection.max.coerceIn(s, value.text.length)
                                if (e > s) onCopy(value.text.substring(s, e))
                                true
                            }
                            mod && event.key == Key.X -> {
                                val s = value.selection.min.coerceIn(0, value.text.length)
                                val e = value.selection.max.coerceIn(s, value.text.length)
                                if (e > s) {
                                    onCopy(value.text.substring(s, e))
                                    val removed = value.text.removeRange(s, e)
                                    onValueChange(TextFieldValue(removed, TextRange(s)))
                                }
                                true
                            }
                            mod && event.key == Key.V -> {
                                val clip = onPaste()
                                if (clip.isNotEmpty()) {
                                    val s = value.selection.min.coerceIn(0, value.text.length)
                                    val e = value.selection.max.coerceIn(s, value.text.length)
                                    val merged = value.text.substring(0, s) + clip + value.text.substring(e)
                                    val caret = (s + clip.length).coerceIn(0, merged.length)
                                    onValueChange(TextFieldValue(merged, TextRange(caret)))
                                }
                                true
                            }
                            else -> false
                        }
                    },
            )
        }

        // 右侧次按钮：浅灰圆形按钮（一键粘贴）
        val pasteHover = remember { MutableInteractionSource() }
        val pasteHovered by pasteHover.collectIsHoveredAsState()
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (pasteHovered) secondaryCircleBg.copy(alpha = 0.78f) else secondaryCircleBg)
                .hoverable(pasteHover)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(enabled = !busy, interactionSource = pasteHover, indication = null, onClick = onPasteClick),
            contentAlignment = Alignment.Center,
        ) {
            Glyph("content_paste", size = 18.dp, color = ink.copy(alpha = 0.80f))
        }

        // 最右主按钮：纯黑（深色为纯白）实心圆形按钮（空闲为图二声波图标，输入为发送箭头，生成中为停止）
        val actionHover = remember { MutableInteractionSource() }
        val actionHovered by actionHover.collectIsHoveredAsState()
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (actionHovered) primaryCircleBg.copy(alpha = 0.86f) else primaryCircleBg)
                .hoverable(actionHover)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(interactionSource = actionHover, indication = null, onClick = onSendOrAction),
            contentAlignment = Alignment.Center,
        ) {
            when {
                busy -> Glyph("stop", size = 20.dp, color = primaryCircleFg)
                hasText -> Glyph("arrow_upward", size = 20.dp, color = primaryCircleFg)
                else -> WaveformBarsIcon(color = primaryCircleFg, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** 图二右下角黑色圆形按钮内的 5 柱声波图标。 */
@Composable
private fun WaveformBarsIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val heights = floatArrayOf(0.28f, 0.58f, 0.92f, 0.58f, 0.28f)
        val strokeW = 1.9.dp.toPx()
        val gap = (size.width - strokeW) / (heights.size - 1)
        val cy = size.height / 2f
        heights.forEachIndexed { idx, frac ->
            val x = strokeW / 2f + idx * gap
            val halfH = (size.height * frac) / 2f
            drawLine(
                color = color,
                start = Offset(x, cy - halfH),
                end = Offset(x, cy + halfH),
                strokeWidth = strokeW,
                cap = StrokeCap.Round,
            )
        }
    }
}

/** 图二左上角两条不等长横线菜单按钮（展开/收起历史会话）。 */
@Composable
private fun ClaudeTwoLineMenuButton(
    active: Boolean,
    onClick: () -> Unit,
) {
    val colors = Ui.colors
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val strokeColor = colors.textPrimary
    Box(
        Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (hovered || active) colors.surfaceHover else Color.Transparent)
            .hoverable(hover)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(18.dp)) {
            val w = size.width
            val stroke = 1.7.dp.toPx()
            drawLine(strokeColor, Offset(1.dp.toPx(), size.height * 0.34f), Offset(w - 1.dp.toPx(), size.height * 0.34f), stroke, StrokeCap.Round)
            drawLine(strokeColor, Offset(1.dp.toPx(), size.height * 0.68f), Offset(w * 0.66f, size.height * 0.68f), stroke, StrokeCap.Round)
        }
    }
}

/**
 * 图二风格 AI 回复块：
 * 1. 上方圆角白底细边框 Artifact 歌单卡片（带陶土橙声波视觉预览 + 标题 + 副标题，点击即刻播放）；
 * 2. 卡片下方直接在纸面底色上排版回复说明、推荐歌曲与理由；
 * 3. 底部轻量黑白操作图标行（复制、播放、收藏、重新生成）与「AI 可能会出错。」提示。
 */
@Composable
private fun ClaudeEditorialReplyBlock(
    message: AiConversationHistory.Message,
    isClaudeMode: Boolean,
    loadingPlay: Boolean,
    onPlayPlaylist: (AiConversationHistory.Playlist, Int) -> Unit,
    onSavePlaylist: (AiConversationHistory.Playlist) -> Unit,
    onCopySummary: () -> Unit,
    onRegenerate: () -> Unit,
) {
    val colors = Ui.colors
    val dark = colors.dark
    val cardBg = if (dark) Color(0xFF2A2925) else Color(0xFFFFFFFF)
    val cardBorder = if (dark) Color(0xFF3C3B36) else Color(0xFFE5E3DB)
    val previewBg = if (dark) Color(0xFF21201D) else Color(0xFFF6F5F0)
    val disclaimerColor = if (dark) Color(0xFF7D7B74) else Color(0xFF96938B)

    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val pl = message.playlist
        if (pl != null && pl.songs.isNotEmpty()) {
            val coverUrl = pl.songs.firstOrNull { !it.coverUrl.isNullOrBlank() }?.coverUrl
                ?: pl.songs.firstOrNull { !it.coverThumbPath.isNullOrBlank() }?.coverThumbPath
                ?: ""
            val cardShape = RoundedCornerShape(20.dp)
            val cardHover = remember { MutableInteractionSource() }
            val hovered by cardHover.collectIsHoveredAsState()

            // ---- 图二同款 Artifact 歌单卡片 ----
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(if (hovered) (if (dark) Color(0xFF302F2A) else Color(0xFFFCFBF8)) else cardBg)
                    .border(1.dp, cardBorder, cardShape)
                    .hoverable(cardHover)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(enabled = !loadingPlay) { onPlayPlaylist(pl, 0) }
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 上半部分预览区：封面 + 陶土橙柱条可视化（致敬图二音乐播放器 Artifact）
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(previewBg)
                        .border(1.dp, cardBorder.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CoverImage(
                        source = coverUrl,
                        modifier = Modifier.size(64.dp),
                        radius = 12.dp,
                        icon = "queue_music",
                        crop = true,
                    )
                    ArtifactBarsPreview(
                        accent = colors.brandAccent,
                        modifier = Modifier.weight(1f).height(44.dp),
                    )
                    val playBg = if (dark) Color(0xFFFFFFFF) else Color(0xFF141413)
                    val playFg = if (dark) Color(0xFF141413) else Color(0xFFFFFFFF)
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(playBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Glyph("play_arrow", size = 22.dp, color = playFg)
                    }
                }

                // 下半部分标题与副标题（与图二「音乐播放器 / Artifact」一致）
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        BasicText(
                            pl.name.ifBlank { "AI 推荐歌单" },
                            style = uiText(16.sp, bold = true, color = colors.textPrimary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        BasicText(
                            if (loadingPlay) "正在载入并切入播放界面…" else "Playlist · ${pl.songs.size} 首 · 点击卡片开始播放",
                            style = uiText(13.sp, color = colors.textSecondary),
                            maxLines = 1,
                        )
                    }
                    GlyphIconButton(
                        icon = "bookmark_border",
                        onClick = { onSavePlaylist(pl) },
                        width = 36.dp,
                        height = 36.dp,
                        iconSize = 19.dp,
                        contentColor = colors.textSecondary,
                    )
                }
            }
        }

        // ---- 卡片下方正文（直接排版于纸面，无厚重气泡框） ----
        if (message.text.isNotBlank()) {
            BasicText(
                message.text,
                style = uiText(15.sp, color = colors.textPrimary).copy(lineHeight = 24.sp),
            )
        }

        // ---- 推荐歌曲与逐曲推荐理由 ----
        if (pl != null && pl.songs.isNotEmpty()) {
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                pl.songs.forEachIndexed { idx, song ->
                    val rowHover = remember { MutableInteractionSource() }
                    val rowHovered by rowHover.collectIsHoveredAsState()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (rowHovered) colors.surfaceHover else Color.Transparent)
                            .hoverable(rowHover)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(enabled = !loadingPlay) { onPlayPlaylist(pl, idx) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        BasicText(
                            "${(idx + 1).toString().padStart(2, '0')}",
                            style = uiText(13.sp, bold = true, color = colors.brandAccent),
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            BasicText(
                                "${song.name.orEmpty()} — ${song.artist.orEmpty()}",
                                style = uiText(14.5.sp, bold = true, color = colors.textPrimary),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!song.recommendReason.isNullOrBlank()) {
                                BasicText(
                                    song.recommendReason,
                                    style = uiText(13.5.sp, color = colors.textSecondary).copy(lineHeight = 20.sp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // ---- 图二同款回复下方极简操作图标栏 ----
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ClaudeCopyIconButton(onClick = onCopySummary)
            if (pl != null && pl.songs.isNotEmpty()) {
                GlyphIconButton(
                    icon = "play_arrow",
                    onClick = { onPlayPlaylist(pl, 0) },
                    enabled = !loadingPlay,
                    width = 32.dp,
                    height = 32.dp,
                    iconSize = 18.dp,
                    contentColor = colors.textSecondary,
                )
                GlyphIconButton(
                    icon = "bookmark_border",
                    onClick = { onSavePlaylist(pl) },
                    width = 32.dp,
                    height = 32.dp,
                    iconSize = 17.dp,
                    contentColor = colors.textSecondary,
                )
            }
            GlyphIconButton(
                icon = "refresh",
                onClick = onRegenerate,
                width = 32.dp,
                height = 32.dp,
                iconSize = 17.dp,
                contentColor = colors.textSecondary,
            )
        }

        BasicText(
            text = if (isClaudeMode) "Claude 是 AI，可能会出错。" else "AI 可能会出错。",
            style = uiText(12.5.sp, color = disclaimerColor),
        )
    }
}

/** 致敬图二音乐播放器 Artifact 的暖色节奏柱条预览。 */
@Composable
private fun ArtifactBarsPreview(accent: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val bars = floatArrayOf(0.55f, 0.78f, 0.42f, 0.92f, 0.68f, 0.84f, 0.34f, 0.20f, 0.48f, 0.64f)
        val gap = 4.dp.toPx()
        val barW = ((size.width - gap * (bars.size - 1)) / bars.size).coerceAtLeast(3.dp.toPx())
        val r = CornerRadius(3.dp.toPx(), 3.dp.toPx())
        bars.forEachIndexed { idx, frac ->
            val h = size.height * frac
            val x = idx * (barW + gap)
            drawRoundRect(
                color = accent.copy(alpha = 0.85f),
                topLeft = Offset(x, size.height - h),
                size = Size(barW, h),
                cornerRadius = r,
            )
        }
    }
}

/** 图二同款双重叠方框复制按钮（自绘避免缺失字形）。 */
@Composable
private fun ClaudeCopyIconButton(onClick: () -> Unit) {
    val colors = Ui.colors
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val strokeColor = if (hovered) colors.textPrimary else colors.textSecondary
    Box(
        Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (hovered) colors.surfaceHover else Color.Transparent)
            .hoverable(hover)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(16.dp)) {
            val stroke = 1.4.dp.toPx()
            val r = CornerRadius(2.dp.toPx(), 2.dp.toPx())
            val box = size.width * 0.62f
            drawRoundRect(
                color = strokeColor,
                topLeft = Offset(size.width * 0.30f, size.height * 0.30f),
                size = Size(box, box),
                cornerRadius = r,
                style = Stroke(width = stroke),
            )
            drawRoundRect(
                color = strokeColor,
                topLeft = Offset(size.width * 0.10f, size.height * 0.10f),
                size = Size(box, box),
                cornerRadius = r,
                style = Stroke(width = stroke),
            )
        }
    }
}

/** 左侧「最近使用」历史会话抽屉（视觉呼应图一）。 */
@Composable
private fun ClaudeHistoryDrawer(
    sessions: List<AiConversationHistory.Session>,
    currentSessionId: String?,
    busy: Boolean,
    bottomInset: androidx.compose.ui.unit.Dp,
    drawerBg: Color,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    onNewChat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ui.colors
    val dark = colors.dark
    val selectedBg = if (dark) Color(0xFF34332E) else Color(0xFFE1E0DA)
    val newBtnBg = if (dark) Color(0xFFFFFFFF) else Color(0xFF141413)
    val newBtnFg = if (dark) Color(0xFF141413) else Color(0xFFFFFFFF)

    Column(
        modifier
            .background(drawerBg)
            .padding(top = 14.dp, bottom = bottomInset + 14.dp, start = 12.dp, end = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BasicText(
            "最近使用",
            Modifier.padding(horizontal = 8.dp),
            style = uiText(Ui.textCaption, bold = true, color = colors.textSecondary),
        )
        if (sessions.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                BasicText("暂无历史对话", style = uiText(Ui.textCaption, color = colors.textTertiary))
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(sessions, key = { it.id }) { item ->
                    val selected = item.id == currentSessionId
                    HistorySessionRow(
                        title = item.title.ifBlank { "未命名对话" },
                        selected = selected,
                        selectedBg = selectedBg,
                        enabled = !busy,
                        onClick = { onSelect(item.id) },
                        onDelete = { onDelete(item.id) },
                    )
                }
            }
        }
        // 底部黑白胶囊「+ 新建对话」按钮（呼应图一）
        Row(
            Modifier
                .fillMaxWidth()
                .height(40.dp)
                .clip(CircleShape)
                .background(newBtnBg)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(enabled = !busy, onClick = onNewChat),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Glyph("add", size = 18.dp, color = newBtnFg)
            BasicText("新建对话", style = uiText(Ui.textCallout, bold = true, color = newBtnFg))
        }
    }
}

@Composable
private fun HistorySessionRow(
    title: String,
    selected: Boolean,
    selectedBg: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = Ui.colors
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val bg = when {
        selected -> selectedBg
        hovered -> colors.surfaceHover
        else -> Color.Transparent
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .hoverable(hover)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Glyph("chat_bubble_outline", size = 16.dp, color = colors.textSecondary)
        BasicText(
            title,
            Modifier.weight(1f),
            style = uiText(Ui.textCallout, bold = selected, color = colors.textPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (hovered || selected) {
            GlyphIconButton(
                icon = "close",
                onClick = onDelete,
                enabled = enabled,
                width = 24.dp,
                height = 24.dp,
                iconSize = 14.dp,
                contentColor = colors.textTertiary,
            )
        }
    }
}
