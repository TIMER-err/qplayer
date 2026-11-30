package dev.t1m3.qplayer.lyric.skia;

import org.jetbrains.skia.BlendMode;
import org.jetbrains.skia.Canvas;
import org.jetbrains.skia.DirectContext;
import org.jetbrains.skia.Image;
import org.jetbrains.skia.ImageFilter;
import org.jetbrains.skia.ImageInfo;
import org.jetbrains.skia.Paint;
import org.jetbrains.skia.Rect;
import org.jetbrains.skia.SamplingMode;
import org.jetbrains.skia.Shader;
import org.jetbrains.skia.Surface;

import dev.t1m3.qplayer.bridge.PlayerController;
import dev.t1m3.qplayer.lyric.LyricConfig;
import dev.t1m3.qplayer.lyric.LyricLine;
import dev.t1m3.qplayer.lyric.LyricSettings;
import dev.t1m3.qplayer.lyric.tempera.SkiaTemperaGraphics;
import dev.t1m3.qplayer.lyric.tempera.TemperaCompositor;
import dev.t1m3.qplayer.lyric.tempera.TemperaFrame;
import dev.t1m3.qplayer.lyric.tempera.TemperaHostPage;
import dev.t1m3.qplayer.lyric.tempera.TemperaTuning;

import java.util.List;
import java.util.Objects;

/**
 * Per-frame compositor for the host-drawn lyric page: the fluid SkSL backdrop and
 * the per-syllable lyric column sliding up over the scene, or the Tempera page
 * fading over it when that route is open. The page chrome (title, progress,
 * transport, cover) is not drawn here; the host lays it over this layer and keeps
 * it in step through the controller properties published below.
 *
 * <p>Entry points, all on the owning render thread (no synchronization):
 * <ul>
 *   <li>{@link #composite(Canvas, PlayerController, LyricSettings, DirectContext, float, int, int, long)}
 *       draws one frame into a {@code fbW x fbH} device-pixel canvas. {@code uiScale}
 *       maps logical px to device px, {@code nowNanos} is the frame time
 *       ({@link System#nanoTime()} clock) and {@code ctx} the GPU context behind the
 *       canvas, or null on a raster canvas. Each frame it publishes
 *       {@code lyricSlide}, {@code lyricProgress} and {@code lyricFullWidth} on the
 *       controller. The host reads {@link #temperaOpacity()} from the same frame.</li>
 *   <li>{@link #lyricRenderer()} receives the host's scroll and seek gestures, gated by
 *       {@link #lyricsScrollable}.</li>
 *   <li>{@link #invalidateGpuContext()} before the GPU context goes away,
 *       {@link #onRenderResumed()} after the render loop restarts, {@link #dispose()}
 *       with the scene.</li>
 * </ul>
 */
public final class LyricCompositor {

    // Reserved height (logical px) for the lyric-page transport bar at the bottom
    // (portrait, where the transport sits under the lyrics).
    private static final float L_TRANSPORT_H = 136f;
    // Landscape lyric column insets: the column moves to the right half and the
    // cover + transport live in the page chrome on the left, so the column can run
    // nearly the full height. Kept in sync with the chrome and lyricsScrollable.
    private static final float L_LANDSCAPE_TOP = 24f;
    private static final float L_LANDSCAPE_BOTTOM = 24f;
    // Full-width layout: no cover, so the chrome becomes a band along the bottom
    // (title/artist, transport, progress) and the column reserves its height
    // instead of the left half's width. Kept in sync with the chrome.
    private static final float L_FULLWIDTH_BOTTOM = 152f;
    // Time constant (seconds) for the change between the two layouts.
    //
    // The column does NOT tween its width across it. The renderer's layout cache is
    // keyed on the column width and rebuilds at 8 lines a frame, so a width that
    // moves every frame restarts that rebuild every frame and the lyrics never
    // finish shaping — the whole transition would be blank. Instead the geometry
    // snaps once, at the halfway point, under a fade: the column dips out, re-wraps
    // while it is invisible, and comes back in the new layout, which is the same
    // move the page already makes when switching between cover and lyrics.
    private static final float FULLWIDTH_TAU = 0.14f;
    // Carve-out for the chrome's top-right icon button row (offset-adjust +
    // cover-mode toggle, 40px icon buttons side by side with ~6px gaps/margins):
    // in landscape the scrollable band starts only L_LANDSCAPE_TOP below the top,
    // which clips the bottom of that row. Without this the buttons' own pointer-down
    // is intermittently swallowed by the tap-to-seek/drag-to-scroll gesture below
    // instead of reaching the controls. Grown with the row: 56 for one button, 108
    // once the cover-mode button joined it, now 154 for three
    // (3 x 40px + two 6px gaps + the 6px margin, plus slack).
    private static final float OFFSET_BTN_CORNER_W = 154f;
    private static final float OFFSET_BTN_CORNER_H = 52f;
    // The same carve-out on the other side, for the close button. Only needed in
    // the full-width layout: everywhere else the scrollable band starts at the
    // half-width mark, which already leaves that corner to the chrome.
    private static final float BACK_BTN_CORNER_W = 56f;

    private final LyricRenderer lyricRenderer = new LyricRenderer();
    private final FluidBackground fluidBg = new FluidBackground(System.nanoTime());
    private final TemperaHostPage temperaPage = new TemperaHostPage();
    private SkiaTemperaGraphics temperaGraphics;
    private TemperaTuning temperaTuning;

    private List<LyricLine> lastLyrics;
    private float lyricSlide;

    // Wall-clock extrapolation of the coarse backend position for smooth lyric motion.
    // The clock uses PlayerController's actual-started state, not its play-button intent:
    // lyrics can finish loading before an async audio source has made a sound.
    private long lyRawLast = -1;
    private boolean lyClockRunningLast;
    private long lyBaseMs;
    private long lyBaseNanos;
    private long lyPlaybackRevision = -1L;
    private long lyClockSeekRevision = -1L;
    private long lySeekRevision = -1L;

    // Edge-fade gradient + mask paint, cached by column top + height.
    private float lyShaderColH = -1f;
    private float lyShaderTopY = -1f;
    private Shader lyFadeShader;
    private final Paint lyMaskPaint = new Paint();

    // Apple-Music progressive edge blur (opt-in). The column is drawn twice with two
    // COMPLEMENTARY masks that never overlap: a blurred copy kept only at the edges, and a
    // sharp copy kept only across a plateau around the active line. Neither is a solid base
    // under the other, so the edges read as a real blur (no sharp glyphs bleeding through)
    // and the active line stays perfectly clean (no blurred halo — that halo was the glow
    // artefact). The masks ramp smoothly, so the sharp->blur transition is a continuous
    // vertical gradient, not per-line steps. Peak blur scales with the font size; masks are
    // cached by column geometry.
    private static final float EDGE_BLUR_SIGMA_RATIO = 0.11f; // blur sigma = fontSize × this
    // Crossfade stops as a fraction of column height, centred on the active line
    // (ALIGN_POSITION 0.35): sharp across 0.26–0.44, blur toward both edges.
    private static final float[] BAND_STOPS = {0f, 0.26f, 0.44f, 0.70f, 1f};
    // The edge blur runs on a thumbnail; see ThumbnailBlur for the factor and the numbers
    // behind it (the same shape as HyperOS' 缩略图 blur).
    private final Paint blurBasePaint = new Paint();
    // Column snapshot: rendered once per frame in device space, blitted twice (blurred +
    // sharp). Allocated to fit and reused while it still fits, so the per-frame device
    // size changes of the zoom/slide transitions do not reallocate it every frame.
    private final Paint columnBlurPaint = new Paint();
    private Surface columnSurface;
    private int columnSurfaceW = -1, columnSurfaceH = -1;
    // Where this frame's snapshot sits: device rect rounded out to whole pixels, derived
    // from the CTM below. Rects are rebuilt only when that placement changes.
    private int columnDevL, columnDevT, columnDevW = -1, columnDevH = -1;
    private float columnSx, columnSy, columnTx, columnTy;
    private Rect columnSrcRect;   // (0, 0, devW, devH) in the snapshot
    private Rect columnDevRect;   // the same pixels on the device
    private Rect columnLocalRect; // the same pixels in the column's local space
    private ImageFilter blurFilter;
    private float blurSigmaApplied = -1f;
    private Shader blurBandShader;  // opaque at edges, transparent in the focus band
    private Shader sharpBandShader; // the complement — opaque in the focus band
    // True while the page's graphics caches have been released because it is closed.
    // The column snapshot is page-sized at device density (~15 MB at 800x1280 dp, 2x)
    // and the per-row glyph rasters add ~1 MB each, so keeping them for the life of the
    // process while the user browses elsewhere is pure waste: they are re-created on the
    // first frame that draws the page again.
    private boolean pageCachesReleased;
    private float bandShaderColH = -1f;
    private float bandShaderTopY = -1f;
    private float bandFracTop = -1f, bandFracBottom = -1f; // cached lit-band fractions
    private final float[] bandStops = new float[4];
    private final int[] blurBandColors = new int[4];
    private final int[] sharpBandColors = new int[4];
    // Crossfade width beyond the lit band, as a fraction of column height: the sharp
    // plateau covers the lit lines, then ramps to full blur over this distance.
    private static final float BAND_RAMP = 0.24f;

    // Lyrics-column zoom transition: eases 1 -> 0 when a track goes cover-only and back,
    // so the host lyric column scales + fades in lockstep with the chrome cover's zoom
    // (SPlayer's whole-content zoom). TAU sets the settle time (~200 ms).
    private static final float LYRIC_ZOOM_TAU = 0.13f;
    // Track-switch reveal for the incoming lyric column. The page holds its layout
    // and blanks the column while the new track's lyrics are fetched (see
    // PlayerController.clearLyricsPending), so without this the first line simply
    // pops into place. A short fade + a few dp of rise reads as the column settling
    // in, and costs nothing extra: both ride on the layer that is already being
    // composited, no new pass, no second animating subtree.
    private static final float TRACK_REVEAL_TAU = 0.085f;   // ~250 ms to settle
    private static final float TRACK_REVEAL_RISE = 14f;     // dp, start offset
    private float trackReveal = 1f;
    private long trackRevealNs;
    // Track whose lyrics last triggered (or were exempted from) the reveal. Keyed on the
    // track, not the lyric list: one track can publish twice (cache, then network).
    private String trackRevealMediaId;
    private float lyricShow = 0f;
    private long lyricShowNs = 0L;
    private final Paint lyLayerPaint = new Paint();
    private Rect backdropClipRect;
    private float backdropClipW = -1f, backdropClipH = -1f;

    // Cached lyric-column rect + cover-key string (both were rebuilt every frame).
    private Rect lyColRect;
    private float lyColW = -1f, lyColH = -1f, lyColTopY = -1f, lyColLeft = -1f;
    // Last published cover-only flag, read by lyricsScrollable off the input thread.
    private boolean coverOnlyCached;
    // Eased 0..1 between the classic (lyrics in the right half) and full-width
    // layouts. Drives the chrome crossfade and the column's fade; the column's
    // GEOMETRY follows fullWidthApplied instead, which flips once at the midpoint.
    private float fullWidthEase;
    // The layout actually in force. Read by lyricsScrollable off the input thread.
    private volatile boolean fullWidthApplied;
    private long fullWidthNs;
    private Object lyKeyTitle, lyKeyUrl;
    private String lyCoverKey;

    /** The host-drawn lyric renderer; the shell feeds it scroll/seek gestures. */
    public LyricRenderer lyricRenderer() {
        return lyricRenderer;
    }

    /** Release scene-lifetime CPU/native resources. Must run on the owning render
     * thread after GPU-context caches have been invalidated. */
    public void dispose() {
        closeColumnSurface();
        releaseTempera();
        fluidBg.dispose();
        lyricRenderer.dispose();
        if (lyFadeShader != null) {
            lyFadeShader.close();
            lyFadeShader = null;
        }
        if (blurBandShader != null) {
            blurBandShader.close();
            blurBandShader = null;
        }
        if (sharpBandShader != null) {
            sharpBandShader.close();
            sharpBandShader = null;
        }
        if (blurFilter != null) {
            blurFilter.close();
            blurFilter = null;
        }
        lyMaskPaint.close();
        blurBasePaint.close();
        columnBlurPaint.close();
        lyLayerPaint.close();
    }

    /** Render-thread recreation resumes at a discontinuous playback position. */
    public void onRenderResumed() {
        lyricRenderer.easeScrollOnNextRender();
    }

    /** Eased open fraction (0 closed, 1 fully covering the scene), for gesture gating. */
    public float lyricSlide() {
        return lyricSlide;
    }

    /** Lyric column top, in logical px: the status-bar inset plus the chrome's title band. */
    public float lyricTopY(float topInset) {
        return topInset + 144f;
    }

    /** Whether a touch/drag at logical {@code (x,y)} should scroll the lyric column: the
     *  page must be fully open and the point inside the lyric band. In landscape the
     *  column is the right half only (the left half holds the cover + transport),
     *  and a cover-only track has no column to scroll. */
    public boolean lyricsScrollable(float x, float y, float surfaceWLogical,
                                    float surfaceHeightLogical, float topInset) {
        if (lyricSlide < 0.99f || !lyricRenderer.hasLines()) return false;
        if (surfaceWLogical > surfaceHeightLogical) {
            if (coverOnlyCached) return false;
            if (x >= surfaceWLogical - OFFSET_BTN_CORNER_W && y <= topInset + OFFSET_BTN_CORNER_H) {
                return false;
            }
            boolean wide = fullWidthApplied;
            if (wide && x <= BACK_BTN_CORNER_W && y <= topInset + OFFSET_BTN_CORNER_H) {
                return false;
            }
            float topY = topInset + L_LANDSCAPE_TOP;
            float bottomY = surfaceHeightLogical
                    - (wide ? L_FULLWIDTH_BOTTOM : L_LANDSCAPE_BOTTOM);
            return x >= (wide ? 0f : surfaceWLogical * 0.5f) && y >= topY && y <= bottomY;
        }
        // Portrait's counterpart to the landscape branch's coverOnlyCached check
        // above: a cover-only track/view has no lyric column here either, and
        // without this the tap-to-seek gesture claimed the whole band regardless,
        // swallowing taps on the centred cover (and the pointer-down was read as a
        // seek, moving playback position) before the chrome ever saw them.
        if (coverOnlyCached) return false;
        float topY = lyricTopY(topInset);
        float bottomY = surfaceHeightLogical - L_TRANSPORT_H;
        return y >= topY && y <= bottomY;
    }

    /**
     * Draw one frame of the lyric page (or the Tempera page over it) into a
     * {@code fbW x fbH} device-pixel canvas. {@code ctx} is the GPU context behind
     * the canvas, used for the backdrop's offscreen passes and the edge-blur
     * snapshot; null on a raster canvas.
     */
    public void composite(Canvas canvas, PlayerController controller, LyricSettings settings,
                          DirectContext ctx, float uiScale, int fbW, int fbH, long nowNanos) {
        boolean temperaOpen = controller != null && Boolean.TRUE.equals(controller.temperaOpen.peek());
        temperaPage.advanceFade(temperaOpen, nowNanos);
        if (temperaOpen || temperaOpacity() > 0f) {
            configureTempera(settings);
            if (temperaGraphics == null) temperaGraphics = new SkiaTemperaGraphics();
            temperaGraphics.bind(canvas);
            try {
                TemperaCompositor.composite(temperaGraphics, temperaPage, TemperaFrame.capture(controller),
                        uiScale, fbW, fbH, settings == null || settings.resolvedDarkValue(), nowNanos,
                        () -> drawLyricOverlay(canvas, controller, settings, ctx, uiScale, fbW, fbH, nowNanos));
            } finally {
                temperaGraphics.bind(null);
            }
        } else {
            releaseTempera();
            drawLyricOverlay(canvas, controller, settings, ctx, uiScale, fbW, fbH, nowNanos);
        }
    }

    /** The current Tempera fade, in [0, 1], on the render thread. */
    public float temperaOpacity() {
        return temperaPage.opacity();
    }

    private void configureTempera(LyricSettings settings) {
        int stretch = settings == null ? 50 : settings.temperaGlyphSettleStretch();
        float settle = Math.max(0f, Math.min(1f, stretch / 100f));
        boolean wholeLine = settings != null && settings.temperaWholeLine();
        boolean images = settings != null && settings.temperaImages();
        if (temperaTuning == null || temperaTuning.glyphSettleStretch != settle
                || temperaTuning.wholeLineLyrics != wholeLine || temperaTuning.layerImagesEnabled != images) {
            temperaTuning = new TemperaTuning();
            temperaTuning.glyphSettleStretch = settle;
            temperaTuning.wholeLineLyrics = wholeLine;
            temperaTuning.layerImagesEnabled = images;
        }
        temperaPage.configure(temperaTuning, settings == null ? 1f : settings.lyricFontSize() / 28f,
                settings != null && settings.lyricBgStatic());
    }

    // Host-drawn lyric page: a fluid (SkSL, cover-keyed) backdrop with the
    // LyricRenderer on top, sliding up over the scene. Runs every frame so the
    // slide + scroll springs animate.
    private void drawLyricOverlay(Canvas canvas, PlayerController controller,
                                  LyricSettings settings, DirectContext ctx,
                                  float uiScale, int fbW, int fbH, long nowNanos) {
        if (controller == null) return;
        boolean open = Boolean.TRUE.equals(controller.lyricsOpen.peek());
        float target = open ? 1f : 0f;
        // The lyric page is a spatial bottom sheet, independent of the navigation
        // page preset. Ease a little more slowly than the old 0.22 response while
        // retaining the same interruptible, frame-stable approach.
        lyricSlide += (target - lyricSlide) * 0.18f;
        if (Math.abs(target - lyricSlide) < 0.002f) lyricSlide = target;
        // Publish so the chrome fades in/out in lockstep. set() no-ops on an
        // unchanged value, so once settled-closed this stops notifying.
        controller.lyricSlide.set((double) lyricSlide);
        // Closed and settled: nothing more to draw. RETURN BEFORE touching
        // lyricProgress — it changes every frame while playing, and setting it would
        // notify every frame for a page nobody sees.
        if (lyricSlide <= 0.001f && !open) {
            if (!pageCachesReleased) releasePageCaches();
            return;
        }
        pageCachesReleased = false;

        // Per-frame playback fraction for the chrome's progress bar and the word
        // renderer. backend.position() is coarse, so extrapolate with wall-clock time.
        // Crucially, isLyricClockRunning() stays false until backend.onStarted, then
        // follows the backend's real playback state. UI `playing` is only user intent:
        // it can lead audio during loading and turns false before a pause fade finishes.
        long durMs = controller.durationMs.peek();
        boolean clockRunning = controller.isLyricClockRunning();
        long raw = controller.lyricClockPosition();
        long playbackRevision = controller.playbackRevision();
        long clockSeekRevision = controller.seekRevision();
        boolean discontinuity = playbackRevision != lyPlaybackRevision
                || clockSeekRevision != lyClockSeekRevision;
        if (discontinuity || raw != lyRawLast || clockRunning != lyClockRunningLast) {
            lyRawLast = raw;
            lyClockRunningLast = clockRunning;
            lyBaseMs = raw;
            lyBaseNanos = nowNanos;
            lyPlaybackRevision = playbackRevision;
            lyClockSeekRevision = clockSeekRevision;
        }
        long predMs = clockRunning ? lyBaseMs + (nowNanos - lyBaseNanos) / 1_000_000L : lyBaseMs;
        if (durMs > 0 && predMs > durMs) predMs = durMs;
        double progress = durMs > 0 ? Math.min(1.0, predMs / (double) durMs) : 0.0;
        Double lastProgress = controller.lyricProgress.peek();
        if (lastProgress == null || Math.abs(progress - lastProgress) >= 0.0002) {
            controller.lyricProgress.set(progress);
        }

        // Re-feed the renderer when the track's lyric list changes (identity).
        List<LyricLine> lyObj = controller.lyrics.peek();
        if (lyObj != lastLyrics) {
            lastLyrics = lyObj;
            lyricRenderer.setLyrics(lastLyrics);
        }
        String mediaId = controller.currentMediaId.peek();
        if (lyObj != null && !lyObj.isEmpty() && !Objects.equals(mediaId, trackRevealMediaId)) {
            trackRevealMediaId = mediaId;
            // A new track's lyrics landed on the open page: rise + fade them in rather
            // than popping. While the page itself is still sliding in, that slide is
            // the reveal; a second one would replay after every reopen.
            if (lyricSlide >= 0.99f) {
                trackReveal = 0f;
                trackRevealNs = nowNanos;
            }
        }

        float w = fbW / uiScale;
        float h = fbH / uiScale;
        float topInset = settings != null ? settings.topInset() : 0f;

        // Lyric-column geometry by orientation. Portrait stacks the column full-width
        // between the chrome's title and transport bands; landscape moves it to the right
        // half (the chrome draws cover + transport on the left). A cover-only track
        // (no lyrics / instrumental) drops the side column in landscape so the cover
        // can center. Kept in sync with the chrome and lyricsScrollable.
        boolean landscape = w > h;
        // OR'd with the user's manual lyrics/cover toggle (the chrome's cover button /
        // tap-cover-to-return) — see PlayerController.coverModeManual.
        boolean coverOnly = Boolean.TRUE.equals(controller.lyricsCoverOnly.peek())
                || Boolean.TRUE.equals(controller.coverModeManual.peek());
        coverOnlyCached = coverOnly;
        // Full-width is a wide-window layout, and it has nothing to say about a
        // track with no lyrics — that view is the cover, which this mode removes.
        boolean fullWidth = !coverOnly && landscape && settings != null
                && settings.lyricFullWidth();
        float fullWidthTarget = fullWidth ? 1f : 0f;
        if (lyricSlide < 0.99f || fullWidthNs == 0L) {
            // Don't run the layout change underneath the page's own open/close
            // slide: one movement at a time reads as deliberate, two as a glitch.
            fullWidthEase = fullWidthTarget;
            fullWidthApplied = fullWidth;
        } else {
            float dt = (nowNanos - fullWidthNs) / 1_000_000_000f;
            if (dt > 0.05f) dt = 0.05f;
            if (dt > 0f) {
                fullWidthEase += (fullWidthTarget - fullWidthEase)
                        * (1f - (float) Math.exp(-dt / FULLWIDTH_TAU));
            }
            if (Math.abs(fullWidthEase - fullWidthTarget) < 0.002f) {
                fullWidthEase = fullWidthTarget;
            }
            // Swap the layout at the bottom of the fade, where nothing is visible.
            fullWidthApplied = fullWidthEase >= 0.5f;
        }
        fullWidthNs = nowNanos;
        // The chrome rides the host's own eased value rather than an animation of
        // its own, so the bottom band and the column cannot drift out of step.
        controller.lyricFullWidth.set((double) fullWidthEase);
        // How visible the column is mid-swap: 1 settled either way, 0 at the
        // halfway point where the geometry changes under it.
        float fullWidthSwap = Math.abs(2f * fullWidthEase - 1f);
        // Where the column is DRAWN slides continuously between the two layouts
        // even though the layout itself snaps at the halfway point: the drawn
        // origin follows the eased value, and the offset from the snapped origin
        // is a plain canvas translation. Both halves therefore describe the same
        // absolute travel, so the column glides across the page instead of
        // dissolving in place, and the alpha dip only has to hide the re-wrap at
        // the instant the two halves meet.
        float classicLeftEdge = w * 0.5f;
        float drawnLeftEdge = classicLeftEdge * (1f - fullWidthEase);
        float columnSlide = drawnLeftEdge - (fullWidthApplied ? 0f : classicLeftEdge);
        // Unassigned lines centre in the full-width layout; a left-aligned line
        // would leave two thirds of a wide window empty. Duet lines keep their own
        // side either way — that split is the whole point of the channel.
        lyricRenderer.setMainAlign(fullWidthApplied ? 0.5f : 0f);

        float pad = 28f;
        float colLeft, colTopY, colW, colH;
        if (landscape) {
            colLeft = fullWidthApplied ? 0f : w * 0.5f;
            colTopY = topInset + L_LANDSCAPE_TOP;
            colW = (w - colLeft) - 2f * pad;
            colH = h - colTopY
                    - (fullWidthApplied ? L_FULLWIDTH_BOTTOM : L_LANDSCAPE_BOTTOM);
        } else {
            colLeft = 0f;
            colTopY = lyricTopY(topInset);
            colW = w - 2f * pad;
            colH = h - colTopY - L_TRANSPORT_H;
        }
        ensureLyricShaders(colTopY, colH);
        int sc = canvas.save();
        canvas.scale(uiScale, uiScale);

        // The page always slides up from the bottom over the main scene. The chrome
        // uses this same smoothstep progress, so both layers stay locked.
        float ease = lyricSlide * lyricSlide * (3f - 2f * lyricSlide); // smoothstep
        canvas.translate(0f, (1f - ease) * h);

        // 1) fluid backdrop, keyed by the current track. The key only changes on a
        // track switch, so rebuild the concatenated string only when an input does.
        byte[] cover = controller.coverBytes.peek();
        Object title = controller.title.peek();
        Object coverUrl = controller.coverUrl.peek();
        if (lyCoverKey == null || title != lyKeyTitle || coverUrl != lyKeyUrl) {
            lyKeyTitle = title;
            lyKeyUrl = coverUrl;
            lyCoverKey = title + "|" + coverUrl;
        }
        boolean bgStatic = settings != null && settings.lyricBgStatic();
        int bgStyle = settings != null
                ? settings.lyricBgStyle() : FluidBackground.STYLE_MESH_GRADIENT;
        int bgSaturation = settings != null ? settings.lyricBgSaturation() : 100;
        if (backdropClipRect == null || backdropClipW != w || backdropClipH != h) {
            backdropClipRect = Rect.makeWH(w, h);
            backdropClipW = w;
            backdropClipH = h;
        }
        int bgClip = canvas.save();
        canvas.clipRect(backdropClipRect);
        fluidBg.render(canvas, ctx, uiScale, w, h, cover, lyCoverKey,
                nowNanos, bgStatic, bgStyle, bgSaturation);
        canvas.restoreToCount(bgClip);

        // 2) the lyrics column. The title (top band) and transport (bottom band) are
        // the chrome's, drawn on top of this; only the lyrics column is host-drawn.
        // Render into a layer, then multiply a vertical alpha gradient (DST_IN) so
        // lines fade toward the top/bottom edges. Skipped entirely for a cover-only
        // track (no lyrics / instrumental) in EITHER orientation — the chrome's cover
        // shows in its place (centered portrait, on the left in landscape).
        // Ease the column's zoom state toward 1 (has lyrics) or 0 (cover-only), so the
        // switch scales + fades the whole lyric layer instead of it just blinking out.
        float zoomTarget = coverOnly ? 0f : 1f;
        if (lyricShowNs != 0L) {
            float dt = (nowNanos - lyricShowNs) / 1_000_000_000f;
            if (dt > 0.05f) dt = 0.05f;
            if (dt > 0f) lyricShow += (zoomTarget - lyricShow) * (1f - (float) Math.exp(-dt / LYRIC_ZOOM_TAU));
        } else {
            lyricShow = zoomTarget;
        }
        lyricShowNs = nowNanos;
        if (Math.abs(lyricShow - zoomTarget) < 0.002f) lyricShow = zoomTarget;

        if (lyricShow > 0.001f) {
            if (lyColRect == null || lyColLeft != colLeft || lyColTopY != colTopY
                    || lyColW != w || lyColH != colH) {
                lyColRect = Rect.makeXYWH(colLeft, colTopY, w - colLeft, colH);
                lyColLeft = colLeft;
                lyColTopY = colTopY;
                lyColW = w;
                lyColH = colH;
            }
            // While the column is sliding between layouts it reaches outside its
            // own snapped box, and the layer bounds would cut it off mid-travel.
            // Widen them to the page for those few frames only — a permanently
            // page-wide layer would cost the composite every frame.
            Rect colRect = fullWidthSwap < 0.999f
                    ? Rect.makeXYWH(0f, colTopY, w, colH) : lyColRect;
            // Reuse predMs (computed above for the progress bar), NOT
            // controller.position() directly — that's raw backend.position(), which
            // is 0 while paused/not-yet-resumed (e.g. right after a session restore)
            // even though positionMs correctly holds the restored position. Using it
            // here left the lyric column always rendering from the very start.
            long pos = predMs - LyricConfig.instance.offsetMs.getValue();
            long seekRevision = controller.seekRevision();
            if (lySeekRevision < 0L) {
                // First lyric-page render has no previous visual position to animate from.
                lySeekRevision = seekRevision;
            } else if (seekRevision != lySeekRevision) {
                lySeekRevision = seekRevision;
                lyricRenderer.easeSeekOnNextRender();
            }
            // Alpha-composite the whole column at lyricShow, and zoom it 0.95 -> 1 about
            // its own centre — matching the chrome cover's zoom on the opposite side.
            // fullWidthSwap dips to 0 while the layout changes underneath. The
            // column is still RENDERED at alpha 0 rather than skipped, so the
            // renderer's incremental re-wrap runs during the invisible window and
            // the lyrics are already shaped when they fade back in.
            // sqrt, so the dip is spent almost entirely at the seam: the column
            // stays readable for most of the travel and only blinks where the
            // line wrapping actually changes.
            if (trackReveal < 1f) {
                float rdt = trackRevealNs != 0L ? (nowNanos - trackRevealNs) / 1_000_000_000f : 1f;
                trackRevealNs = nowNanos;
                if (rdt > 0.05f) rdt = 0.05f;
                if (rdt > 0f) {
                    trackReveal += (1f - trackReveal) * (1f - (float) Math.exp(-rdt / TRACK_REVEAL_TAU));
                }
                if (trackReveal > 0.999f) trackReveal = 1f;
            }
            int alpha = Math.round(Math.max(0f, Math.min(1f,
                    lyricShow * (float) Math.sqrt(fullWidthSwap) * trackReveal)) * 255f);
            lyLayerPaint.setAlpha(alpha);
            int lc = canvas.saveLayer(colRect, alpha < 255 ? lyLayerPaint : null);
            float s = 0.95f + 0.05f * lyricShow;
            float cx = colLeft + (w - colLeft) * 0.5f;
            float cy = colTopY + colH * 0.5f;
            int zc = canvas.save();
            canvas.translate(cx, cy);
            canvas.scale(s, s);
            canvas.translate(-cx, -cy);
            // The layout swap travels instead of dissolving: this is the offset
            // between where the column is drawn and where its snapped layout puts
            // it, and it is 0 the moment the transition settles.
            if (columnSlide != 0f) canvas.translate(columnSlide, 0f);
            // Track-switch rise, under the same alpha: the column drifts up into
            // its resting place while it fades in.
            if (trackReveal < 1f) canvas.translate(0f, (1f - trackReveal) * TRACK_REVEAL_RISE);
            // The edge blur used to be gated off for the ~200-300 ms the cover<->lyrics
            // switch is moving: it cost three nested saveLayers and rendered the column
            // TWICE (one shader draw per visible syllable each), and with no dirty-rect
            // rendering in this engine two heavy things animating at once is what janks.
            // It now renders the column ONCE into an offscreen surface and blits that
            // snapshot twice - sharp for the focus band, half-resolution thumbnail
            // gaussian for the edges - so it stays on through the transition instead of
            // popping in the moment the motion lands. See drawProgressiveBlurColumn.
            if (Boolean.TRUE.equals(LyricConfig.instance.edgeBlur.getValue())) {
                drawProgressiveBlurColumn(canvas, ctx, colRect, colLeft + pad, colTopY, colW, colH, pos);
            } else {
                lyricRenderer.render(canvas, colLeft + pad, colTopY, colW, colH, pos);
            }
            canvas.restoreToCount(zc);
            applyColumnMask(canvas, lyFadeShader);
            canvas.restoreToCount(lc);
        }

        canvas.restoreToCount(sc);
    }

    // Progressive edge blur: one render of the column into an offscreen surface, then
    // two blits of that snapshot — the blurred copy (kept at the edges) and the sharp
    // one (kept in the focus band), each masked with its complementary vertical
    // gradient. Rendering the column ONCE instead of twice is the point: a column
    // render is one shader draw per syllable, and this path used to pay for two of
    // them plus four full-column layers every frame.
    private void drawProgressiveBlurColumn(Canvas canvas, DirectContext ctx, Rect colRect,
                                           float leftX, float colTopY, float colW, float colH,
                                           long pos) {
        float sigma = Math.max(1f, LyricConfig.instance.lyricFontSize.getValue() * EDGE_BLUR_SIGMA_RATIO);
        ensureBlurFilter(sigma);

        Surface snapshot = renderColumnToSurface(canvas, ctx, colRect, leftX, colTopY, colW, colH, pos);
        if (snapshot == null) {
            // No offscreen surface, or a transform the device-space snapshot cannot
            // express: keep the original two-render, three-layer path. Same pixels,
            // just slower.
            int mb = canvas.saveLayer(colRect, null);
            int b = canvas.saveLayer(colRect, blurBasePaint);
            lyricRenderer.render(canvas, leftX, colTopY, colW, colH, pos);
            canvas.restoreToCount(b);
            ensureBandShaders(colTopY, colH, lyricRenderer.litBandBounds());
            applyColumnMask(canvas, blurBandShader);
            canvas.restoreToCount(mb);

            int ms = canvas.saveLayer(colRect, null);
            lyricRenderer.render(canvas, leftX, colTopY, colW, colH, pos);
            applyColumnMask(canvas, sharpBandShader);
            canvas.restoreToCount(ms);
            return;
        }
        LyricSkia.setCanvas(canvas);

        try (Image image = snapshot.makeImageSnapshot()) {
            // Blurred copy, kept only at the edges. The thumbnail gaussian rides on
            // the blit itself, so no extra layer is needed around it. Drawn under the
            // page transform (to the local rect covering the snapshot's pixels) so the
            // blur sigma keeps scaling with it; the blur hides any resampling here.
            int mb = canvas.saveLayer(colRect, null);
            columnBlurPaint.setImageFilter(blurFilter);
            canvas.drawImageRect(image, columnSrcRect, columnLocalRect,
                    SamplingMode.Companion.getLINEAR(), columnBlurPaint, true);
            columnBlurPaint.setImageFilter(null);
            // Build the band from THIS frame's lit lines (render just refreshed them), so
            // the sharp plateau covers the whole active group rather than one anchor line.
            ensureBandShaders(colTopY, colH, lyricRenderer.litBandBounds());
            applyColumnMask(canvas, blurBandShader);
            canvas.restoreToCount(mb);

            // Sharp copy, kept only across the focus band (complementary mask, no overlap).
            // Copied 1:1 onto the whole device pixels it was rendered for, so the focus
            // band is never resampled at a fractional offset or a non-100% UI scale.
            int ms = canvas.saveLayer(colRect, null);
            int m = canvas.save();
            canvas.resetMatrix();
            canvas.drawImageRect(image, columnSrcRect, columnDevRect,
                    SamplingMode.Companion.getDEFAULT(), null, true);
            canvas.restoreToCount(m);
            applyColumnMask(canvas, sharpBandShader);
            canvas.restoreToCount(ms);
        }
    }

    /** Render the column once into a cached offscreen surface, in device space: the
     *  snapshot's pixel grid is the device's, offset by the whole-pixel origin of
     *  {@code colRect} under the current transform (zoom and slide included), so the
     *  sharp copy can be put back without resampling. The surface lives on {@code ctx}
     *  when there is one, in CPU memory otherwise, matching the canvas it is drawn
     *  back into. Returns null when the surface cannot be allocated or the transform is
     *  not an axis-aligned scale + translate. */
    private Surface renderColumnToSurface(Canvas canvas, DirectContext ctx, Rect colRect,
                                          float leftX, float colTopY, float colW, float colH,
                                          long pos) {
        float[] ctm = SkiaInterop.localToDevice(canvas);
        if (!placeColumnSnapshot(ctm, colRect)) return null;
        int sw = columnDevW, sh = columnDevH;
        if (columnSurface == null || sw > columnSurfaceW || sh > columnSurfaceH
                || (long) columnSurfaceW * columnSurfaceH > 2L * sw * sh) {
            closeColumnSurface();
            try {
                columnSurface = ctx != null
                        ? Surface.Companion.makeRenderTarget(ctx, false,
                                ImageInfo.Companion.makeN32Premul(sw, sh))
                        : Surface.Companion.makeRasterN32Premul(sw, sh);
            } catch (Throwable t) {
                columnSurface = null;
            }
            if (columnSurface == null) return null;
            columnSurfaceW = sw;
            columnSurfaceH = sh;
        }
        Canvas c = columnSurface.getCanvas();
        c.clear(0);
        int saved = c.save();
        c.translate(-columnDevL, -columnDevT);
        SkiaInterop.concat(c, ctm);
        lyricRenderer.render(c, leftX, colTopY, colW, colH, pos);
        c.restoreToCount(saved);
        return columnSurface;
    }

    /** Derive this frame's device placement of the column snapshot from the CTM
     *  (row-major 3x3). False when the transform is not a positive axis-aligned scale +
     *  translate, which the whole-pixel device rect cannot represent. */
    private boolean placeColumnSnapshot(float[] m, Rect colRect) {
        float sx = m[0], sy = m[4], tx = m[2], ty = m[5];
        if (m[1] != 0f || m[3] != 0f || m[6] != 0f || m[7] != 0f || m[8] != 1f
                || !(sx > 0f) || !(sy > 0f) || !Float.isFinite(tx) || !Float.isFinite(ty)) {
            return false;
        }
        int l = (int) Math.floor(colRect.getLeft() * sx + tx);
        int t = (int) Math.floor(colRect.getTop() * sy + ty);
        int w = Math.max(1, (int) Math.ceil(colRect.getRight() * sx + tx) - l);
        int h = Math.max(1, (int) Math.ceil(colRect.getBottom() * sy + ty) - t);
        if (l == columnDevL && t == columnDevT && w == columnDevW && h == columnDevH
                && sx == columnSx && sy == columnSy && tx == columnTx && ty == columnTy) {
            return true;
        }
        if (w != columnDevW || h != columnDevH) columnSrcRect = Rect.makeWH(w, h);
        columnDevL = l;
        columnDevT = t;
        columnDevW = w;
        columnDevH = h;
        columnSx = sx;
        columnSy = sy;
        columnTx = tx;
        columnTy = ty;
        columnDevRect = Rect.makeXYWH(l, t, w, h);
        columnLocalRect = Rect.makeLTRB((l - tx) / sx, (t - ty) / sy,
                (l + w - tx) / sx, (t + h - ty) / sy);
        return true;
    }

    private void closeColumnSurface() {
        if (columnSurface != null) {
            columnSurface.close();
            columnSurface = null;
        }
        columnSurfaceW = -1;
        columnSurfaceH = -1;
    }

    /** Free the graphics caches this page owns while it is closed. Called from the
     *  closed-and-settled branch of {@link #drawLyricOverlay}, i.e. at most once per
     *  close; the next drawn frame allocates them again lazily (column snapshot on the
     *  first edge-blur frame, glyph rasters on the first animated row). */
    private void releasePageCaches() {
        pageCachesReleased = true;
        closeColumnSurface();
        lyricRenderer.releaseRasterCaches();
        // The backdrop's live render target and its cached static frame are GPU
        // allocations of the same kind (page-sized). They re-upload on the next
        // drawn frame; the 32x32 cover textures stay, they are kilobytes.
        fluidBg.invalidateGpuContext();
    }

    void applyColumnMask(Canvas canvas, Shader shader) {
        lyMaskPaint.setShader(shader);
        lyMaskPaint.setBlendMode(BlendMode.DST_IN);
        // A rect's antialiased edge only partially applies DST_IN at fractional
        // device coordinates, leaving a bright one-pixel fringe. Mask the whole
        // current layer instead; its bounds already constrain the work.
        canvas.drawPaint(lyMaskPaint);
        lyMaskPaint.setShader(null);
    }

    /** Blur filter for the edge-blur pass: gaussian on a 1/{@link ThumbnailBlur#SCALE}
     *  thumbnail of the column, then scaled back up (see {@link ThumbnailBlur}).
     *  Kept as a named entry point so the pixels can be asserted against the plain
     *  full-resolution gaussian in a unit test. */
    static ImageFilter edgeBlurFilter(float sigma) {
        return ThumbnailBlur.gaussian(sigma);
    }

    private void ensureBlurFilter(float sigma) {
        if (sigma == blurSigmaApplied && blurFilter != null) return;
        blurSigmaApplied = sigma;
        if (blurFilter != null) blurFilter.close();
        blurFilter = edgeBlurFilter(sigma);
        blurBasePaint.setImageFilter(blurFilter);
    }

    // Build the crossfade masks so the sharp plateau spans the currently-lit lines
    // (lit = screen-space {top, bottom}, or null → the fixed ALIGN-centred plateau).
    // The plateau then ramps to full blur over BAND_RAMP on each side. This is what
    // keeps every line of a multi-line active group sharp, not just the anchor line.
    private void ensureBandShaders(float topY, float colH, float[] lit) {
        float fTop, fBot;
        if (lit != null && colH > 0f) {
            fTop = (lit[0] - topY) / colH;
            fBot = (lit[1] - topY) / colH;
            if (fBot < fTop) { float m = fTop; fTop = fBot; fBot = m; }
        } else {
            fTop = BAND_STOPS[1];   // 0.26 — the original fixed plateau
            fBot = BAND_STOPS[2];   // 0.44
        }
        if (topY == bandShaderTopY && colH == bandShaderColH && blurBandShader != null
                && Math.abs(fTop - bandFracTop) < 0.004f && Math.abs(fBot - bandFracBottom) < 0.004f) {
            return;
        }
        bandShaderTopY = topY;
        bandShaderColH = colH;
        bandFracTop = fTop;
        bandFracBottom = fBot;
        if (blurBandShader != null) blurBandShader.close();
        if (sharpBandShader != null) sharpBandShader.close();
        monotonic(bandStops, fTop - BAND_RAMP, fTop, fBot, fBot + BAND_RAMP);
        int o = 0xFFFFFFFF, t = 0x00FFFFFF;
        blurBandColors[0] = o; blurBandColors[1] = t;
        blurBandColors[2] = t; blurBandColors[3] = o;
        sharpBandColors[0] = t; sharpBandColors[1] = o;
        sharpBandColors[2] = o; sharpBandColors[3] = t;
        blurBandShader = SkiaInterop.linearGradient(0f, topY, 0f, topY + colH,
                blurBandColors, bandStops);   // blur kept outside the plateau
        sharpBandShader = SkiaInterop.linearGradient(0f, topY, 0f, topY + colH,
                sharpBandColors, bandStops);   // sharp kept across the plateau
    }

    // Clamp four gradient stops into [0,1] and force them strictly increasing (Skia
    // rejects equal/out-of-order positions).
    private static void monotonic(float[] s, float s0, float s1, float s2, float s3) {
        s[0] = s0; s[1] = s1; s[2] = s2; s[3] = s3;
        float eps = 1e-4f;
        for (int i = 0; i < s.length; i++) {
            if (s[i] < 0f) s[i] = 0f;
            else if (s[i] > 1f) s[i] = 1f;
        }
        for (int i = 1; i < s.length; i++) {
            if (s[i] <= s[i - 1]) s[i] = Math.min(1f, s[i - 1] + eps);
        }
    }

    // Rebuild the cached lyric gradients only when the column top or height changes
    // (top tracks the status-bar inset, which can settle late; both change on a
    // portrait<->landscape flip).
    private void ensureLyricShaders(float topY, float colH) {
        if (topY == lyShaderTopY && colH == lyShaderColH && lyFadeShader != null) return;
        lyShaderTopY = topY;
        lyShaderColH = colH;
        if (lyFadeShader != null) lyFadeShader.close();
        float f = Math.min(0.4f, 40f / colH);
        lyFadeShader = SkiaInterop.linearGradient(
                0f, topY, 0f, topY + colH,
                new int[]{0x00FFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, 0x00FFFFFF},
                new float[]{0f, f, 1f - f, 1f});
    }

    /** Release context-bound caches before the host destroys its GPU context. */
    public void invalidateGpuContext() {
        closeColumnSurface();
        releaseTempera();
        fluidBg.invalidateGpuContext();
    }

    private void releaseTempera() {
        temperaPage.releaseResources();
        if (temperaGraphics != null) {
            temperaGraphics.close();
            temperaGraphics = null;
        }
    }
}
