package dev.t1m3.qplayer.app.shell

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.bridge.PlayerBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** One entry of the route stack (`navigationStack[i]`). */
@Immutable
data class Route(val type: RouteType, val entityId: String)

/** How the last stack change travelled (`navigationDirection`). */
enum class NavDirection { Forward, Back, Replace }

/** A root destination as the bottom bar and the rail show it (`navItems[i]`). */
@Immutable
data class NavItem(val tab: RootTab, val icon: String, val text: String)

/** When 我的 re-publishes its playlists on a visit (`libraryRefreshTtl`). */
private val LIBRARY_REFRESH_TTL = 5.minutes

/**
 * The page manager of `Main.qml`: root tabs, the route stack, transitions, lazy
 * page construction, the shell-owned overlays and back handling. Pages see it as
 * their [PageHost].
 *
 * @param scope the shell's composition scope; animations and timers run in it
 * @param initialShowLocalTab the `showLocalTab` setting when the shell starts
 */
@Stable
class ShellNavigator(
    override val bridge: PlayerBridge,
    private val scope: CoroutineScope,
    initialShowLocalTab: Boolean,
) : PageHost {
    val motion = PageMotion(scope).also { it.onSwapRequested = { page = nextPage } }

    /** The main scene's notices (`snack`) and the lyric page's (`lyricSnack`). */
    val notices = NoticeStackState()
    val lyricNotices = NoticeStackState()

    // ---- root tabs ------------------------------------------------------------
    var showLocalTab by mutableStateOf(initialShowLocalTab)
        private set

    /** The displayed root tab index. */
    var page by mutableIntStateOf(0)
        private set

    /** The root tab being navigated to; the rail highlight follows it. */
    var nextPage by mutableIntStateOf(0)
        private set

    val rootTabs: List<RootTab>
        get() = if (showLocalTab) {
            listOf(RootTab.Home, RootTab.Search, RootTab.Local, RootTab.Library)
        } else {
            listOf(RootTab.Home, RootTab.Search, RootTab.Library)
        }

    val libraryPageIndex: Int get() = if (showLocalTab) 3 else 2
    val localPageIndex: Int get() = if (showLocalTab) 2 else -1

    // ---- route stack ----------------------------------------------------------
    var stack by mutableStateOf(emptyList<Route>())
        private set
    val currentRoute: Route? get() = stack.lastOrNull()

    /** The top route's type (`currentOverlay`); null at root. */
    val currentOverlay: RouteType? get() = stack.lastOrNull()?.type

    var direction by mutableStateOf(NavDirection.Replace)
        private set
    var underlayType by mutableStateOf<RouteType?>(null)
        private set
    var leavingType by mutableStateOf<RouteType?>(null)
        private set
    var transitionActive by mutableStateOf(false)
        private set

    private val loadedTabs = mutableStateMapOf(RootTab.Home to Unit)
    private val loadedRoutes = mutableStateMapOf<RouteType, Unit>()

    fun isLoaded(tab: RootTab): Boolean = tab in loadedTabs
    fun isLoaded(type: RouteType): Boolean = type in loadedRoutes

    // ---- shell-owned overlays ---------------------------------------------------
    var queueSheetOpen by mutableStateOf(false)
        private set
    var showLog by mutableStateOf(false)
    var dialog by mutableStateOf<AppDialog?>(null)

    // ---- layout, written by the shell -------------------------------------------
    override var bottomContentInset: Dp by mutableStateOf(0.dp)
    override var topInset: Dp by mutableStateOf(0.dp)
    override var bottomInset: Dp by mutableStateOf(0.dp)
    override var wide: Boolean by mutableStateOf(false)
    override var lyricPageShown: Boolean by mutableStateOf(false)

    /** Clears text focus and hides the IME before a drill-in (`dismissTextInput`). */
    var dismissTextInput: () -> Unit = {}

    private var cleanupJob: Job? = null
    private var railLoadJob: Job? = null
    private var pendingLoadIndex = -1
    private var libraryRefreshedAt: TimeMark = TimeSource.Monotonic.markNow()
    private val lyricsEchoes = ArrayDeque<Boolean>()
    private val suppressedNavTargets = ArrayDeque<Pair<String, String>>()

    // ---- PageHost ---------------------------------------------------------------
    override fun pushPage(type: RouteType, entityId: String) {
        dismissTextInput()
        ensureLoaded(type)
        val current = currentRoute
        if (current != null && current.type == type && current.entityId == entityId) {
            syncPageState(type)
            return
        }
        direction = NavDirection.Forward
        underlayType = current?.type
        leavingType = null
        transitionActive = underlayType != null
        if (transitionActive) restartCleanup()
        stack = stack + Route(type, entityId)
        // QML also tested "a lone lyrics route", but read the stack after the push, so
        // only a push from root ever parks the root destination.
        if (motion.preset == 0 && type != RouteType.Lyrics && current == null) motion.exit()
        syncPageState(type)
    }

    override fun replacePage(type: RouteType, entityId: String) {
        dismissTextInput()
        val departing = currentRoute
        val leavingRoot = stack.isEmpty()
        val animateReplace = motion.preset == 0 && departing != null && departing.type != type
        cleanupJob?.cancel()
        direction = NavDirection.Replace
        underlayType = null
        leavingType = if (animateReplace) departing?.type else null
        transitionActive = animateReplace
        if (transitionActive) restartCleanup()
        ensureLoaded(type)
        stack = listOf(Route(type, entityId))
        if (motion.preset == 0 && leavingRoot) motion.exit()
        syncPageState(type)
    }

    override fun popPage() {
        val departing = currentRoute ?: return
        direction = NavDirection.Back
        underlayType = null
        leavingType = departing.type
        transitionActive = true
        restartCleanup()
        stack = stack.dropLast(1)
        val route = currentRoute
        if (motion.preset == 0 && route?.type == RouteType.Lyrics) motion.showImmediately()
        if (motion.preset == 0 && route == null && departing.type != RouteType.Lyrics) motion.enter()
        restoreCurrentPage(route)
        syncPageState(route?.type)
    }

    override fun switchTo(tab: RootTab) {
        switchToIndex(rootTabs.indexOf(tab))
    }

    override fun openQueue() {
        queueSheetOpen = true
    }

    fun closeQueue() {
        queueSheetOpen = false
    }

    override fun openDialog(dialog: AppDialog) {
        this.dialog = dialog
    }

    override fun showToast(message: String) {
        notices.show(message)
        lyricNotices.show(message)
    }

    override fun openDebugLog() {
        showLog = true
    }

    // ---- navigation -------------------------------------------------------------
    /**
     * Root tab switch: drops every route, then runs the exit/swap/entry sequence.
     * The destination's first build waits until the motion has landed.
     */
    fun switchToIndex(idx: Int) {
        if (idx < 0 || idx >= rootTabs.size) return
        val returningFromRoute = stack.isNotEmpty()
        clearPages()
        if (idx == page) {
            // The last click wins even while this page is still exiting.
            val cancellingPending = nextPage != page
            nextPage = idx
            if (motion.preset == 0 && returningFromRoute) {
                motion.enter()
            } else if (cancellingPending) {
                motion.restore()
            }
            if (!destinationLoaded(idx)) {
                scheduleDestinationBuild(idx)
            } else if (cancellingPending) {
                pendingLoadIndex = -1
                railLoadJob?.cancel()
            }
            return
        }
        // Repeated taps on the tab already being navigated to must not restart the
        // exit animation from mid-flight; that re-ran the exit easing on every tap.
        if (idx == nextPage && !returningFromRoute && motion.isRunning()) return
        nextPage = idx
        motion.direction = if (idx > page) 1 else -1
        motion.transition()
        scheduleDestinationBuild(idx)
    }

    /** Back to the root destination under the stack, animating it in (`goHome`). */
    fun goHome() {
        motion.stopAnimations()
        clearPages()
        motion.enter()
    }

    private fun clearPages() {
        cleanupJob?.cancel()
        direction = NavDirection.Replace
        underlayType = null
        leavingType = null
        transitionActive = false
        stack = emptyList()
        syncPageState(null)
    }

    /** `onShowLocalTabChanged`: keep the user on the same logical tab across the change. */
    fun updateShowLocalTab(show: Boolean) {
        if (show == showLocalTab) return
        val current = rootIdentity(page, showLocalTab)
        val pending = rootIdentity(nextPage, showLocalTab)
        showLocalTab = show
        page = rootIndex(current, show)
        nextPage = rootIndex(pending, show)
        if (current == RootTab.Library || pending == RootTab.Library) loadedTabs[RootTab.Library] = Unit
        if (show && (current == RootTab.Local || pending == RootTab.Local)) loadedTabs[RootTab.Local] = Unit
    }

    /** `onPresetChanged`: Zoom parks the root at its hidden endpoint while a route is open. */
    fun updatePreset(preset: Int) {
        if (preset == motion.preset) return
        motion.preset = preset
        if (preset == 0 && stack.isNotEmpty()) motion.prepareHidden() else motion.showImmediately()
    }

    private fun rootIdentity(index: Int, localTab: Boolean): RootTab = when {
        index == 0 -> RootTab.Home
        index == 1 -> RootTab.Search
        localTab && index == 2 -> RootTab.Local
        else -> RootTab.Library
    }

    private fun rootIndex(identity: RootTab, localTab: Boolean): Int = when (identity) {
        RootTab.Search -> 1
        RootTab.Library -> if (localTab) 3 else 2
        RootTab.Local -> if (localTab) 2 else 0
        RootTab.Home -> 0
    }

    private fun ensureLoaded(type: RouteType) {
        if (type != RouteType.Lyrics) loadedRoutes[type] = Unit
    }

    private fun restartCleanup() {
        cleanupJob?.cancel()
        cleanupJob = scope.launch {
            delay((motion.duration + 40).toLong())
            transitionActive = false
            underlayType = null
            leavingType = null
        }
    }

    /**
     * Re-open the route being returned to only when its page no longer holds it:
     * `openMedia*` clears and re-fetches, which would flash the page just left.
     */
    private fun suppressNavEcho(target: String, entityId: String) {
        if (':' !in entityId) return
        while (suppressedNavTargets.size >= 8) suppressedNavTargets.removeFirst()
        suppressedNavTargets.addLast(target to entityId)
    }

    private fun restoreCurrentPage(route: Route?) {
        if (route == null) return
        val nav = bridge.navigation.state.value
        val id = route.entityId
        when (route.type) {
            RouteType.Artist -> if (nav.openSourceArtistId != id && nav.openArtistId.toString() != id) {
                suppressNavEcho("artist", id)
                bridge.navigation.openMediaArtist(id)
            }
            RouteType.Album -> if (nav.openSourceAlbumId != id && nav.openAlbumId.toString() != id) {
                suppressNavEcho("album", id)
                bridge.navigation.openMediaAlbum(id)
            }
            RouteType.Detail -> if (nav.openSourcePlaylistId != id && nav.openPlaylistId.toString() != id) {
                bridge.navigation.openMediaPlaylist(id)
            }
            else -> Unit
        }
    }

    /** Controller-driven artist/album push, ignoring self-triggered restore echoes. */
    fun onCorePageNavigation(target: String, entityId: String) {
        val echo = suppressedNavTargets.indexOf(target to entityId)
        if (echo >= 0) {
            repeat(echo + 1) { suppressedNavTargets.removeFirst() }
            return
        }
        val routeType = when (target) {
            "artist" -> RouteType.Artist
            "album" -> RouteType.Album
            else -> return
        }
        if (stack.lastOrNull()?.let { it.type == routeType && it.entityId == entityId } == true) return
        pushPage(routeType, entityId)
    }

    /** Every route change funnels through here: closes the queue and tells the core. */
    private fun syncPageState(type: RouteType?) {
        closeQueue()
        requestLyricsOpen(type == RouteType.Lyrics)
        bridge.system.setRootInputBlocked(type != null)
        bridge.system.setArtistPageOpen(type == RouteType.Artist)
        bridge.system.setAlbumPageOpen(type == RouteType.Album)
    }

    /**
     * The core publishes `lyricsOpen` asynchronously, so the shell remembers the values
     * it asked for and treats their echoes as its own (QML's `syncingPageState`).
     */
    private fun requestLyricsOpen(open: Boolean) {
        val expected = lyricsEchoes.lastOrNull() ?: bridge.lyrics.state.value.lyricsOpen
        if (open != expected) lyricsEchoes.addLast(open)
        bridge.lyrics.setLyricsOpen(open)
    }

    /** `lyricsOpen` changed in the core: mirror a host-side open/close into the stack. */
    fun onLyricsOpenChanged(open: Boolean) {
        val echo = lyricsEchoes.indexOf(open)
        if (echo >= 0) {
            repeat(echo + 1) { lyricsEchoes.removeFirst() }
            return
        }
        val top = currentOverlay
        if (open && top != RouteType.Lyrics) {
            pushPage(RouteType.Lyrics)
        } else if (!open && top == RouteType.Lyrics) {
            popPage()
        }
    }

    // ---- painting and z-order of route pages --------------------------------------
    /** Stack position + 1 of the topmost [type] route, 0 when absent. */
    fun pageDepth(type: RouteType): Int {
        for (i in stack.indices.reversed()) if (stack[i].type == type) return i + 1
        return 0
    }

    /** True while [type] is the popped/replaced route currently exiting above lower entries. */
    fun isLeavingOnTop(type: RouteType): Boolean {
        if (!transitionActive || leavingType != type || currentOverlay == type) return false
        return direction == NavDirection.Back ||
            (direction == NavDirection.Replace && motion.preset == 0)
    }

    /** A popped page keeps top priority only for its own exit. */
    fun pageLayer(type: RouteType, paintedOpacity: Float): Float {
        if (isLeavingOnTop(type) && paintedOpacity > 0.001f) return 1000f
        val depth = pageDepth(type)
        if (depth > 0) return 100f + depth
        val leavingOnTop = direction == NavDirection.Back ||
            (direction == NavDirection.Replace && motion.preset == 0 && leavingType == type)
        return if (leavingOnTop && paintedOpacity > 0.001f) 1000f else 1f
    }

    fun pagePainted(type: RouteType, paintedOpacity: Float): Boolean {
        if (currentOverlay == type) return true
        if (!transitionActive) return false
        return when (direction) {
            NavDirection.Forward -> underlayType == type
            NavDirection.Back -> leavingType == type && paintedOpacity > 0.001f
            NavDirection.Replace -> motion.preset == 0 && leavingType == type && paintedOpacity > 0.001f
        }
    }

    // ---- lazy root destinations ---------------------------------------------------
    private fun destinationLoaded(idx: Int): Boolean = when (idx) {
        1 -> isLoaded(RootTab.Search)
        libraryPageIndex -> isLoaded(RootTab.Library)
        localPageIndex -> isLoaded(RootTab.Local)
        else -> true
    }

    private fun scheduleDestinationBuild(idx: Int) {
        pendingLoadIndex = idx
        railLoadJob?.cancel()
        railLoadJob = scope.launch {
            delay((motion.duration + motion.exitDuration + 40).toLong())
            buildPendingDestination()
        }
    }

    /** Builds a tapped destination once the motion has landed; refreshes a stale 我的. */
    private fun buildPendingDestination() {
        val idx = pendingLoadIndex
        pendingLoadIndex = -1
        when (idx) {
            1 -> loadedTabs[RootTab.Search] = Unit
            libraryPageIndex -> {
                loadedTabs[RootTab.Library] = Unit
                if (libraryRefreshedAt.elapsedNow() > LIBRARY_REFRESH_TTL) {
                    libraryRefreshedAt = TimeSource.Monotonic.markNow()
                    bridge.library.loadMyPlaylists()
                }
            }
            localPageIndex -> loadedTabs[RootTab.Local] = Unit
        }
    }

    /**
     * Idle prewarm: builds the lazy destinations one at a time, a beat apart, starting
     * 900 ms after launch, and never inside a transition.
     */
    suspend fun runPrewarm() {
        delay(900)
        var step = 0
        while (true) {
            delay(260)
            if (motion.isRunning() || transitionActive || pendingLoadIndex >= 0) continue
            step++
            when (step) {
                1 -> loadedTabs[RootTab.Search] = Unit
                2 -> loadedTabs[RootTab.Library] = Unit
                3 -> if (showLocalTab) loadedTabs[RootTab.Local] = Unit
                4 -> loadedRoutes[RouteType.Recent] = Unit
                5 -> {
                    loadedRoutes[RouteType.CachedSongs] = Unit
                    bridge.localLibrary.refreshCachedSongs()
                }
                else -> return
            }
        }
    }

    // ---- back ---------------------------------------------------------------------
    /** `handleBack()`: the first consumer in the QML order takes the press. */
    fun handleBack(registry: ShellBackRegistry, temperaVisible: Boolean) {
        if (registry.dispatch(BackPriority.Dialog)) return
        if (registry.dispatch(BackPriority.Overlay)) return
        if (dialog != null) {
            dialog = null
            return
        }
        if (queueSheetOpen) {
            closeQueue()
            return
        }
        if (bridge.navigation.state.value.songArtistPickerOpen) {
            bridge.navigation.closeSongArtistPicker()
            return
        }
        if (registry.dispatch(BackPriority.MiniPlayer)) return
        if (registry.dispatch(BackPriority.LyricOverlay)) return
        if (bridge.lyrics.state.value.temperaOpen || temperaVisible) {
            bridge.lyrics.setTemperaOpen(false)
            return
        }
        if (showLog) {
            showLog = false
            return
        }
        if (stack.isNotEmpty()) {
            popPage()
            return
        }
        if (page != 0) {
            switchToIndex(0)
            return
        }
        bridge.system.requestExit()
    }
}
