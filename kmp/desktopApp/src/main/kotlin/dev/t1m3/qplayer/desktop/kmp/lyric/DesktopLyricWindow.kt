package dev.t1m3.qplayer.desktop.kmp.lyric

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import dev.nucleusframework.application.DecoratedWindow
import dev.nucleusframework.application.NucleusApplicationScope
import dev.nucleusframework.window.WindowBackground
import dev.nucleusframework.window.styling.DecoratedWindowColors
import dev.nucleusframework.window.styling.DecoratedWindowMetrics
import dev.nucleusframework.window.styling.DecoratedWindowStyle
import dev.nucleusframework.window.styling.LocalDecoratedWindowStyle
import dev.nucleusframework.window.tao.TaoMonitors
import dev.nucleusframework.window.tao.TaoWindow
import dev.t1m3.qplayer.app.ControllerBridge
import dev.t1m3.qplayer.app.QPlayerTheme
import dev.t1m3.qplayer.app.bridge.SettingsState
import dev.t1m3.qplayer.app.desktoplyric.DESKTOP_LYRIC_HEIGHT
import dev.t1m3.qplayer.app.desktoplyric.DESKTOP_LYRIC_WIDTH
import dev.t1m3.qplayer.app.desktoplyric.DesktopLyric
import dev.t1m3.qplayer.bridge.ControllerLock
import dev.t1m3.qplayer.settings.SettingsCatalog
import dev.t1m3.qplayer.settings.SettingsCore
import dev.t1m3.qplayer.settings.SettingsStore
import dev.t1m3.qplayer.util.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.ThemeController

private const val ENABLED_KEY = "desktopLyricEnabled"
private const val X_KEY = "desktopLyricX"
private const val Y_KEY = "desktopLyricY"
private const val FONT_SIZE_KEY = "desktopLyricFontSize"
private const val FONT_WEIGHT_KEY = "desktopLyricFontWeight"
private const val SHADOW_KEY = "desktopLyricShadow"
private const val OUTLINE_KEY = "desktopLyricOutline"

private const val MIN_SCALE_PERCENT = 70
private const val MAX_SCALE_PERCENT = 160

/** Square in the bottom-right corner (dp) that resizes instead of moving. */
private const val RESIZE_GRIP_DP = 20

/** Default placement: centred on the primary monitor, bottom edge this far above the screen bottom (px). */
private const val DEFAULT_BOTTOM_GAP_PX = 96

/** Seed when no cover has been analysed yet (QPlayerTheme's Material baseline purple). */
private const val DEFAULT_SEED = 0xFF6750A4.toInt()

/** Pointer polling period while locked on platforms without an input region. */
private const val CURSOR_POLL_MS = 16L

/** Screen sampling period of the contrast colour scheme. */
private const val CONTRAST_SAMPLE_MS = 400L

/** Control hit rects in design units (`DesktopLyricWindow.isControlPoint` / `isUnlockPoint`). */
private fun isControlPoint(x: Float, y: Float): Boolean {
    val top = y >= 10f && y < 58f && ((x >= 10f && x < 58f) || (x >= 848f && x < 894f))
    val bottom = y >= 122f && y < 170f && ((x >= 10f && x < 138f) || (x >= 848f && x < 894f))
    return top || bottom
}

private fun isUnlockPoint(x: Float, y: Float): Boolean = x >= 848f && x < 894f && y >= 122f && y < 170f

private fun lyricSize(widthDp: Float) = DpSize(widthDp.dp, (widthDp * DESKTOP_LYRIC_HEIGHT / DESKTOP_LYRIC_WIDTH).dp)

private fun SettingsState.boolOr(key: String, default: Boolean) = if (has(key)) bool(key) else default

/** No border, no clear colour: everything visible is drawn by [DesktopLyric]. */
private val TransparentWindowStyle = DecoratedWindowStyle(
    DecoratedWindowColors(Color.Transparent, Color.Transparent, Color.Transparent),
    DecoratedWindowMetrics(0.dp),
)

/** How the locked window keeps its unlock button clickable while every other pixel passes clicks through. */
private enum class Passthrough {
    /**
     * Not known until the native window exists (an instant after creation). Not click-through
     * meanwhile, so Nucleus never empties an X11 input region the window is about to shape.
     */
    Pending,
    /** X11: the input region is the unlock rect alone. */
    InputRegion,
    /** Windows / macOS: whole-window click-through, lifted while the polled pointer is over the unlock rect. */
    Polling,
    /** No way to keep the button: the whole window passes clicks through (unlock from settings). */
    WholeWindow,
}

/**
 * The floating desktop-lyrics window (the old `DesktopLyricWindow`): transparent, frameless,
 * always on top, kept out of the task switcher, created on the first enable and shown while
 * `desktopLyricEnabled` is on.
 *
 * - Size: the 900:180 design scaled to `desktopLyricScale` (70–160 %). The bottom-right 20 dp
 *   grip resizes it live and writes the setting on release.
 * - Position: `desktopLyricX` / `desktopLyricY` (physical px) in [store], clamped and snapped
 *   onto the current monitors; centred above the primary screen's bottom by default. Dragging
 *   anywhere outside the controls moves it, clamped to the work area under the pointer, and
 *   on release snaps flush to edges within 24 px and persists.
 * - Locked (`desktopLyricMousePassthrough`): clicks pass through everything but the unlock
 *   button; see [Passthrough].
 * - Palette: the cover seed's Monet scheme, light or dark per `desktopLyricColorScheme`
 *   (follow app, light, dark, or the contrast of the screen behind it, sampled on Windows),
 *   published through [host] for the bridge's [dev.t1m3.qplayer.app.bridge.DesktopLyricState].
 *
 * Native Wayland cannot place windows, so the window forces an X11 (XWayland) surface; without
 * one it disables desktop lyrics, as the old host did.
 */
@Composable
fun NucleusApplicationScope.DesktopLyricWindow(
    bridge: ControllerBridge,
    store: SettingsStore,
    host: DesktopLyricHost,
) {
    val lyric = bridge.desktopLyric ?: return
    val settings by bridge.settings.state.collectAsState()
    val enabled = settings.bool(ENABLED_KEY)
    var created by remember { mutableStateOf(false) }
    LaunchedEffect(enabled) { if (enabled) created = true }
    if (!created) return

    val scalePercent = settings.int(SettingsCatalog.DESKTOP_LYRIC_SCALE_KEY, 100)
        .coerceIn(MIN_SCALE_PERCENT, MAX_SCALE_PERCENT)
    // Width (dp) the grip set; kept after release until the setting catches up.
    var gripWidth by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(scalePercent) { gripWidth = null }
    val widthDp = gripWidth ?: (DESKTOP_LYRIC_WIDTH * scalePercent / 100f)
    val currentWidth by rememberUpdatedState(widthDp)
    val windowState = rememberWindowState(
        position = remember { initialPosition(store, widthDp) },
        size = lyricSize(widthDp),
    )
    LaunchedEffect(widthDp) { windowState.size = lyricSize(widthDp) }

    val locked = settings.bool(SettingsCatalog.DESKTOP_LYRIC_LOCKED_KEY)
    val currentLocked by rememberUpdatedState(locked)
    var frame by remember { mutableStateOf<LyricWindowFrame?>(null) }
    var passthrough by remember { mutableStateOf(Passthrough.Pending) }
    var polledOverUnlock by remember { mutableStateOf(false) }
    val clickThrough = locked && when (passthrough) {
        Passthrough.InputRegion -> false
        Passthrough.Polling -> !polledOverUnlock
        Passthrough.Pending -> false
        Passthrough.WholeWindow -> true
    }
    // Pointer position in design units, null while outside the window.
    var cursor by remember { mutableStateOf<Offset?>(null) }
    var sizePx by remember { mutableStateOf(IntSize.Zero) }
    val unlockHovered = locked && cursor?.let { isUnlockPoint(it.x, it.y) } == true
    val pointerInside = cursor != null
    // A hidden window gets no exit event.
    LaunchedEffect(enabled) { if (!enabled) cursor = null }
    LaunchedEffect(pointerInside) { host.update { it.copy(pointerInside = pointerInside) } }

    var luminance by remember { mutableFloatStateOf(0.4f) }
    val colorScheme = settings.int(SettingsCatalog.DESKTOP_LYRIC_COLOR_SCHEME_KEY, SettingsCatalog.MODE_SYSTEM)
    val dark = when (colorScheme) {
        SettingsCatalog.MODE_LIGHT -> false
        SettingsCatalog.MODE_DARK -> true
        // Dark background → the dark scheme's light-toned roles, and vice versa.
        SettingsCatalog.MODE_CONTRAST -> luminance < 0.5f
        else -> settings.resolvedDark
    }
    val seed = settings.appearance.seedArgb ?: DEFAULT_SEED
    val sungColor = settings.string(SettingsCatalog.DESKTOP_LYRIC_SUNG_COLOR_KEY)
    val unsungColor = settings.string(SettingsCatalog.DESKTOP_LYRIC_UNSUNG_COLOR_KEY)
    val scheme = remember(seed, dark) {
        ThemeController(
            colorSchemeMode = if (dark) ColorSchemeMode.MonetDark else ColorSchemeMode.MonetLight,
            keyColor = Color(seed),
        )
    }.currentColors()
    val palette = remember(scheme, dark, sungColor, unsungColor) {
        DesktopLyricPalette.of(scheme, dark, sungColor, unsungColor)
    }
    LaunchedEffect(palette) {
        host.update {
            it.copy(
                surfaceColor = palette.surface,
                outlineColor = palette.outline,
                primaryColor = palette.primary,
                secondaryContainerColor = palette.secondaryContainer,
                onSecondaryContainerColor = palette.onSecondaryContainer,
                onSurfaceVariantColor = palette.onSurfaceVariant,
            )
        }
    }
    val fontFamily = remember(settings) {
        synchronized(ControllerLock.MONITOR) { bridge.settingsCore.fontFamilyFor(SettingsCore.DESKTOP_LYRIC_FONT_KEY) }
    }
    val look = DesktopLyricLook(
        fontFamily = fontFamily,
        fontSize = settings.int(FONT_SIZE_KEY, 26),
        fontWeight = settings.int(FONT_WEIGHT_KEY, 2),
        shadow = settings.boolOr(SHADOW_KEY, true),
        outline = settings.boolOr(OUTLINE_KEY, true),
    )
    val idleOpacity = settings.int(SettingsCatalog.DESKTOP_LYRIC_IDLE_OPACITY_KEY, 45) / 100f
    val idleText = remember { bridge.text("player.idle") }

    CompositionLocalProvider(LocalDecoratedWindowStyle provides TransparentWindowStyle) {
        DecoratedWindow(
            onCloseRequest = lyric::closeDesktopLyric,
            state = windowState,
            visible = enabled,
            title = "QPlayer Lyrics",
            resizable = false,
            minimizable = false,
            maximizable = false,
            focusable = false,
            alwaysOnTop = true,
            undecorated = true,
            hiddenFromDock = true,
            minimumSize = lyricSize(DESKTOP_LYRIC_WIDTH * MIN_SCALE_PERCENT / 100f),
            transparent = true,
            clickThrough = clickThrough,
            forceX11 = true,
        ) {
            WindowBackground(Color.Transparent)
            val tao = nucleusWindow.unsafe.taoWindow
            LaunchedEffect(tao) {
                if (tao == null) return@LaunchedEffect
                if (!tao.canPlaceOnScreen) {
                    Logger.warn(
                        "desktop lyrics disabled: native Wayland cannot move or persist an undecorated " +
                            "window and no XWayland surface was available",
                    )
                    bridge.settings.setValue(ENABLED_KEY, false)
                    return@LaunchedEffect
                }
                val window = LyricWindowFrame(tao)
                passthrough = when (LyricOs.current) {
                    LyricOs.Linux ->
                        if (tao.x11WindowId != null && X11InputRegion.available) Passthrough.InputRegion
                        else Passthrough.WholeWindow
                    LyricOs.Windows -> {
                        // Windows 11 rounding a transparent window paints a black rim.
                        Win32.disableRoundedCorners(tao.nativeHandle)
                        Passthrough.Polling
                    }
                    LyricOs.Mac -> Passthrough.Polling
                }
                window.storedPosition(store, currentWidth)?.let { windowState.position = it }
                frame = window
            }

            // A size change (grip or settings slider) can push the far edge off-screen.
            var placedWidth by remember { mutableStateOf<Float?>(null) }
            LaunchedEffect(widthDp, frame) {
                val window = frame ?: return@LaunchedEffect
                val previous = placedWidth
                placedWidth = widthDp
                if (previous != null && previous != widthDp) window.keepOnScreen(widthDp)
            }

            LaunchedEffect(passthrough, locked, sizePx, frame) {
                val window = frame ?: return@LaunchedEffect
                if (passthrough != Passthrough.InputRegion || sizePx.width <= 0) return@LaunchedEffect
                val windowId = window.tao.x11WindowId ?: return@LaunchedEffect
                val sx = sizePx.width / DESKTOP_LYRIC_WIDTH
                val sy = sizePx.height / DESKTOP_LYRIC_HEIGHT
                val left = (848f * sx).roundToInt()
                val top = (122f * sy).roundToInt()
                val applied = X11InputRegion.apply(
                    windowId, locked, left, top,
                    (894f * sx).roundToInt() - left, (170f * sy).roundToInt() - top,
                )
                if (!applied) passthrough = Passthrough.WholeWindow
            }

            LaunchedEffect(passthrough, locked, enabled, frame) {
                val window = frame
                if (window == null || passthrough != Passthrough.Polling) return@LaunchedEffect
                if (!locked || !enabled) {
                    polledOverUnlock = false
                    // The window sees the pointer again; start from where it really is.
                    if (enabled) cursor = window.cursorInDesign()
                    return@LaunchedEffect
                }
                while (isActive) {
                    val local = window.cursorInDesign()
                    cursor = local
                    polledOverUnlock = local != null && isUnlockPoint(local.x, local.y)
                    delay(CURSOR_POLL_MS)
                }
            }

            LaunchedEffect(colorScheme == SettingsCatalog.MODE_CONTRAST, enabled, frame) {
                val window = frame
                if (window == null || !enabled || colorScheme != SettingsCatalog.MODE_CONTRAST) return@LaunchedEffect
                // Screen sampling exists for Windows only; elsewhere the neutral 0.4 picks the dark scheme.
                if (LyricOs.current != LyricOs.Windows) return@LaunchedEffect
                val hwnd = window.tao.nativeHandle
                val excluded = Win32.excludeFromCapture(hwnd, true)
                try {
                    while (isActive) {
                        val bounds = window.bounds()
                        if (bounds != null) {
                            withContext(Dispatchers.IO) {
                                Win32.sampleLuminance(bounds.x, bounds.y, bounds.width, bounds.height)
                            }?.let { luminance = it }
                        }
                        delay(CONTRAST_SAMPLE_MS)
                    }
                } finally {
                    if (excluded) Win32.excludeFromCapture(hwnd, false)
                }
            }

            QPlayerTheme(bridge, FontFamily.Default) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .onSizeChanged { sizePx = it }
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull() ?: continue
                                    cursor = if (event.type == PointerEventType.Exit || size.width <= 0 || size.height <= 0) {
                                        null
                                    } else {
                                        Offset(
                                            change.position.x * DESKTOP_LYRIC_WIDTH / size.width,
                                            change.position.y * DESKTOP_LYRIC_HEIGHT / size.height,
                                        )
                                    }
                                }
                            }
                        }
                        .pointerInput(frame) {
                            val window = frame ?: return@pointerInput
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (!currentEvent.buttons.isPrimaryPressed || currentLocked) return@awaitEachGesture
                                if (size.width <= 0 || size.height <= 0) return@awaitEachGesture
                                val grip = RESIZE_GRIP_DP.dp.toPx()
                                val resize = down.position.x >= size.width - grip && down.position.y >= size.height - grip
                                if (!resize && isControlPoint(
                                        down.position.x * DESKTOP_LYRIC_WIDTH / size.width,
                                        down.position.y * DESKTOP_LYRIC_HEIGHT / size.height,
                                    )
                                ) return@awaitEachGesture
                                val gesture = (if (resize) {
                                    window.beginResize(
                                        down.position,
                                        currentWidth,
                                        onWidth = { gripWidth = it },
                                        onEnd = { width ->
                                            val percent = (width * 100f / DESKTOP_LYRIC_WIDTH).roundToInt()
                                                .coerceIn(MIN_SCALE_PERCENT, MAX_SCALE_PERCENT)
                                            gripWidth = DESKTOP_LYRIC_WIDTH * percent / 100f
                                            bridge.settings.setValue(SettingsCatalog.DESKTOP_LYRIC_SCALE_KEY, percent)
                                        },
                                    )
                                } else {
                                    window.beginDrag(down.position) { position ->
                                        store.putInt(X_KEY, position.x)
                                        store.putInt(Y_KEY, position.y)
                                    }
                                }) ?: return@awaitEachGesture
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    // Locking mid-gesture cancels it, as the old passthrough did.
                                    if (!change.pressed || currentLocked) break
                                    gesture.move(change.position)
                                    change.consume()
                                }
                                gesture.end()
                            }
                        },
                ) {
                    DesktopLyric(lyric, idleOpacity, unlockHovered, Modifier.fillMaxSize()) {
                        DesktopLyricText(bridge.controller, look, palette.lyricColors, idleText, active = enabled)
                    }
                }
            }
        }
    }
}

/**
 * The first position, before the native window exists: the stored or default spot on the
 * monitors as Nucleus reports them, converted with the primary monitor's scale. The exact
 * placement follows once the window is up ([LyricWindowFrame.storedPosition]).
 */
private fun initialPosition(store: SettingsStore, widthDp: Float): WindowPosition = try {
    val primary = TaoMonitors.primary()
    val scale = primary.scaleFactor.takeIf { it > 0f } ?: 1f
    val placement = DesktopLyricPlacement(TaoMonitors.all().map { it.workAreaPx }, primary.workAreaPx)
    val position = lyricPosition(store, widthDp, scale, placement, primary.boundsPx)
    WindowPosition.Absolute((position.x / scale).dp, (position.y / scale).dp)
} catch (error: Throwable) {
    Logger.warn("desktop lyric initial placement failed: {}", error.toString())
    WindowPosition.PlatformDefault
}

/** The stored position clamped and snapped onto the monitors, or centred above the primary screen's bottom. */
private fun lyricPosition(
    store: SettingsStore,
    widthDp: Float,
    scale: Float,
    placement: DesktopLyricPlacement,
    primaryBounds: IntRect,
): IntOffset {
    val w = (widthDp * scale).roundToInt()
    val h = (w * DESKTOP_LYRIC_HEIGHT / DESKTOP_LYRIC_WIDTH).roundToInt()
    val x = store.getInt(X_KEY, -1)
    val y = store.getInt(Y_KEY, -1)
    return if (x >= 0 && y >= 0) {
        // A stored spot can be stale (a monitor since unplugged): clamp it like a drag would.
        placement.clampAndSnap(x, y, w, h)
    } else {
        IntOffset(
            primaryBounds.left + (primaryBounds.width - w) / 2,
            primaryBounds.top + primaryBounds.height - h - DEFAULT_BOTTOM_GAP_PX,
        )
    }
}

/** Window rect in physical screen px. */
private class PxBounds(val x: Int, val y: Int, val width: Int, val height: Int)

/** One pointer gesture on the window (a move or a grip resize), fed window-local px. */
private interface LyricGesture {
    fun move(local: Offset)
    fun end()
}

/**
 * The native window's geometry in physical px: bounds, monitors and moves. Nucleus takes
 * logical positions, which are px divided by the window's scale factor.
 */
private class LyricWindowFrame(val tao: TaoWindow) {

    private val scale: Float get() = tao.scaleFactor.takeIf { it > 0f } ?: 1f

    fun bounds(): PxBounds? {
        val rect = tao.outerBoundsPx() ?: return null
        if (rect.size != 4) return null
        return PxBounds(rect[0].toInt(), rect[1].toInt(), rect[2].toInt(), rect[3].toInt())
    }

    /** The global pointer in design units when it is over the window, else null ([GlobalCursor] platforms). */
    fun cursorInDesign(): Offset? {
        val bounds = bounds() ?: return null
        val point = GlobalCursor.positionPx(scale) ?: return null
        if (bounds.width <= 0 || bounds.height <= 0) return null
        val x = point.first - bounds.x
        val y = point.second - bounds.y
        if (x !in 0 until bounds.width || y !in 0 until bounds.height) return null
        return Offset(x * DESKTOP_LYRIC_WIDTH / bounds.width, y * DESKTOP_LYRIC_HEIGHT / bounds.height)
    }

    /** The monitors' work areas now, or null when Nucleus cannot report them. */
    fun placement(): DesktopLyricPlacement? = try {
        DesktopLyricPlacement(TaoMonitors.all(tao).map { it.workAreaPx }, TaoMonitors.primary(tao).workAreaPx)
    } catch (error: Throwable) {
        Logger.warn("desktop lyric monitor query failed: {}", error.toString())
        null
    }

    fun moveTo(position: IntOffset) {
        try {
            tao.setOuterPosition(position.x / scale.toDouble(), position.y / scale.toDouble())
        } catch (error: IllegalArgumentException) {
            Logger.warn("desktop lyric move rejected: {}", error.toString())
        }
    }

    /** The placement for the stored (or default) position at this window's real scale. */
    fun storedPosition(store: SettingsStore, widthDp: Float): WindowPosition? = try {
        val placement = placement() ?: return null
        val position = lyricPosition(store, widthDp, scale, placement, TaoMonitors.primary(tao).boundsPx)
        WindowPosition.Absolute((position.x / scale).dp, (position.y / scale).dp)
    } catch (error: Throwable) {
        Logger.warn("desktop lyric placement failed: {}", error.toString())
        null
    }

    /** After a size change: pull the window fully back into the work area it mostly overlaps. */
    fun keepOnScreen(widthDp: Float) {
        val now = bounds() ?: return
        val w = (widthDp * scale).roundToInt()
        val h = (w * DESKTOP_LYRIC_HEIGHT / DESKTOP_LYRIC_WIDTH).roundToInt()
        val area = (placement() ?: return).bestWorkArea(now.x, now.y, w, h)
        val clamped = DesktopLyricPlacement.clampToWorkArea(now.x, now.y, area, w, h)
        if (clamped.x != now.x || clamped.y != now.y) moveTo(clamped)
    }

    /**
     * Moves with the pointer, clamped live to the work area under the pointer (so a drag can
     * cross monitors); on release snaps flush to near edges and hands the spot to [persist].
     */
    fun beginDrag(down: Offset, persist: (IntOffset) -> Unit): LyricGesture? {
        val start = bounds() ?: return null
        val placement = placement() ?: return null
        return object : LyricGesture {
            var grabX = down.x.toDouble()
            var grabY = down.y.toDouble()
            var last = IntOffset(start.x, start.y)
            var size = IntSize(start.width, start.height)

            override fun move(local: Offset) {
                // Pointer coordinates are window-local: add them to the CURRENT origin, so the
                // window's own movement cancels out.
                val now = bounds() ?: return
                size = IntSize(now.width, now.height)
                val cursorX = now.x + local.x.toDouble()
                val cursorY = now.y + local.y.toDouble()
                val targetX = (cursorX - grabX).roundToInt()
                val targetY = (cursorY - grabY).roundToInt()
                val area = placement.workAreaAt(cursorX.roundToInt(), cursorY.roundToInt())
                    ?: placement.bestWorkArea(targetX, targetY, now.width, now.height)
                val clamped = DesktopLyricPlacement.clampToWorkArea(targetX, targetY, area, now.width, now.height)
                if (clamped != last) moveTo(clamped)
                last = clamped
                // Re-anchor to where the pointer sits on the placed window, so pushing past an
                // edge leaves no dead zone to undo on the way back.
                grabX = cursorX - clamped.x
                grabY = cursorY - clamped.y
            }

            override fun end() {
                val snapped = placement.clampAndSnap(last.x, last.y, size.width, size.height)
                if (snapped != last) moveTo(snapped)
                persist(snapped)
            }
        }
    }

    /**
     * Resizes from the bottom-right grip: width follows the pointer's horizontal travel,
     * clamped to 70–160 % of 900 dp, height keeps the 5:1 ratio; the window is kept on its
     * work area. [onWidth] gets each width (dp), [onEnd] the last one.
     */
    fun beginResize(
        down: Offset,
        startWidthDp: Float,
        onWidth: (Float) -> Unit,
        onEnd: (Float) -> Unit,
    ): LyricGesture? {
        val start = bounds() ?: return null
        val placement = placement() ?: return null
        val startWidthPx = startWidthDp * scale
        val startCursorX = start.x + down.x
        return object : LyricGesture {
            var width = startWidthDp

            override fun move(local: Offset) {
                val now = bounds() ?: return
                val requestedPx = startWidthPx + (now.x + local.x - startCursorX)
                width = (requestedPx / scale).coerceIn(
                    DESKTOP_LYRIC_WIDTH * MIN_SCALE_PERCENT / 100f,
                    DESKTOP_LYRIC_WIDTH * MAX_SCALE_PERCENT / 100f,
                )
                onWidth(width)
                val w = (width * scale).roundToInt()
                val h = (w * DESKTOP_LYRIC_HEIGHT / DESKTOP_LYRIC_WIDTH).roundToInt()
                val area = placement.bestWorkArea(now.x, now.y, w, h)
                val clamped = DesktopLyricPlacement.clampToWorkArea(now.x, now.y, area, w, h)
                if (clamped.x != now.x || clamped.y != now.y) moveTo(clamped)
            }

            override fun end() = onEnd(width)
        }
    }
}
