package dev.t1m3.qplayer.android.kmp

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.t1m3.qplayer.android.kmp.files.AndroidFilePickers
import dev.t1m3.qplayer.android.kmp.fonts.AndroidLyricFontHost
import dev.t1m3.qplayer.android.kmp.lyrics.AndroidTemperaGraphics
import dev.t1m3.qplayer.android.kmp.playback.OverlayLyricWindow
import dev.t1m3.qplayer.android.kmp.playback.PlaybackService
import dev.t1m3.qplayer.app.LocalLyricFontFamily
import dev.t1m3.qplayer.app.QPlayerApp
import dev.t1m3.qplayer.app.QPlayerTheme
import dev.t1m3.qplayer.app.bridge.Insets
import dev.t1m3.qplayer.app.player.lyrics.JvmLyricScene
import dev.t1m3.qplayer.app.player.lyrics.JvmTemperaScene
import dev.t1m3.qplayer.app.rememberLyricFontFamily
import dev.t1m3.qplayer.app.rememberUiFontFamily
import dev.t1m3.qplayer.app.shell.ShellInsets
import dev.t1m3.qplayer.lyric.tempera.TemperaCompositor
import dev.t1m3.qplayer.settings.SettingsCatalog
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val app get() = application as QPlayerKmpApplication

    private val temperaScene by lazy {
        JvmTemperaScene(app.bridge, { AndroidTemperaGraphics(assets, AndroidLyricFontHost.temperaTypeface()) }) {
                graphics, page, frame, dark, now ->
            drawIntoCanvas { canvas ->
                val width = size.width.toInt()
                val height = size.height.toInt()
                graphics.bind(canvas.nativeCanvas, width, height)
                try {
                    TemperaCompositor.composite(graphics, page, frame, density, width, height, dark, now) { }
                } finally {
                    graphics.unbind()
                }
            }
        }
    }

    /** Audio-read (library scan) and notification (media controls) permissions, asked together. */
    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants[app.audioPermission] == true) app.scanLocalMusic()
    }

    /** singleTask: a launcher widget tap on a running app arrives here, not in onCreate. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShellIntent(intent)
    }

    /** The 4x2 widget's queue button opens the app on the play queue. */
    private fun handleShellIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_QUEUE, false) != true) return
        intent.removeExtra(EXTRA_OPEN_QUEUE)
        dev.t1m3.qplayer.app.shell.ShellRequests.requestOpenQueue()
    }

    private var debugReceiver: BroadcastReceiver? = null
    private var startupFrame: StartupFrame? = null
    private var startupResumed = false

    /** Whether the status bar is hidden (landscape, or the lyric page); re-applied on resume/rotation. */
    private var immersive = false
    /** Whether system bar icons/pill should use light-on-dark styling; re-applied on resume/rotation. */
    private var systemBarsDark = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val bridge = app.bridge
        applySystemBars(
            dark = bridge.settings.state.value.resolvedDark,
            fullscreen = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
        )
        app.hostServices.attach(this)
        // Activity-result launchers must be registered before the activity starts.
        AndroidFilePickers.register(this)
        // Removing the task clears the playback listener; a new activity reinstalls it.
        app.attachPlaybackService(bridge.controller)
        PlaybackService.refreshWidgets(this, false)
        handleShellIntent(intent)
        registerDebugReceiver()
        setContent {
            val bundledFont = rememberUiFontFamily { file, weight -> Font(file, weight) }
            // The font setting drives the UI face, as it drove the QML text.
            val fontSelection by AndroidLyricFontHost.selection.collectAsState()
            val fontRevision by AndroidLyricFontHost.revision.collectAsState()
            val selectedFont by produceState<FontFamily?>(null, fontSelection, fontRevision) {
                value = withContext(Dispatchers.IO) { AndroidLyricFontHost.uiFontFamily(fontSelection) }
            }
            QPlayerTheme(bridge, selectedFont ?: bundledFont) {
                // System bar icons follow the app's resolved theme, not the OS one.
                val settings by bridge.settings.state.collectAsState()
                val lyrics by bridge.lyrics.state.collectAsState()
                val config = LocalConfiguration.current
                val dark = settings.resolvedDark
                val effectiveDark = dark || lyrics.lyricsOpen || lyrics.temperaOpen
                // Fullscreen in landscape and on the two dedicated lyric surfaces.
                // The navigation bar and cutout insets still protect their controls.
                val landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
                val wantImmersive = landscape || lyrics.lyricsOpen || lyrics.temperaOpen
                LaunchedEffect(
                    effectiveDark,
                    wantImmersive,
                    config.orientation,
                    config.screenWidthDp,
                    config.screenHeightDp,
                    config.uiMode,
                ) {
                    applySystemBars(dark = effectiveDark, fullscreen = wantImmersive)
                    window.decorView.post { applySystemBars() }
                }
                // Every system back press goes through the shell's back order; with
                // nothing left to close it asks the host to move the task back.
                BackHandler { bridge.navigation.pressBack() }

                val baseDensity = LocalDensity.current
                val scale = settings.int(SettingsCatalog.UI_SCALE_KEY, SettingsCatalog.UI_SCALE_DEFAULT)
                    .coerceIn(SettingsCatalog.UI_SCALE_MIN, SettingsCatalog.UI_SCALE_MAX) / 100f
                val density = remember(baseDensity, scale) {
                    if (scale == 1f) baseDensity else Density(baseDensity.density * scale, baseDensity.fontScale)
                }
                LaunchedEffect(density.density) {
                    val pixelRatio = density.density.toDouble()
                    app.ownerTasks.execute { bridge.controller.setPixelRatio(pixelRatio) }
                }
                // Convert physical safe-area pixels at the same density used to lay out the app.
                val safe = WindowInsets.systemBars.union(WindowInsets.displayCutout)
                val insets = with(density) {
                    ShellInsets(
                        left = safe.getLeft(this, LayoutDirection.Ltr).toDp(),
                        top = safe.getTop(this).toDp(),
                        right = safe.getRight(this, LayoutDirection.Ltr).toDp(),
                        bottom = safe.getBottom(this).toDp(),
                    )
                }
                LaunchedEffect(insets) {
                    bridge.system.setInsets(
                        Insets(insets.left.value, insets.top.value, insets.right.value, insets.bottom.value),
                    )
                }
                val lyricFont = rememberLyricFontFamily(
                    fontSelection, settings.int("lyricFontWeight", 2), fontRevision,
                    custom = AndroidLyricFontHost::lyricFontFamily,
                ) { file, weight -> Font(file, weight) }
                CompositionLocalProvider(LocalDensity provides density, LocalLyricFontFamily provides lyricFont) {
                    QPlayerApp(bridge = bridge, insets = insets, lyricScene = JvmLyricScene,
                        temperaScene = temperaScene.content)
                }
            }
        }
        if (!startupPermissionsRequested) startupFrame = StartupFrame(window.decorView)
    }

    override fun onStart() {
        super.onStart()
        temperaScene.setActive(true)
    }

    override fun onStop() {
        temperaScene.setActive(false)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        app.hostServices.attach(this)
        // System overlays (permission dialogs, PiP, the install grant) can reset the bars.
        applySystemBars()
        window.decorView.post { applySystemBars() }
        // Back from the unknown-sources grant: resume the parked install without re-downloading.
        app.hostServices.updateInstaller?.resumePendingInstall()
        val controller = app.bridge.controller
        app.ownerTasks.execute {
            // Restart a decoder that an OEM focus loss paused without a matching gain,
            // then force-sync the notification; finish a QR login confirmed meanwhile.
            controller.ensurePlaying()
            if (controller.isPlaying) app.requestPlaybackRefresh()
            controller.pollQrLogin()
            if (app.settingsCore.bool(SettingsCatalog.OVERLAY_LYRIC_KEY)) {
                // Back from the overlay grant page: show the window now that it may draw.
                runOnUiThread { OverlayLyricWindow.setWanted(applicationContext, true) }
            }
        }
    }

    override fun onPostResume() {
        super.onPostResume()
        // The release check must not wait for the permission dialog or window focus.
        if (!startupUpdateCheckStarted && !isDebuggable()) {
            startupUpdateCheckStarted = true
            val controller = app.bridge.controller
            app.ownerTasks.execute { controller.checkForUpdate() }
        }
        startupResumed = true
        maybeRunStartup()
    }

    override fun onPause() {
        startupResumed = false
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applySystemBars()
            maybeRunStartup()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // OEM ROMs (HyperOS/MIUI) can reset bar appearance and re-enable the navigation bar
        // contrast scrim during orientation changes without recreating the Activity.
        applySystemBars()
        window.decorView.post { applySystemBars() }
        OverlayLyricWindow.onConfigurationChanged()
    }

    override fun onDestroy() {
        startupFrame?.dispose()
        startupFrame = null
        debugReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (_: IllegalArgumentException) {
            }
        }
        debugReceiver = null
        app.hostServices.detach(this)
        super.onDestroy()
    }

    private fun maybeRunStartup() {
        if (startupFrame?.drawn != true || !startupResumed || !hasWindowFocus() || isFinishing) return
        startupFrame = null
        if (startupPermissionsRequested) return
        startupPermissionsRequested = true
        requestStartupPermissions()
        val controller = app.bridge.controller
        app.ownerTasks.execute { controller.refreshPluginCatalog() }
    }

    private inner class StartupFrame(private val view: View) :
        ViewTreeObserver.OnDrawListener, View.OnAttachStateChangeListener, Runnable {
        var drawn = false
            private set
        private var drawPosted = false

        init {
            view.addOnAttachStateChangeListener(this)
            if (view.isAttachedToWindow) onViewAttachedToWindow(view)
        }

        override fun onViewAttachedToWindow(v: View) {
            v.viewTreeObserver.addOnDrawListener(this)
        }

        override fun onViewDetachedFromWindow(v: View) {
            v.removeCallbacks(this)
            val observer = v.viewTreeObserver
            if (observer.isAlive) observer.removeOnDrawListener(this)
            drawPosted = false
        }

        override fun onDraw() {
            if (drawPosted) return
            drawPosted = true
            // Leave the draw traversal before removing the listener or launching a dialog.
            view.post(this)
        }

        override fun run() {
            dispose()
            drawn = true
            maybeRunStartup()
        }

        fun dispose() {
            if (drawn) return
            view.removeOnAttachStateChangeListener(this)
            if (view.isAttachedToWindow) onViewDetachedFromWindow(view)
        }
    }

    /**
     * Applies edge-to-edge transparency, system bar icon contrast, and fullscreen status-bar
     * hiding. HarmonyOS keeps the window below a hidden status bar unless the window itself
     * carries the fullscreen flag, so the flag backs the insets controller.
     */
    @Suppress("DEPRECATION")
    private fun applySystemBars(dark: Boolean = systemBarsDark, fullscreen: Boolean = immersive) {
        systemBarsDark = dark
        immersive = fullscreen
        if (window.peekDecorView() == null) return
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (fullscreen) window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.isAppearanceLightStatusBars = !dark
        bars.isAppearanceLightNavigationBars = !dark
        if (fullscreen) bars.hide(WindowInsetsCompat.Type.statusBars())
        else bars.show(WindowInsetsCompat.Type.statusBars())
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        disableBarContrastScrim()
    }

    private fun disableBarContrastScrim() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
    }

    /**
     * The library scan needs the audio-read permission; Android 13+ also needs
     * POST_NOTIFICATIONS for the media notification (best-effort: playback works without).
     */
    private fun requestStartupPermissions() {
        val missing = buildList {
            if (granted(app.audioPermission)) app.scanLocalMusic() else add(app.audioPermission)
            if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (missing.isNotEmpty()) permissionRequest.launch(missing.toTypedArray())
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun isDebuggable() = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    /** Debug builds: `adb shell am broadcast -a dev.t1m3.qplayer.DEBUG --es cmd status`. */
    private fun registerDebugReceiver() {
        if (debugReceiver != null || !isDebuggable()) return
        val controller = app.bridge.controller
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val cmd = intent.getStringExtra("cmd").orEmpty()
                val arg = intent.getStringExtra("arg").orEmpty()
                Log.i("qplayer.debug", "cmd=$cmd arg=$arg")
                when (cmd.lowercase(Locale.ROOT)) {
                    "recreate" -> recreate()
                    "swipe", "fling" -> debugSwipe(arg)
                    else -> app.ownerTasks.execute {
                        controller.debugCommand(cmd, arg)
                        if (cmd.equals("status", ignoreCase = true)) Log.i("qplayer.debug", controller.debugStatus())
                    }
                }
            }
        }
        ContextCompat.registerReceiver(this, receiver, IntentFilter(DEBUG_ACTION), ContextCompat.RECEIVER_EXPORTED)
        debugReceiver = receiver
    }

    /** A vertical fling across the content, `down` or (default) up. */
    private fun debugSwipe(direction: String) {
        val view = window.decorView
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) return
        val x = w * 0.62f
        val down = direction.trim().lowercase(Locale.ROOT) == "down"
        val y0 = if (down) h * 0.28f else h * 0.72f
        val y1 = if (down) h * 0.78f else h * 0.22f
        val start = SystemClock.uptimeMillis()
        fun send(time: Long, action: Int, y: Float) {
            val event = MotionEvent.obtain(start, time, action, x, y, 0)
            view.dispatchTouchEvent(event)
            event.recycle()
        }
        send(start, MotionEvent.ACTION_DOWN, y0)
        for (i in 1..10) send(start + i * 16L, MotionEvent.ACTION_MOVE, y0 + (y1 - y0) * i / 10f)
        send(start + 180L, MotionEvent.ACTION_UP, y1)
    }

    companion object {
        /** Boolean extra: open the play queue once the shell is up. */
        const val EXTRA_OPEN_QUEUE = "dev.t1m3.qplayer.extra.OPEN_QUEUE"
        private const val DEBUG_ACTION = "dev.t1m3.qplayer.DEBUG"

        private var startupPermissionsRequested = false
        private var startupUpdateCheckStarted = false
    }
}
