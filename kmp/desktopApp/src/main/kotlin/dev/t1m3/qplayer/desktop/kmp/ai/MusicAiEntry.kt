package dev.t1m3.qplayer.desktop.kmp.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.t1m3.qplayer.ai.AiChatProbe
import dev.t1m3.qplayer.app.ControllerBridge
import dev.t1m3.qplayer.app.components.*
import dev.t1m3.qplayer.app.design.BasicText
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.dialogs.DialogTextField
import dev.t1m3.qplayer.app.dialogs.MiuixDialog
import kotlinx.coroutines.*

internal class DjSession(bridge: ControllerBridge) {
    val service = DesktopMusicAi(bridge)
    val dailyVibes = DesktopDailyVibeManager(service)
    var configRevision by mutableIntStateOf(0)
}

/**
 * AI 入口按钮：
 * - `configure == true`（设置页 AI 连接）：打开优化后的 AI 配置弹窗（支持 Ctrl+C/V/X 与一键粘贴）；
 * - `configure == false`（首页 / 顶栏 AI DJ）：直接进入独立的 AI DJ 对话页面。
 */
@Composable
internal fun MusicAiEntry(
    b: ControllerBridge,
    session: DjSession,
    configure: Boolean,
    onOpenChat: () -> Unit,
) {
    var openConfig by remember { mutableStateOf(false) }
    val label = b.text(if (configure) "ai.connection" else "ai.dj")
    if (configure) {
        MiuixButton(label, { openConfig = true }, icon = "tune", type = ButtonType.Outlined)
    } else {
        MiuixButton(label, onOpenChat, icon = "graphic_eq", type = ButtonType.Text)
    }
    if (openConfig) {
        AiConfigDialog(bridge = b, session = session, onDismiss = { openConfig = false })
    }
}

/**
 * 优化后的 AI DJ 配置弹窗：
 * - 清晰分区（模型连接 / 联网与城市 / 偏好开关），内容可滚动不截断；
 * - 所有输入框均支持原生 Ctrl+C / Ctrl+V / Ctrl+X 与一键粘贴按钮；
 * - 保存后自动递增 `session.configRevision`，触发首页自动生成今日三歌单与时段歌单。
 */
@Composable
internal fun AiConfigDialog(
    bridge: ControllerBridge,
    session: DjSession,
    onDismiss: () -> Unit,
) {
    val colors = Ui.colors
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf(AiConfig()) }
    var ready by remember { mutableStateOf(false) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var statusMessage by remember { mutableStateOf("") }
    var statusError by remember { mutableStateOf(false) }
    val busy = activeJob != null

    LaunchedEffect(Unit) {
        try {
            config = withContext(Dispatchers.IO) { AiConfigStore.read() }
            ready = true
        } catch (_: Exception) {
            statusError = true
            statusMessage = bridge.text("ai.readError")
            ready = true
        }
    }

    fun runTask(action: suspend () -> Unit) {
        if (activeJob != null) return
        activeJob = scope.launch {
            try {
                action()
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                statusError = true
                statusMessage = describeAiError(e, config)
            } finally {
                activeJob = null
            }
        }
    }

    MiuixDialog(
        show = true,
        onDismissRequest = onDismiss,
        title = bridge.text("ai.connection"),
        showAcceptButton = false,
        rejectText = bridge.text("common.close"),
        onReject = onDismiss,
    ) {
        if (!ready) {
            BasicText("正在读取配置…", style = uiText(Ui.textCaption, color = colors.textSecondary))
            return@MiuixDialog
        }
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 500.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BasicText(
                "支持 Ctrl+C / Ctrl+V 或点击输入框右侧粘贴按钮，配置完成后首页将自动生成今日三组歌单与时段歌单。",
                style = uiText(Ui.textCaption, color = colors.textSecondary),
            )

            // ---- 分区一：模型连接 ----
            BasicText("模型连接", style = uiText(Ui.textCaption, bold = true, color = colors.brandAccent))
            DialogTextField(
                value = config.endpoint,
                onValueChange = { config = config.copy(endpoint = it.trim()) },
                label = bridge.text("ai.url"),
                allowPasteButton = true,
                enabled = !busy,
            )
            DialogTextField(
                value = config.model,
                onValueChange = { config = config.copy(model = it.trim()) },
                label = bridge.text("ai.model"),
                allowPasteButton = true,
                enabled = !busy,
            )
            DialogTextField(
                value = config.key,
                onValueChange = { config = config.copy(key = it.trim()) },
                label = "API Key",
                isPassword = true,
                allowPasteButton = true,
                enabled = !busy,
            )

            // ---- 分区二：可选联网与天气 ----
            BasicText("联网与位置（可选）", style = uiText(Ui.textCaption, bold = true, color = colors.brandAccent))
            DialogTextField(
                value = config.search,
                onValueChange = { config = config.copy(search = it.trim()) },
                label = bridge.text("ai.search"),
                allowPasteButton = true,
                enabled = !busy,
            )
            DialogTextField(
                value = config.searchKey,
                onValueChange = { config = config.copy(searchKey = it.trim()) },
                label = bridge.text("ai.searchKey"),
                isPassword = true,
                allowPasteButton = true,
                enabled = !busy,
            )
            DialogTextField(
                value = config.city,
                onValueChange = { config = config.copy(city = it) },
                label = bridge.text("ai.city"),
                allowPasteButton = true,
                enabled = !busy,
            )

            // ---- 分区三：偏好开关 ----
            BasicText("推荐偏好", style = uiText(Ui.textCaption, bold = true, color = colors.brandAccent))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surfaceSunken.copy(alpha = if (colors.dark) 0.55f else 0.50f))
                    .border(1.dp, colors.hairline, RoundedCornerShape(14.dp)),
            ) {
                AiToggleRow(
                    title = bridge.text("ai.exclude"),
                    checked = config.excludeLiked,
                    enabled = !busy,
                    onToggle = { config = config.copy(excludeLiked = !config.excludeLiked) },
                )
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
                AiToggleRow(
                    title = bridge.text("ai.knowledge"),
                    checked = config.knowledgeOnly,
                    enabled = !busy,
                    onToggle = { config = config.copy(knowledgeOnly = !config.knowledgeOnly) },
                )
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
                AiToggleRow(
                    title = bridge.text("ai.phrase"),
                    checked = config.dailyPhrase,
                    enabled = !busy,
                    onToggle = { config = config.copy(dailyPhrase = !config.dailyPhrase) },
                )
            }

            if (statusMessage.isNotBlank()) {
                BasicText(
                    statusMessage,
                    style = uiText(Ui.textCaption, color = if (statusError) colors.danger else colors.hint),
                )
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MiuixButton(
                    text = bridge.text("ai.test"),
                    onClick = {
                        statusError = false
                        statusMessage = "正在测试连接…"
                        runTask {
                            val reply = withContext(Dispatchers.IO) {
                                AiChatProbe.ask(config.endpoint, config.key, config.model, 20000, "", "Reply OK")
                            }
                            statusError = false
                            statusMessage = "连接成功 · HTTP ${reply.httpStatus} · ${reply.elapsedMs} ms · ${reply.text.take(80)}"
                        }
                    },
                    modifier = Modifier.weight(1f),
                    enabled = !busy && config.configured,
                    type = ButtonType.Outlined,
                    cornerRadius = Ui.radiusFull,
                )
                MiuixButton(
                    text = bridge.text("common.save"),
                    onClick = {
                        runTask {
                            withContext(Dispatchers.IO) { AiConfigStore.save(config) }
                            session.configRevision++
                            statusError = false
                            statusMessage = ""
                            onDismiss()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    enabled = !busy && config.configured,
                    cornerRadius = Ui.radiusFull,
                )
            }
        }
    }
}

@Composable
private fun AiToggleRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val colors = Ui.colors
    Row(
        Modifier
            .fillMaxWidth()
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(enabled = enabled, onClick = onToggle)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        BasicText(title, style = uiText(Ui.textCallout, color = colors.textPrimary), modifier = Modifier.weight(1f))
        Glyph(
            name = if (checked) "check_box" else "check_box_outline_blank",
            size = 22.dp,
            color = if (checked) colors.brandAccent else colors.textTertiary,
        )
    }
}

@Composable
internal fun DailyMusicPhrase(b: ControllerBridge, session: DjSession) {
    val account by b.account.state.collectAsState()
    val service = session.service
    val phrase by produceState("", session.configRevision, account.userName, account.sourceAccounts) {
        var day: java.time.LocalDate? = null
        while (true) {
            val today = java.time.LocalDate.now()
            if (today != day) {
                day = today
                value = try {
                    service.phrase(today)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    ""
                }
            }
            delay(60000)
        }
    }
    if (phrase.isNotBlank()) BasicText(phrase, style = uiText(15.sp, color = Ui.colors.textSecondary))
}
