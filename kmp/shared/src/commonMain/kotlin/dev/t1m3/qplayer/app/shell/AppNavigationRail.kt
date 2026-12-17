package dev.t1m3.qplayer.app.shell

import dev.t1m3.qplayer.app.components.CoverImage
import dev.t1m3.qplayer.app.components.ScrollBarBox
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.t1m3.qplayer.app.bridge.AccountState
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.playbackGlass
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.resources.Res
import dev.t1m3.qplayer.app.resources.app_icon
import org.jetbrains.compose.resources.painterResource
import top.yukonga.miuix.kmp.blur.Backdrop

/** Row pitch of every rail list. */
private val PITCH = 48.dp

/**
 * Wide-layout sidebar (`AppNavigationRail.qml`):
 * - Desktop: collapses/expands manually via the top toggle button into a soft-cornered drawer;
 *   places "AI 对话" directly under "我的"; bottom row mirrors Claude's footer (left NetEase
 *   avatar, right monochrome black/white pill button for "设置").
 * - Mobile / tablet: responsive narrow/wide rail.
 */
@Composable
fun AppNavigationRail(
    nav: ShellNavigator,
    actions: AppActions,
    items: List<NavItem>,
    expanded: Boolean,
    topInset: Dp,
    bottomInset: Dp,
    modifier: Modifier = Modifier,
    glass: Backdrop? = null,
    desktopBackdrop: Boolean = false,
    expandProgress: Float = if (expanded) 1f else 0f,
    overlayDrawer: Boolean = false,
    onToggleExpand: (() -> Unit)? = null,
) {
    val bridge = nav.bridge
    val colors = Ui.colors
    val system by bridge.system.state.collectAsState()
    val settings by bridge.settings.state.collectAsState()
    val account by bridge.account.state.collectAsState()
    val hostWindow = system.hostWindow.available
    val hasAiChat = LocalAiDjPage.current != null
    val overlay = nav.currentOverlay
    val t = expandProgress.coerceIn(0f, 1f)

    val isMaximized = !system.isDesktop || system.hostWindow.maximized || system.hostWindow.fullscreen
    val visibleRootItems = if (isMaximized) items else items.take(5)
    val showAiChat = hasAiChat && (isMaximized || visibleRootItems.size < 5)
    val visiblePrimaryCount = visibleRootItems.size + if (showAiChat) 1 else 0
    val visibleTools = if (isMaximized) {
        actions.items
    } else {
        actions.items.take((5 - visiblePrimaryCount).coerceAtLeast(0))
    }
    val showDesktopLyric = actions.desktopLyricAvailable && isMaximized

    val brandHeight = when {
        hostWindow && onToggleExpand != null -> topInset + 50.dp
        hostWindow -> topInset + 8.dp
        else -> topInset + 64.dp
    }
    // Collapsed holds the settings icon above the avatar; expanded, the account row and settings pill.
    val desktopBottomAreaHeight = 104.dp
    val footerHeight = if (system.isDesktop) {
        (if (showDesktopLyric) PITCH else 0.dp) + desktopBottomAreaHeight + 10.dp
    } else {
        (if (actions.desktopLyricAvailable) 48.dp else 0.dp) + 48.dp * 2 + 16.dp
    }

    val drawerCorner = if (overlayDrawer) (22f * t).dp else 0.dp
    val drawerShape = RoundedCornerShape(topEnd = drawerCorner, bottomEnd = drawerCorner)
    val unifiedBg = lerp(colors.background, colors.sidebar, t)
    val elevation = if (system.isDesktop && overlayDrawer) (14f * t).dp else 0.dp

    val containerSurface = when {
        desktopBackdrop -> Modifier
        glass != null -> Modifier.playbackGlass(glass, RoundedCornerShape(14.dp), corner = 14.dp)
        system.isDesktop -> Modifier
            .shadow(elevation, drawerShape, clip = false, ambientColor = Color(0x28000000), spotColor = Color(0x28000000))
            .clip(drawerShape)
            .background(unifiedBg)
        else -> Modifier.background(colors.sidebar)
    }

    BoxWithConstraints(modifier.fillMaxHeight().then(containerSurface)) {
        val railWidth = maxWidth
        val hairlineAlpha = if (system.isDesktop) t * 0.7f else 1f
        if (hairlineAlpha > 0.01f) {
            Box(
                Modifier
                    .offset(x = railWidth - 1.dp)
                    .width(1.dp)
                    .fillMaxHeight()
                    .graphicsLayer { alpha = hairlineAlpha }
                    .background(colors.hairline),
            )
        }

        // ---- top bar (desktop manual collapse/expand button or non-desktop brand) ----
        if (hostWindow && onToggleExpand != null) {
            val toggleSize = 38.dp
            val collapsedToggleX = (railWidth - toggleSize) / 2
            val expandedToggleX = (railWidth - toggleSize - 12.dp).coerceAtLeast(12.dp)
            val toggleX = collapsedToggleX + (expandedToggleX - collapsedToggleX) * t
            val toggleY = topInset + 6.dp

            if (t > 0.35f) {
                BasicText(
                    text = "QPlayer",
                    style = uiText(Ui.textTitle2, bold = true, color = colors.textPrimary),
                    softWrap = false,
                    maxLines = 1,
                    modifier = Modifier
                        .offset(x = 22.dp, y = topInset + 13.dp)
                        .graphicsLayer { alpha = ((t - 0.35f) / 0.65f).coerceIn(0f, 1f) },
                )
            }
            SidebarToggleButton(
                expanded = expanded,
                expandProgress = t,
                onClick = onToggleExpand,
                modifier = Modifier.offset(x = toggleX, y = toggleY).size(toggleSize),
            )
        } else if (!hostWindow) {
            val logoX = if (expanded) 24.dp else (railWidth - 32.dp) / 2
            Image(
                painter = painterResource(Res.drawable.app_icon),
                contentDescription = null,
                modifier = Modifier.offset(x = logoX, y = topInset + 16.dp).size(32.dp),
            )
            if (t > 0.35f) {
                var labelHeight by remember { mutableIntStateOf(0) }
                val density = LocalDensity.current
                BasicText(
                    text = "QPlayer",
                    style = uiText(Ui.textTitle2, bold = true, color = colors.textPrimary),
                    softWrap = false,
                    maxLines = 1,
                    modifier = Modifier
                        .onSizeChanged { labelHeight = it.height }
                        .offset(
                            x = logoX + 32.dp + 12.dp,
                            y = topInset + 16.dp + (32.dp - with(density) { labelHeight.toDp() }) / 2,
                        )
                        .graphicsLayer { alpha = ((t - 0.35f) / 0.65f).coerceIn(0f, 1f) },
                )
            }
        }

        // ---- scrolling destinations ------------------------------------------------
        val scrollHeight = (maxHeight - footerHeight - bottomInset - brandHeight).coerceAtLeast(0.dp)
        val scroll = rememberScrollState()
        val rootCount = visibleRootItems.size
        val primaryCount = visiblePrimaryCount
        val tools = visibleTools
        val showToolsSection = tools.isNotEmpty()
        val labelHeight = if (showToolsSection) (17f + 19f * t).dp else 0.dp
        val rootListY = 4.dp
        val labelY = rootListY + PITCH * primaryCount + if (showToolsSection) 8.dp else 0.dp
        val toolListY = labelY + labelHeight
        val contentHeight = PITCH * primaryCount + labelHeight + PITCH * tools.size + 12.dp

        ScrollBarBox(
            state = scroll,
            modifier = Modifier.offset(y = brandHeight).width(railWidth).height(scrollHeight),
        ) {
            Box(Modifier.fillMaxWidth().height(contentHeight)) {
                val selectionIndex = when {
                    overlay == null -> if (nav.nextPage in 0 until rootCount) nav.nextPage else -1
                    showAiChat && overlay == RouteType.AiDj -> rootCount
                    else -> tools.indexOfFirst { it.route != null && it.route == overlay }
                        .let { if (it >= 0) primaryCount + it else -1 }
                }
                val shown = remember { IntArray(1) }
                if (selectionIndex >= 0) shown[0] = selectionIndex
                val shownIndex = shown[0].coerceIn(0, (primaryCount + tools.size - 1).coerceAtLeast(0))
                val targetY = if (shownIndex < primaryCount) {
                    rootListY + PITCH * shownIndex + 2.dp
                } else {
                    toolListY + PITCH * (shownIndex - primaryCount) + 2.dp
                }
                val pillY by animateDpAsState(targetY, tween(160, easing = Ui.easeEnter))
                val pillAlpha by animateFloatAsState(
                    if (selectionIndex >= 0) 1f else 0f,
                    tween(140, easing = Ui.easeEnter),
                )
                val collapsedPillW = 46.dp
                val expandedPillW = (railWidth - 24.dp).coerceAtLeast(collapsedPillW)
                val pillWidth = collapsedPillW + (expandedPillW - collapsedPillW) * t
                val collapsedPillX = (railWidth - collapsedPillW) / 2
                val pillX = collapsedPillX + (12.dp - collapsedPillX) * t
                if (pillAlpha > 0.01f) {
                    Box(
                        Modifier
                            .offset(x = pillX, y = pillY)
                            .size(pillWidth.coerceAtLeast(0.dp), 42.dp)
                            .graphicsLayer { alpha = pillAlpha }
                            .clip(CircleShape)
                            .background(if (system.isDesktop) sidebarSelectedFill(colors.dark) else colors.accentSoft),
                    )
                }

                visibleRootItems.forEachIndexed { index, item ->
                    SidebarItem(
                        icon = item.icon,
                        text = item.text,
                        selected = overlay == null && nav.nextPage == index,
                        expanded = expanded,
                        monochrome = system.isDesktop,
                        pillDrawnByParent = true,
                        expandProgress = t,
                        onClick = { nav.switchToIndex(index) },
                        modifier = Modifier.offset(y = rootListY + PITCH * index),
                    )
                }

                // 「AI 对话」固定放在「我的」正下方
                if (showAiChat) {
                    SidebarItem(
                        icon = "chat_bubble_outline",
                        text = "AI 对话",
                        selected = overlay == RouteType.AiDj,
                        expanded = expanded,
                        monochrome = system.isDesktop,
                        pillDrawnByParent = true,
                        expandProgress = t,
                        onClick = { nav.replacePage(RouteType.AiDj) },
                        modifier = Modifier.offset(y = rootListY + PITCH * rootCount),
                    )
                }

                if (showToolsSection) {
                    if (t > 0.45f) {
                        BasicText(
                            text = bridge.text("nav.moreSection"),
                            style = uiText(Ui.textCaption, bold = true, color = colors.textTertiary),
                            softWrap = false,
                            maxLines = 1,
                            modifier = Modifier
                                .offset(x = 26.dp, y = labelY + 12.dp)
                                .graphicsLayer { alpha = ((t - 0.45f) / 0.55f).coerceIn(0f, 1f) },
                        )
                    } else {
                        Box(
                            Modifier
                                .offset(x = 22.dp, y = labelY + 8.dp)
                                .size((railWidth - 44.dp).coerceAtLeast(0.dp), 1.dp)
                                .graphicsLayer { alpha = (1f - t / 0.45f).coerceIn(0f, 1f) * 0.6f }
                                .background(colors.hairline),
                        )
                    }

                    tools.forEachIndexed { index, tool ->
                        SidebarItem(
                            icon = tool.icon,
                            text = tool.text,
                            selected = tool.route != null && overlay == tool.route,
                            expanded = expanded,
                            monochrome = system.isDesktop,
                            pillDrawnByParent = true,
                            expandProgress = t,
                            onClick = { nav.runAppAction(tool) },
                            modifier = Modifier.offset(y = toolListY + PITCH * index),
                        )
                    }
                }
            }
        }

        // ---- pinned footer -----------------------------------------------------------
        Box(
            Modifier.offset(y = maxHeight - footerHeight - bottomInset)
                .width(railWidth).height(footerHeight),
        ) {
            Box(
                Modifier.offset(x = 18.dp)
                    .size((railWidth - 36.dp).coerceAtLeast(0.dp), 1.dp)
                    .graphicsLayer { alpha = 0.45f }
                    .background(colors.hairline),
            )
            var y = 6.dp
            if (showDesktopLyric) {
                SidebarItem(
                    icon = actions.desktopLyricItem.icon,
                    text = actions.desktopLyricItem.text,
                    selected = settings.bool("desktopLyricEnabled"),
                    expanded = expanded,
                    monochrome = system.isDesktop,
                    expandProgress = t,
                    onClick = { nav.runAppAction(actions.desktopLyricItem) },
                    modifier = Modifier.offset(y = y),
                )
                y += PITCH
            }
            if (system.isDesktop) {
                DesktopClaudeFooter(
                    account = account,
                    accountLabel = actions.accountItem.text,
                    expandProgress = t,
                    settingsLabel = actions.settingsItem.text,
                    onAccountClick = { nav.runAppAction(actions.accountItem) },
                    onSettingsClick = { nav.runAppAction(actions.settingsItem) },
                    modifier = Modifier
                        .offset(y = y)
                        .width(railWidth)
                        .height(desktopBottomAreaHeight),
                )
            } else {
                SidebarItem(
                    icon = actions.accountItem.icon,
                    text = actions.accountItem.text,
                    selected = overlay == RouteType.Account,
                    expanded = expanded,
                    monochrome = false,
                    expandProgress = t,
                    onClick = { nav.runAppAction(actions.accountItem) },
                    modifier = Modifier.offset(y = y),
                )
                SidebarItem(
                    icon = actions.settingsItem.icon,
                    text = actions.settingsItem.text,
                    selected = overlay == RouteType.Settings || overlay == RouteType.PluginSettings,
                    expanded = expanded,
                    monochrome = false,
                    expandProgress = t,
                    onClick = { nav.runAppAction(actions.settingsItem) },
                    modifier = Modifier.offset(y = y + PITCH),
                )
            }
        }
    }
}

/** 侧边栏顶部手动展开/收起图标按钮（Claude 风格侧栏图标）。 */
@Composable
private fun SidebarToggleButton(
    expanded: Boolean,
    expandProgress: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ui.colors
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val strokeColor = if (hovered) colors.textPrimary else colors.textSecondary
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (hovered) colors.surfaceHover else Color.Transparent)
            .hoverable(hover)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(18.dp)) {
            val strokeW = 1.6.dp.toPx()
            val inset = strokeW / 2f
            val w = size.width - strokeW
            val h = size.height - strokeW
            val r = 3.5.dp.toPx()
            drawRoundRect(
                color = strokeColor,
                topLeft = Offset(inset, inset),
                size = Size(w, h),
                cornerRadius = CornerRadius(r, r),
                style = Stroke(width = strokeW),
            )
            val dividerX = inset + w * (0.28f + 0.08f * expandProgress.coerceIn(0f, 1f))
            drawLine(
                color = strokeColor,
                start = Offset(dividerX, inset),
                end = Offset(dividerX, inset + h),
                strokeWidth = strokeW,
                cap = StrokeCap.Round,
            )
            // 内部小箭头指示收起或展开方向
            val midY = size.height / 2f
            val arrowX = inset + w * 0.68f
            val dx = 2.2.dp.toPx()
            val dy = 2.4.dp.toPx()
            if (expanded) {
                drawLine(strokeColor, Offset(arrowX + dx * 0.6f, midY - dy), Offset(arrowX - dx * 0.6f, midY), strokeW, StrokeCap.Round)
                drawLine(strokeColor, Offset(arrowX - dx * 0.6f, midY), Offset(arrowX + dx * 0.6f, midY + dy), strokeW, StrokeCap.Round)
            } else {
                drawLine(strokeColor, Offset(arrowX - dx * 0.6f, midY - dy), Offset(arrowX + dx * 0.6f, midY), strokeW, StrokeCap.Round)
                drawLine(strokeColor, Offset(arrowX + dx * 0.6f, midY), Offset(arrowX - dx * 0.6f, midY + dy), strokeW, StrokeCap.Round)
            }
        }
    }
}

/**
 * 桌面端侧边栏最底部区域：
 * - 收起态：仅居中显示略微缩小的圆形网易云头像，不显示设置按钮；
 * - 展开态：上方为略微缩小的圆形头像 + 用户名，最底部为全宽平铺的高对比黑色「设置」按钮（深色模式白底黑字）。
 */
@Composable
private fun DesktopClaudeFooter(
    account: AccountState,
    accountLabel: String,
    expandProgress: Float,
    settingsLabel: String,
    onAccountClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ui.colors
    val pillBg = if (colors.dark) Color(0xFFF4F2EC) else Color(0xFF141413)
    val pillFg = if (colors.dark) Color(0xFF141413) else Color(0xFFFFFFFF)
    val avatarFallbackBg = Color(0xFFD97757)
    val t = expandProgress.coerceIn(0f, 1f)

    Box(modifier, contentAlignment = Alignment.Center) {
        if (t > 0.45f) {
            val alpha = ((t - 0.45f) / 0.55f).coerceIn(0f, 1f)
            val accountHover = remember { MutableInteractionSource() }
            val accountHovered by accountHover.collectIsHoveredAsState()
            val settingsHover = remember { MutableInteractionSource() }
            val settingsHovered by settingsHover.collectIsHoveredAsState()

            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .graphicsLayer { this.alpha = alpha },
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 上方：略缩小的头像 + 名称
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (accountHovered) colors.surfaceHover else Color.Transparent)
                        .hoverable(accountHover)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(interactionSource = accountHover, indication = null, onClick = onAccountClick)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    NeteaseAvatarCircle(
                        account = account,
                        size = 28.dp,
                        fallbackBg = avatarFallbackBg,
                        onClick = onAccountClick,
                    )
                    BasicText(
                        text = account.userName.trim().ifBlank { accountLabel },
                        modifier = Modifier.weight(1f),
                        style = uiText(13.5.sp, bold = true, color = colors.textPrimary),
                        maxLines = 1,
                        softWrap = false,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }

                // 最底部：全宽平铺黑色「设置」按钮（深色模式白底黑字）
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .clip(CircleShape)
                        .background(if (settingsHovered) pillBg.copy(alpha = 0.88f) else pillBg)
                        .hoverable(settingsHover)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(interactionSource = settingsHover, indication = null, onClick = onSettingsClick),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                ) {
                    Glyph("settings", size = 16.dp, color = pillFg)
                    BasicText(
                        text = settingsLabel,
                        style = uiText(Ui.textCallout, bold = true, color = pillFg),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        } else {
            val alpha = (1f - t / 0.45f).coerceIn(0f, 1f)
            val settingsHover = remember { MutableInteractionSource() }
            val settingsHovered by settingsHover.collectIsHoveredAsState()
            Column(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { this.alpha = alpha },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
            ) {
                // Settings stays one click away without expanding the rail.
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (settingsHovered) colors.surfaceHover else Color.Transparent)
                        .hoverable(settingsHover)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(interactionSource = settingsHover, indication = null, onClick = onSettingsClick)
                        .semantics { contentDescription = settingsLabel; role = Role.Button },
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph("settings", size = 20.dp, color = if (settingsHovered) colors.textPrimary else colors.textSecondary)
                }
                NeteaseAvatarCircle(
                    account = account,
                    size = 30.dp,
                    fallbackBg = avatarFallbackBg,
                    onClick = onAccountClick,
                )
            }
        }
    }
}

@Composable
private fun NeteaseAvatarCircle(
    account: AccountState,
    size: Dp,
    fallbackBg: Color,
    onClick: () -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val initial = account.userName.trim().firstOrNull()?.uppercaseChar()?.toString().orEmpty()
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (hovered) fallbackBg.copy(alpha = 0.88f) else fallbackBg)
            .hoverable(hover)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (account.userAvatar.isNotBlank()) {
            CoverImage(
                source = account.userAvatar,
                modifier = Modifier.fillMaxSize(),
                radius = size / 2,
                icon = "person",
                crop = true,
            )
        } else if (initial.isNotEmpty()) {
            BasicText(
                text = initial,
                style = uiText(15.sp, bold = true, color = Color.White),
            )
        } else {
            Glyph("person", size = size * 0.52f, color = Color.White)
        }
    }
}
