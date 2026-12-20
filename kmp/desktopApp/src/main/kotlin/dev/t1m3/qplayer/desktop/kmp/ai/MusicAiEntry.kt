package dev.t1m3.qplayer.desktop.kmp.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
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
    var original by remember { mutableStateOf<AiConfig?>(null) }
    var saveError by remember { mutableStateOf("") }
    var testJob by remember { mutableStateOf<Job?>(null) }
    var testResult by remember { mutableStateOf<AiChatProbe.Result?>(null) }
    var saving by remember { mutableStateOf(false) }
    val dirty = original?.let { it != config } == true
    val busy = saving || testJob != null

    fun updateConnection(updated: AiConfig) {
        config = updated
        saveError = ""
        testResult = null
    }

    LaunchedEffect(Unit) {
        try {
            config = withContext(Dispatchers.IO) { AiConfigStore.read() }
            original = config
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            saveError = bridge.text("ai.readError")
        }
    }

    fun saveAndClose() {
        if (saving) return
        if (original == config || original == null) {
            onDismiss()
            return
        }
        testJob?.cancel()
        saving = true
        saveError = ""
        val draft = config
        scope.launch {
            try {
                withContext(Dispatchers.IO) { AiConfigStore.save(draft) }
                session.configRevision++
                onDismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (_: IllegalArgumentException) {
                saveError = bridge.text("ai.invalidUrl")
            } catch (_: Exception) {
                saveError = bridge.text("ai.saveError")
            } finally {
                saving = false
            }
        }
    }

    MiuixDialog(
        show = true,
        onDismissRequest = ::saveAndClose,
        title = bridge.text("ai.connection"),
        footerNotice = saveError,
        showAcceptButton = dirty,
        acceptText = bridge.text(if (saving) "ai.saving" else "ai.saveAndClose"),
        rejectText = bridge.text(if (dirty) "common.cancel" else "common.close"),
        closeOnScrim = !dirty,
        maxHeightFraction = 0.9f,
        onReject = { if (!saving) original?.let { config = it } },
    ) {
        if (original == null) {
            if (saveError.isEmpty()) {
                BasicText(bridge.text("ai.loading"), style = uiText(Ui.textCaption, color = colors.textSecondary))
            }
            return@MiuixDialog
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            DialogTextField(
                value = config.endpoint,
                onValueChange = { updateConnection(config.copy(endpoint = it.trim())) },
                label = bridge.text("ai.url"),
                allowPasteButton = true,
                enabled = !busy,
            )
            DialogTextField(
                value = config.model,
                onValueChange = { updateConnection(config.copy(model = it.trim())) },
                label = bridge.text("ai.model"),
                allowPasteButton = true,
                enabled = !busy,
            )
            DialogTextField(
                value = config.key,
                onValueChange = { updateConnection(config.copy(key = it.trim())) },
                label = bridge.text("ai.optionalKey"),
                isPassword = true,
                allowPasteButton = true,
                enabled = !busy,
            )
            MiuixButton(
                text = bridge.text(if (testJob == null) "ai.test" else "ai.testing"),
                onClick = {
                    val draft = try {
                        config.normalized()
                    } catch (_: IllegalArgumentException) {
                        saveError = bridge.text("ai.invalidUrl")
                        return@MiuixButton
                    }
                    saveError = ""
                    testResult = null
                    testJob = scope.launch {
                        try {
                            testResult = withContext(Dispatchers.IO) {
                                AiChatProbe.ask(draft.endpoint, draft.key, draft.model, 20000, "", "Reply OK")
                            }
                        } finally {
                            testJob = null
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy && config.configured,
                type = ButtonType.Outlined,
            )
            testResult?.let { reply ->
                BasicText(
                    if (reply.ok) bridge.text("ai.testOk", reply.elapsedMs, reply.text.take(80))
                    else bridge.text("ai.testError", reply.text.lineSequence().first().take(160)),
                    style = uiText(Ui.textCaption, color = if (reply.ok) colors.hint else colors.danger),
                )
            }

            BasicText(bridge.text("ai.optionalServices"), style = uiText(Ui.textCaption, bold = true, color = colors.brandAccent))
            DialogTextField(
                value = config.search,
                onValueChange = {
                    config = config.copy(search = it.trim())
                    saveError = ""
                },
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

            BasicText(bridge.text("ai.recommendationPreferences"), style = uiText(Ui.textCaption, bold = true, color = colors.brandAccent))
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
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() })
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
