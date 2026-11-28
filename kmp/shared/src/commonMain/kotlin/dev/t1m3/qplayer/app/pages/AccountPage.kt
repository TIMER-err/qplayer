package dev.t1m3.qplayer.app.pages

import dev.t1m3.qplayer.app.components.smoothWheel
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import dev.t1m3.qplayer.app.bridge.SourceAccountRow
import dev.t1m3.qplayer.app.components.ButtonType
import dev.t1m3.qplayer.app.components.CoverImage
import dev.t1m3.qplayer.app.components.GlyphIconButton
import dev.t1m3.qplayer.app.components.MiuixButton
import dev.t1m3.qplayer.app.components.SectionHeader
import dev.t1m3.qplayer.app.components.collectDerived
import dev.t1m3.qplayer.app.design.Glyph
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import dev.t1m3.qplayer.app.dialogs.MiuixDialog
import dev.t1m3.qplayer.app.dialogs.SourceAccountDialog
import dev.t1m3.qplayer.app.pages.detail.swallowTaps
import dev.t1m3.qplayer.app.shell.AppDialog
import dev.t1m3.qplayer.app.shell.PageHost
import dev.t1m3.qplayer.app.shell.RouteHeader
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.verticalScrollBar
import top.yukonga.miuix.kmp.interfaces.ExperimentalScrollBarApi

/**
 * Account route (`AccountPage.qml`): an accent-washed profile hero (avatar, name, VIP /
 * level pills, signature, playlist and liked counts) above one row per source account.
 * A signed-out row signs in directly; a signed-in row opens that source's account sheet.
 */
@OptIn(ExperimentalScrollBarApi::class)
@Composable
fun AccountPage(host: PageHost, modifier: Modifier = Modifier) {
    val bridge = host.bridge
    val account by bridge.account.state.collectDerived { it }
    val playlistCount by bridge.library.state.collectDerived { it.playlistCount }
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var menuRow by remember { mutableStateOf<SourceAccountRow?>(null) }
    var sheetOpen by remember { mutableStateOf(false) }
    var logoutOpen by remember { mutableStateOf(false) }
    var heroHeightPx by remember { mutableIntStateOf(0) }
    var infoHeightPx by remember { mutableIntStateOf(0) }

    fun beginLogin(row: SourceAccountRow) {
        menuRow = row
        scope.launch { if (bridge.account.beginSourceLogin(row.providerId)) host.openDialog(AppDialog.Login) }
    }
    fun openSourceSheet(row: SourceAccountRow) {
        menuRow = row
        sheetOpen = true
    }

    BoxWithConstraints(modifier.fillMaxSize().background(Ui.colors.background).swallowTaps()) {
        val width = maxWidth
        val compact = width < Ui.compactMax
        val gutter = Ui.gutter(width)
        val columnWidth = minOf(Ui.readableMax, (width - gutter * 2).coerceAtLeast(0.dp))
        val avatarSize = if (compact) 88.dp else 112.dp
        val heroY = Ui.headerHeight + Ui.space2
        val heroHeight = with(density) { heroHeightPx.toDp() }
        val infoHeight = with(density) { infoHeightPx.toDp() }
        val infoY = if (compact) avatarSize + Ui.space4 else ((avatarSize - infoHeight) / 2).coerceAtLeast(0.dp)
        val contentY = with(density) { scroll.value.toDp() }
        val colors = Ui.colors

        Box(
            Modifier
                .fillMaxSize()
                .verticalScrollBar(scroll, trackPadding = PaddingValues(bottom = host.bottomContentInset))
                .smoothWheel(scroll).verticalScroll(scroll),
        ) {
            // Accent wash behind the hero, running under the transparent route header.
            Box(
                Modifier.fillMaxWidth().height(heroY + heroHeight + Ui.space10).background(
                    Brush.verticalGradient(
                        0f to colors.accentAlpha(if (colors.dark) 0.30f else 0.16f),
                        0.7f to colors.accentAlpha(if (colors.dark) 0.07f else 0.04f),
                        1f to colors.surfaceAlpha(0f),
                    ),
                ),
            )
            Column(
                Modifier.fillMaxWidth().padding(top = heroY, bottom = Ui.space8 + host.bottomContentInset),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ProfileHero(
                    bridge = bridge,
                    loggedIn = account.loggedIn,
                    userName = account.userName,
                    avatar = account.userAvatar,
                    vipType = account.userVipType,
                    level = account.userLevel,
                    signature = account.userSignature,
                    playlistCount = playlistCount,
                    likedCount = account.likedCount,
                    compact = compact,
                    avatarSize = avatarSize,
                    infoY = infoY,
                    onInfoHeight = { infoHeightPx = it },
                    modifier = Modifier.width(columnWidth).onSizeChanged { heroHeightPx = it.height },
                )
                Spacer(Modifier.height(Ui.space8))
                Column(Modifier.width(columnWidth)) {
                    SectionHeader(title = bridge.text("account.sources"), modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(Ui.space2))
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(Ui.radiusLg))
                            .background(colors.surfaceRaised).padding(vertical = 4.dp),
                    ) {
                        account.sourceAccounts.forEachIndexed { index, row ->
                            SourceRow(
                                bridge = bridge,
                                row = row,
                                separator = index > 0,
                                onOpen = { openSourceSheet(row) },
                                onLogin = { beginLogin(row) },
                            )
                        }
                        if (account.sourceAccounts.isEmpty()) {
                            RowFrame(
                                title = bridge.text("plugin.none.title"),
                                summary = bridge.text("account.sources.empty"),
                                leadingWidth = 22.dp,
                                separator = false,
                                onClick = null,
                                leading = { Glyph("extension_off", size = 22.dp, color = colors.textSecondary) },
                            )
                        }
                    }
                }
            }
        }

        RouteHeader(
            title = bridge.text("account.title"),
            onBack = host::popPage,
            modifier = Modifier.align(Alignment.TopStart),
            titleOpacity = ((contentY - heroY - infoY) / 40.dp).coerceIn(0f, 1f),
            elevated = contentY > heroY + heroHeight - Ui.headerHeight,
        )
    }

    SourceAccountDialog(
        host = host,
        row = menuRow,
        show = sheetOpen,
        onDismiss = { sheetOpen = false },
        onRequestLogin = { menuRow?.let { beginLogin(it) } },
        onRequestLogout = { if (menuRow != null) logoutOpen = true },
    )

    MiuixDialog(
        show = logoutOpen,
        onDismissRequest = { logoutOpen = false },
        title = bridge.text("account.logout"),
        text = menuRow?.let { bridge.text("account.source.logout.confirm", it.sourceName) }.orEmpty(),
        icon = "logout",
        acceptText = bridge.text("account.logout.accept"),
        rejectText = bridge.text("common.cancel"),
        onAccept = { menuRow?.let { bridge.account.logoutSource(it.providerId) } },
    )
}

@Composable
private fun ProfileHero(
    bridge: PlayerBridge,
    loggedIn: Boolean,
    userName: String,
    avatar: String,
    vipType: Int,
    level: Int,
    signature: String,
    playlistCount: Int,
    likedCount: Int,
    compact: Boolean,
    avatarSize: Dp,
    infoY: Dp,
    onInfoHeight: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ui.colors
    val align = if (compact) TextAlign.Center else TextAlign.Start
    val hAlign = if (compact) Alignment.CenterHorizontally else Alignment.Start
    Box(modifier) {
        Box(
            Modifier
                .align(if (compact) Alignment.TopCenter else Alignment.TopStart)
                .size(avatarSize)
                .clip(CircleShape)
                .background(colors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Glyph("person", size = (avatarSize.value * 0.5f).roundToInt().dp, color = colors.accent)
            if (loggedIn && avatar.isNotEmpty()) {
                CoverImage(avatar, Modifier.fillMaxSize(), radius = avatarSize / 2, icon = "person", crop = true)
            }
        }
        Column(
            Modifier
                .padding(start = if (compact) 0.dp else avatarSize + Ui.space6)
                .padding(top = infoY)
                .fillMaxWidth()
                .onSizeChanged { onInfoHeight(it.height) },
            horizontalAlignment = hAlign,
        ) {
            BasicText(
                if (loggedIn) userName.ifEmpty { bridge.text("account.anonymous") } else bridge.text("account.source.signedOut"),
                Modifier.fillMaxWidth(),
                style = uiText(if (compact) Ui.textTitle1 else Ui.textDisplay, bold = true, color = colors.textPrimary)
                    .copy(textAlign = align),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (loggedIn) {
                Spacer(Modifier.height(Ui.space2))
                Row(Modifier.height(26.dp), horizontalArrangement = Arrangement.spacedBy(Ui.space2)) {
                    if (vipType > 0) {
                        Row(
                            Modifier.height(26.dp).clip(CircleShape).background(colors.accent)
                                .padding(start = Ui.space2 + 2.dp, end = Ui.space5 - Ui.space2 - 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Ui.space1),
                        ) {
                            Glyph("workspace_premium", size = 16.dp, color = colors.onAccent)
                            BasicText(bridge.text("account.vip"), style = uiText(Ui.textCaption, bold = true, color = colors.onAccent))
                        }
                    }
                    Box(
                        Modifier.height(26.dp).clip(CircleShape).background(colors.accentSoft)
                            .padding(horizontal = Ui.space5 / 2),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("Lv.$level", style = uiText(Ui.textCaption, bold = true, color = colors.accent))
                    }
                }
            }
            val sigVisible = if (loggedIn) signature.isNotEmpty() else true
            if (sigVisible) {
                Spacer(Modifier.height(Ui.space2))
                BasicText(
                    if (loggedIn) signature else bridge.text("account.hero.signedOutHint"),
                    Modifier.fillMaxWidth(),
                    style = uiText(Ui.textBody, color = colors.textSecondary).copy(textAlign = align),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (loggedIn) {
                Spacer(Modifier.height(Ui.space4))
                Row(Modifier.height(48.dp), horizontalArrangement = Arrangement.spacedBy(Ui.space8)) {
                    Stat(playlistCount.toString(), bridge.text("account.playlists"), compact)
                    Box(Modifier.padding(top = 8.dp).width(1.dp).height(32.dp).background(colors.hairline))
                    Stat(likedCount.toString(), bridge.text("account.liked"), compact)
                }
            }
        }
    }
}

@Composable
private fun Stat(value: String, label: String, compact: Boolean) {
    val colors = Ui.colors
    // QML: a 48-unit item whose label sits at y = number.implicitHeight and overflows it.
    Column(
        Modifier.height(48.dp).wrapContentHeight(Alignment.Top, unbounded = true),
        horizontalAlignment = if (compact) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        BasicText(value, style = uiText(Ui.textTitle1, bold = true, color = colors.textPrimary))
        BasicText(label, style = uiText(Ui.textCaption, color = colors.textSecondary))
    }
}

@Composable
private fun SourceRow(
    bridge: PlayerBridge,
    row: SourceAccountRow,
    separator: Boolean,
    onOpen: () -> Unit,
    onLogin: () -> Unit,
) {
    val colors = Ui.colors
    val title = when {
        row.accountError -> bridge.text("account.source.unavailable")
        row.loggedIn -> row.displayName.ifEmpty { bridge.text("account.anonymous") }
        else -> bridge.text("account.source.signedOut")
    }
    RowFrame(
        title = title,
        summary = row.sourceName,
        leadingWidth = 44.dp,
        separator = separator,
        minHeight = 68.dp,
        onClick = onOpen,
        leading = {
            Box(
                Modifier.size(44.dp).clip(CircleShape)
                    .background(if (row.loggedIn) colors.accentSoft else colors.surfaceSunken),
                contentAlignment = Alignment.Center,
            ) {
                Glyph("person", size = 24.dp, color = if (row.loggedIn) colors.accent else colors.textTertiary)
                if (row.avatarUrl.isNotEmpty()) {
                    CoverImage(row.avatarUrl, Modifier.fillMaxSize(), radius = 22.dp, icon = "person", crop = true)
                }
            }
        },
        trailing = {
            if (row.primary) {
                Box(
                    Modifier.height(24.dp).clip(CircleShape).background(colors.accentSoft).padding(horizontal = Ui.space2),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(bridge.text("account.source.primary"), style = uiText(Ui.textMicro, bold = true, color = colors.accent))
                }
                Spacer(Modifier.width(Ui.space2))
            }
            if (row.loggedIn) {
                GlyphIconButton("more_horiz", onClick = onOpen, modifier = Modifier.offset(x = 8.dp))
            } else {
                MiuixButton(
                    text = bridge.text("account.source.login"),
                    onClick = onLogin,
                    icon = "login",
                    type = ButtonType.FilledTonal,
                    cornerRadius = Ui.radiusFull,
                )
            }
        },
    )
}

/**
 * The SettingRowFrame chrome the account rows use: 16 dp padding, a leading item,
 * textHeadline title + textCallout summary (3 dp apart), trailing controls, the inset
 * radius-16 hover/press pill (140 ms) when clickable, and a hairline separator from the
 * text column to the right padding.
 */
@Composable
private fun RowFrame(
    title: String,
    summary: String,
    leadingWidth: Dp,
    separator: Boolean,
    onClick: (() -> Unit)?,
    minHeight: Dp = 56.dp,
    leading: @Composable () -> Unit,
    trailing: @Composable () -> Unit = {},
) {
    val colors = Ui.colors
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val pressed by source.collectIsPressedAsState()
    val pill by animateColorAsState(
        when {
            onClick == null -> Color.Transparent
            pressed -> colors.surfacePressed
            hovered -> colors.surfaceHover
            else -> Color.Transparent
        },
        tween(Ui.motionFast, easing = Ui.easeEnter),
    )
    val textX = 16.dp + leadingWidth + 14.dp
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .then(
                if (onClick != null) {
                    Modifier.hoverable(source).pointerHoverIcon(PointerIcon.Hand)
                        .clickable(source, indication = null, onClick = onClick)
                } else Modifier,
            ),
    ) {
        Box(
            Modifier.matchParentSize().padding(horizontal = 4.dp, vertical = 2.dp)
                .clip(RoundedCornerShape(Ui.radiusLg - 4.dp)).background(pill),
        )
        if (separator) {
            Box(Modifier.padding(start = textX, end = 16.dp).fillMaxWidth().height(1.dp).background(colors.hairline))
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = minHeight).padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(leadingWidth), contentAlignment = Alignment.Center) { leading() }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                BasicText(title, style = uiText(Ui.textHeadline, color = colors.textPrimary))
                if (summary.isNotEmpty()) {
                    BasicText(summary, style = uiText(Ui.textCallout, color = colors.textSecondary))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(16.dp))
                trailing()
            }
        }
    }
}
