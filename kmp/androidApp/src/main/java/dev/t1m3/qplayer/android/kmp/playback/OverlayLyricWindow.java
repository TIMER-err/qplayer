package dev.t1m3.qplayer.android.kmp.playback;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.widget.ImageButton;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import dev.t1m3.qplayer.android.kmp.MainActivity;
import dev.t1m3.qplayer.bridge.ControllerLock;
import dev.t1m3.qplayer.bridge.PlayerController;
import dev.t1m3.qplayer.i18n.I18n;
import dev.t1m3.qplayer.lyric.LyricLine;
import dev.t1m3.qplayer.lyric.LyricPlaybackClock;
import dev.t1m3.qplayer.lyric.LyricTimeline;
import dev.t1m3.qplayer.lyric.Syllable;
import dev.t1m3.qplayer.lyric.LyricConfig;
import dev.t1m3.qplayer.settings.SettingsCatalog;
import dev.t1m3.qplayer.settings.SettingsCore;
import dev.t1m3.qplayer.android.kmp.R;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Always-on-top lyric panel using {@code SYSTEM_ALERT_WINDOW}. No root, no
 * Xposed: the same overlay permission QQ Music uses for desktop lyrics.
 *
 * <p>Looks like the PC desktop lyric: a rounded Monet surface with a hairline
 * outline, previous / current / next rows (current one swept syllable by
 * syllable, translation tucked under it) and a cubic ease-out slide on line
 * changes. The painting is a port of {@code DesktopLyricRenderer} onto the
 * platform {@link Canvas}.
 */
public final class OverlayLyricWindow {

    private static volatile boolean wanted;
    private static volatile SettingsCore settings;
    /** The bridge owner thread: settings writes (the lock toggle) go through it. */
    private static volatile Executor owner;
    private static OverlayLyricWindow instance;

    private final Context app;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private LyricView view;
    private WindowManager.LayoutParams params;
    private boolean attached;
    private boolean hideOnPause;
    private float downRawX;
    private float downRawY;
    private int downX;
    private int downY;
    private boolean dragging;
    private View controls;
    private WindowManager.LayoutParams controlParams;
    private PlayerController controller;
    /** Cover seed and dark state the current palette was resolved for. */
    private String paletteKey;
    // Prefer display vsync. Some OEMs stop delivering it to an overlay when
    // the Activity backgrounds, so keep a main-Handler watchdog.
    private static final long VSYNC_TIMEOUT_MS = 48L;
    private static final long FALLBACK_FRAME_MS = 16L;
    private Choreographer choreographer;
    private boolean ticking;
    private boolean vsyncPending;
    private boolean timerFallback;
    private final Runnable frameTick = this::onTimerFrame;
    private final Choreographer.FrameCallback vsyncTick = this::onVsyncFrame;
    private final AtomicBoolean samplePending = new AtomicBoolean();
    // Only the controller owner thread replaces the sampled baseline.
    private Sample lastSample = Sample.EMPTY;

    /** Background style/lock effects outlive the Activity that exposes their UI.
     * These callbacks capture only application context and a main Handler.
     *
     * <p>Call before the bridge loads the settings: loading fires every hook with the
     * stored value, which applies the persisted enable state and style. */
    public static void bindSettings(Context context, SettingsCore core, Executor ownerThread) {
        settings = core;
        owner = ownerThread;
        Context app = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        core.registerAction("centerOverlayLyric", () -> main.post(() -> {
            app.getSharedPreferences("overlay.lyric", Context.MODE_PRIVATE)
                    .edit().putFloat("nx", 0.5f).apply();
            OverlayLyricWindow live = instance;
            if (live != null) live.centerHorizontally();
        }));
        core.onChange(SettingsCatalog.OVERLAY_LYRIC_HIDE_ON_PAUSE_KEY, value -> main.post(() -> {
            OverlayLyricWindow live = instance;
            if (live == null) return;
            live.hideOnPause = Boolean.TRUE.equals(value);
            live.syncPauseVisibility();
            live.scheduleFrame();
        }));
        core.onChange(SettingsCatalog.OVERLAY_LYRIC_KEY, value -> main.post(() -> {
            setWanted(app, Boolean.TRUE.equals(value));
            PlaybackService.refreshIfRunning();
        }));
        String[] styleKeys = {
                SettingsCatalog.OVERLAY_LYRIC_LOCKED_KEY,
                SettingsCatalog.OVERLAY_LYRIC_FONT_SIZE_KEY,
                SettingsCatalog.OVERLAY_LYRIC_WIDTH_KEY,
                SettingsCatalog.OVERLAY_LYRIC_BG_OPACITY_KEY,
                SettingsCatalog.OVERLAY_LYRIC_LINE_SPACING_KEY,
                SettingsCatalog.OVERLAY_LYRIC_HEIGHT_KEY,
                SettingsCatalog.OVERLAY_LYRIC_SUNG_COLOR_KEY,
                SettingsCatalog.OVERLAY_LYRIC_UNSUNG_COLOR_KEY,
                SettingsCatalog.OVERLAY_LYRIC_OUTLINE_KEY,
                SettingsCatalog.OVERLAY_LYRIC_OUTLINE_COLOR_KEY
        };
        for (String key : styleKeys) {
            core.onChange(key, ignored -> main.post(() -> {
                restyle();
                if (SettingsCatalog.OVERLAY_LYRIC_LOCKED_KEY.equals(key)) {
                    PlaybackService.refreshIfRunning();
                }
            }));
        }
    }

    public static void restyle() {
        OverlayLyricWindow live = instance;
        if (live != null) live.main.post(live::applyStyle);
    }

    /** Activity kept this overlay alive across rotation via configChanges.
     *  Re-clamp the stored fractional position onto the new screen. */
    public static void onConfigurationChanged() {
        OverlayLyricWindow live = instance;
        if (live != null) live.main.post(live::relayoutForScreen);
    }

    public static void setWanted(Context ctx, boolean on) {
        wanted = on;
        OverlayLyricWindow live = instance;
        if (live != null) live.main.post(live::applyWanted);
        else if (on && PlaybackService.isRunning()) attach(ctx);
    }

    public static boolean isWanted() {
        return wanted;
    }

    public static boolean isLocked() {
        SettingsCore s = settings;
        return s != null && s.bool(SettingsCatalog.OVERLAY_LYRIC_LOCKED_KEY);
    }

    /** Flips the click-through lock; callable from any thread (notification, overlay button). */
    public static void toggleLocked() {
        SettingsCore s = settings;
        Executor ownerThread = owner;
        if (s == null || ownerThread == null) return;
        ownerThread.execute(() -> s.setValue(SettingsCatalog.OVERLAY_LYRIC_LOCKED_KEY,
                !s.bool(SettingsCatalog.OVERLAY_LYRIC_LOCKED_KEY)));
    }

    static boolean canDraw(Context ctx) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx);
    }

    public static void attach(Context ctx) {
        if (instance != null) return;
        instance = new OverlayLyricWindow(ctx.getApplicationContext());
        instance.applyWanted();
    }

    public static void detach() {
        OverlayLyricWindow live = instance;
        instance = null;
        if (live != null) live.main.post(() -> {
            live.controller = null;
            live.hide();
        });
    }

    public static void tick(PlayerController controller) {
        OverlayLyricWindow live = instance;
        if (live != null) live.update(controller);
    }

    private OverlayLyricWindow(Context app) {
        this.app = app;
        this.wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
        this.prefs = app.getSharedPreferences("overlay.lyric", Context.MODE_PRIVATE);
    }

    private void applyWanted() {
        if (wanted && canDraw(app)) show();
        else hide();
    }

    private void show() {
        if (attached || wm == null) return;
        DisplayMetrics dm = app.getResources().getDisplayMetrics();
        float d = dm.density;

        view = new LyricView(app);
        view.setContentDescription(I18n.tr("settings.overlayLyric.title"));
        view.setOnClickListener(v -> toggleControls());
        view.setOnTouchListener(this::onTouch);

        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        params = new WindowManager.LayoutParams(
                Math.round(dm.widthPixels - 32 * d),
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        applyStyle();
        restorePosition();
        hideOnPause = settings != null && settings.bool(SettingsCatalog.OVERLAY_LYRIC_HIDE_ON_PAUSE_KEY);
        syncPauseVisibility();
        try {
            wm.addView(view, params);
            attached = true;
            scheduleFrame();
        } catch (Throwable ignored) {
            attached = false;
            view = null;
        }
    }

    private void applyStyle() {
        if (view == null || params == null) return;
        SettingsCore s = settings;
        int fontPx = s != null ? s.intOf(SettingsCatalog.OVERLAY_LYRIC_FONT_SIZE_KEY) : 16;
        if (fontPx < 12) fontPx = 16;
        int widthPct = s != null ? s.intOf(SettingsCatalog.OVERLAY_LYRIC_WIDTH_KEY) : 90;
        if (widthPct < 50) widthPct = 90;
        int spacingPct = s != null ? s.intOf(SettingsCatalog.OVERLAY_LYRIC_LINE_SPACING_KEY) : 210;
        spacingPct = Math.max(100, Math.min(300, spacingPct));
        int heightDp = s != null ? s.intOf(SettingsCatalog.OVERLAY_LYRIC_HEIGHT_KEY) : 0;
        heightDp = Math.max(0, Math.min(200, heightDp));
        int opacityPct = s != null ? s.intOf(SettingsCatalog.OVERLAY_LYRIC_BG_OPACITY_KEY) : 63;
        opacityPct = Math.max(0, Math.min(100, opacityPct));
        String sung = s != null ? s.str(SettingsCatalog.OVERLAY_LYRIC_SUNG_COLOR_KEY) : "";
        String unsung = s != null ? s.str(SettingsCatalog.OVERLAY_LYRIC_UNSUNG_COLOR_KEY) : "";
        boolean outline = s == null || s.bool(SettingsCatalog.OVERLAY_LYRIC_OUTLINE_KEY);
        String outlineColor = s != null ? s.str(SettingsCatalog.OVERLAY_LYRIC_OUTLINE_COLOR_KEY) : "";
        boolean dark = s == null || !Boolean.FALSE.equals(s.resolvedDark.peek());
        boolean locked = s != null && s.bool(SettingsCatalog.OVERLAY_LYRIC_LOCKED_KEY);
        String seed = controller != null ? controller.coverSeed.peek() : "";
        paletteKey = paletteKey(seed, dark);

        view.configure(fontPx, opacityPct / 100f, parseColor(sung, 0), parseColor(unsung, 0),
                OverlayLyricPalette.roles(seed, dark),
                outline, parseColor(outlineColor, 0), spacingPct / 100f, heightDp);

        int screenWidth = overlayScreenSize()[0];
        int width = Math.round(screenWidth * widthPct / 100f);
        if (attached && params.width != width) {
            float nx = prefs.getFloat("nx", storedFraction(params.x, screenWidth, params.width, 0.5f));
            params.x = mappedPosition(nx, screenWidth, width);
        }
        params.width = width;
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        if (locked) flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        params.flags = flags;
        view.setClickable(!locked);
        if (attached) {
            try { wm.updateViewLayout(view, params); } catch (Throwable ignored) {}
        }
        clampPosition();
        if (locked) hideControls();
        else placeControls();
    }

    private void centerHorizontally() {
        if (!attached) return;
        params.x = mappedPosition(0.5f, overlayScreenSize()[0], overlayWidth());
        try { wm.updateViewLayout(view, params); } catch (Throwable ignored) {}
        placeControls();
    }

    private void syncPauseVisibility() {
        if (view == null) return;
        int visibility = hideOnPause && !view.sample.active ? View.GONE : View.VISIBLE;
        if (view.getVisibility() == visibility) return;
        view.setVisibility(visibility);
        if (visibility == View.GONE) {
            hideControls();
            stopFrame();
        }
    }

    private void relayoutForScreen() {
        if (!attached || params == null) return;
        applyStyle();
        restorePosition();
        if (attached) {
            try { wm.updateViewLayout(view, params); } catch (Throwable ignored) {}
        }
        placeControls();
    }

    private void restorePosition() {
        if (params == null) return;
        float d = app.getResources().getDisplayMetrics().density;
        int[] screen = overlayScreenSize();
        int lyricW = overlayWidth();
        int lyricH = overlayHeight();
        int savedW = prefs.getInt("sw", screen[0]);
        int savedH = prefs.getInt("sh", screen[1]);
        float nx = prefs.contains("nx")
                ? prefs.getFloat("nx", 0.5f)
                : storedFraction(prefs.getInt("x", Math.round(16 * d)), savedW, lyricW, 0.5f);
        float ny = prefs.contains("ny")
                ? prefs.getFloat("ny", 0.72f)
                : storedFraction(prefs.getInt("y", Math.round(savedH * 0.72f)), savedH, lyricH, 0.72f);
        params.x = mappedPosition(nx, screen[0], lyricW);
        params.y = mappedPosition(ny, screen[1], lyricH);
    }

    private void persistPosition() {
        if (params == null) return;
        int[] screen = overlayScreenSize();
        prefs.edit()
                .putFloat("nx", storedFraction(params.x, screen[0], overlayWidth(), 0.5f))
                .putFloat("ny", storedFraction(params.y, screen[1], overlayHeight(), 0.72f))
                .putInt("x", params.x)
                .putInt("y", params.y)
                .putInt("sw", screen[0])
                .putInt("sh", screen[1])
                .apply();
    }

    private void clampPosition() {
        if (params == null) return;
        int[] screen = overlayScreenSize();
        int x = mappedPosition(storedFraction(params.x, screen[0], overlayWidth(), 0.5f),
                screen[0], overlayWidth());
        int y = mappedPosition(storedFraction(params.y, screen[1], overlayHeight(), 0.72f),
                screen[1], overlayHeight());
        if (params.x == x && params.y == y) return;
        params.x = x;
        params.y = y;
        if (attached) {
            try { wm.updateViewLayout(view, params); } catch (Throwable ignored) {}
        }
    }

    /** 0–1 fraction of the movable range [0, screen - size]. */
    static int mappedPosition(float fraction, int screen, int size) {
        int max = Math.max(0, screen - Math.max(1, size));
        if (max == 0) return 0;
        float f = Math.max(0f, Math.min(1f, fraction));
        return Math.round(f * max);
    }

    static float storedFraction(int pos, int screen, int size, float fallback) {
        int max = Math.max(0, screen - Math.max(1, size));
        if (max == 0) return fallback;
        return Math.max(0f, Math.min(1f, pos / (float) max));
    }

    private int overlayWidth() {
        if (params != null && params.width > 0) return params.width;
        if (view != null && view.getWidth() > 0) return view.getWidth();
        int[] screen = overlayScreenSize();
        return Math.max(1, screen[0]);
    }

    private int overlayHeight() {
        if (view != null) {
            int h = view.getHeight();
            if (h <= 0) h = view.getMeasuredHeight();
            if (h > 0) return h;
        }
        float density = app.getResources().getDisplayMetrics().density;
        return Math.max(1, Math.round(64 * density));
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    /** Same idle rule as {@code DesktopLyricState.fallback}: keep the current
     *  track while paused. "未播放" is only for no-track. */
    static String fallbackText(boolean playing, String title, String artist) {
        if (title == null || title.isEmpty()) return playing ? "" : I18n.tr("player.idle");
        if (artist == null || artist.isEmpty()) return title;
        return title + "  ·  " + artist;
    }

    /** @return the parsed colour, or {@code fallback} for an empty/invalid value. */
    private static int parseColor(String hex, int fallback) {
        if (hex == null || hex.isEmpty()) return fallback;
        try {
            if (hex.charAt(0) != '#') hex = "#" + hex;
            return Color.parseColor(hex);
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private void hide() {
        stopFrame();
        hideControls();
        LyricView live = view;
        if (!attached || wm == null || live == null) {
            attached = false;
            view = null;
            return;
        }
        try {
            wm.removeView(live);
        } catch (Throwable ignored) {
        }
        attached = false;
        view = null;
    }

    private boolean onTouch(View v, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downRawX = event.getRawX();
                downRawY = event.getRawY();
                downX = params.x;
                downY = params.y;
                dragging = false;
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = event.getRawX() - downRawX;
                float dy = event.getRawY() - downRawY;
                if (!dragging && dx * dx + dy * dy > 64) dragging = true;
                if (dragging && attached) {
                    params.x = downX + Math.round(dx);
                    params.y = downY + Math.round(dy);
                    try { wm.updateViewLayout(view, params); } catch (Throwable ignored) {}
                    placeControls();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    persistPosition();
                } else if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                    v.performClick();
                }
                dragging = false;
                return true;
            default:
                return false;
        }
    }

    private void toggleControls() {
        if (controls != null) {
            hideControls();
            return;
        }
        if (wm == null || params == null) return;
        float d = app.getResources().getDisplayMetrics().density;
        LinearLayout bar = new LinearLayout(app);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        int pad = Math.round(8 * d);
        bar.setPadding(pad, pad, pad, pad);
        GradientDrawable capsule = new GradientDrawable();
        capsule.setColor(0xE628282B);
        capsule.setCornerRadius(28 * d);
        bar.setBackground(capsule);
        boolean playing = controller != null && controller.isPlaying();
        // Five equal slots so pause sits on the capsule's centre:
        //   [lock] [prev] [pause] [next] [open]
        bar.addView(iconButton(R.drawable.ic_overlay_lock,
                I18n.tr("overlay.controls.lock"), false, OverlayLyricWindow::toggleLocked));
        bar.addView(iconButton(R.drawable.ic_overlay_prev,
                I18n.tr("overlay.controls.prev"), false, () -> {
                    if (controller != null) controller.prev();
                }));
        bar.addView(iconButton(playing
                        ? R.drawable.ic_overlay_pause
                        : R.drawable.ic_overlay_play,
                I18n.tr(playing ? "notif.pause" : "notif.play"), true, () -> {
                    if (controller != null) controller.toggle();
                    hideControls();
                }));
        bar.addView(iconButton(R.drawable.ic_overlay_next,
                I18n.tr("overlay.controls.next"), false, () -> {
                    if (controller != null) controller.next();
                }));
        bar.addView(iconButton(R.drawable.ic_overlay_open,
                I18n.tr("overlay.controls.openApp"), false, this::openPlayer));
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        controlParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        controlParams.gravity = Gravity.TOP | Gravity.LEFT;
        try {
            wm.addView(bar, controlParams);
            controls = bar;
            placeControls();
            bar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> placeControls());
        } catch (Throwable ignored) {
            controls = null;
            controlParams = null;
        }
    }

    /** Sit the control capsule centred above or below the lyric window.
     *  Prefer above; flip below when the top of the screen is too tight. Never
     *  clamp onto the lyrics themselves. */
    private void placeControls() {
        if (controls == null || controlParams == null || params == null || wm == null) return;
        int[] screen = overlayScreenSize();
        int lyricW = view != null && view.getWidth() > 0 ? view.getWidth() : Math.max(1, params.width);
        int lyricH = view != null && view.getHeight() > 0 ? view.getHeight() : overlayHeight();
        if (controls.getWidth() <= 0 || controls.getHeight() <= 0) {
            controls.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        }
        int barW = controls.getWidth() > 0 ? controls.getWidth() : Math.max(1, controls.getMeasuredWidth());
        int barH = controls.getHeight() > 0 ? controls.getHeight() : Math.max(1, controls.getMeasuredHeight());
        int gap = Math.round(8 * app.getResources().getDisplayMetrics().density);
        int[] xy = controlPosition(params.x, params.y, lyricW, lyricH, barW, barH,
                screen[0], screen[1], gap);
        if (controlParams.x == xy[0] && controlParams.y == xy[1]) return;
        controlParams.x = xy[0];
        controlParams.y = xy[1];
        try { wm.updateViewLayout(controls, controlParams); } catch (Throwable ignored) {}
    }

    /** Centre the bar on the lyric window's horizontal midpoint. Prefer a gap
     *  above; if that would leave the screen, use the matching gap below.
     *  When neither side has a full gap, keep the bar off the lyric strip
     *  (even if that clips a few pixels of the bar). */
    static int[] controlPosition(int lyricX, int lyricY, int lyricW, int lyricH,
                                 int barW, int barH, int screenW, int screenH, int gap) {
        barW = Math.max(1, barW);
        barH = Math.max(1, barH);
        screenW = Math.max(1, screenW);
        screenH = Math.max(1, screenH);
        gap = Math.max(0, gap);
        int x = lyricX + (lyricW - barW) / 2;
        x = Math.max(0, Math.min(Math.max(0, screenW - barW), x));

        int aboveY = lyricY - gap - barH;
        int belowY = lyricY + lyricH + gap;
        int y;
        if (aboveY >= 0) {
            y = aboveY;
        } else if (belowY + barH <= screenH) {
            y = belowY;
        } else if (lyricY >= screenH - (lyricY + lyricH)) {
            y = Math.min(aboveY, 0);
        } else {
            y = belowY;
        }
        return new int[]{x, y};
    }

    private int[] overlayScreenSize() {
        if (Build.VERSION.SDK_INT >= 30 && wm != null) {
            Rect bounds = wm.getMaximumWindowMetrics().getBounds();
            return new int[]{Math.max(1, bounds.width()), Math.max(1, bounds.height())};
        }
        DisplayMetrics dm = app.getResources().getDisplayMetrics();
        return new int[]{Math.max(1, dm.widthPixels), Math.max(1, dm.heightPixels)};
    }

    private ImageButton iconButton(int icon, String label, boolean emphasized, Runnable action) {
        float d = app.getResources().getDisplayMetrics().density;
        int size = Math.round(48 * d);
        ImageButton button = new ImageButton(app);
        button.setImageResource(icon);
        button.setContentDescription(label);
        button.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
        button.setPadding(Math.round(8 * d), Math.round(8 * d), Math.round(8 * d), Math.round(8 * d));
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(emphasized ? 0xFF4A4458 : Color.TRANSPARENT);
        button.setBackground(bg);
        button.setColorFilter(emphasized ? 0xFFE8DEF8 : 0xFFCAC4D0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        button.setLayoutParams(lp);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private void openPlayer() {
        hideControls();
        Intent open = new Intent(app, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try { app.startActivity(open); } catch (Throwable ignored) {}
    }

    private void hideControls() {
        View live = controls;
        if (live == null || wm == null) {
            controls = null;
            controlParams = null;
            return;
        }
        try { wm.removeView(live); } catch (Throwable ignored) {}
        controls = null;
        controlParams = null;
    }

    private void update(PlayerController controller) {
        Executor executor = owner;
        if (!wanted || controller == null || executor == null || !samplePending.compareAndSet(false, true)) return;
        executor.execute(() -> {
            try {
                if (!wanted) return;
                Sample sample = sample(controller);
                main.post(() -> applySample(controller, sample));
            } finally {
                samplePending.set(false);
            }
        });
    }

    private Sample sample(PlayerController c) {
        long position, revision, seekRevision;
        boolean running, active, linear;
        int offset;
        String mediaId, title, artist;
        List<LyricLine> lines;
        synchronized (ControllerLock.MONITOR) {
            position = c.lyricClockPosition();
            revision = c.playbackRevision();
            seekRevision = c.seekRevision();
            running = c.isLyricClockRunning();
            active = running || c.isPlaying();
            mediaId = c.currentMediaId.peek();
            title = c.title.peek();
            artist = c.artist.peek();
            lines = c.lyricsForUncreditedDisplay();
            linear = Boolean.TRUE.equals(LyricConfig.instance.linearAnimForPlainLrc.getValue());
            offset = LyricConfig.instance.offsetMs.getValue();
        }
        long now = System.nanoTime();
        Sample previous = lastSample;
        boolean reset = revision != previous.revision || seekRevision != previous.seekRevision;
        LyricPlaybackClock clock = previous.clock.sample(position, now, running, reset);
        LyricTimeline.Prepared prepared = lines == previous.lines && linear == previous.linear
                ? previous.prepared : lines == null || lines.isEmpty() ? null : LyricTimeline.prepare(lines, linear);
        Sample sample = new Sample(clock, revision, seekRevision, running, active, mediaId == null ? "" : mediaId,
                fallbackText(running, title == null ? "" : title.trim(), artist == null ? "" : artist.trim()),
                offset, lines, linear, prepared);
        lastSample = sample;
        return sample;
    }

    private void applySample(PlayerController controller, Sample sample) {
        if (!wanted || instance != this) return;
        this.controller = controller;
        if (!attached) {
            if (canDraw(app)) show();
            if (!attached) return;
        }
        boolean changed = view.sample.playing != sample.playing;
        view.sample = sample;
        restyleIfPaletteChanged();
        if (changed) stopFrame();
        syncPauseVisibility();
        if (!sample.playing && view.getVisibility() == View.VISIBLE) view.invalidate();
        scheduleFrame();
    }

    /** The palette follows the cover seed and the resolved theme, which change without a
     *  settings hook of their own. */
    private void restyleIfPaletteChanged() {
        SettingsCore s = settings;
        boolean dark = s == null || !Boolean.FALSE.equals(s.resolvedDark.peek());
        String seed = controller != null ? controller.coverSeed.peek() : "";
        if (!paletteKey(seed, dark).equals(paletteKey)) applyStyle();
    }

    private static String paletteKey(String seed, boolean dark) {
        return (seed == null ? "" : seed) + (dark ? "/dark" : "/light");
    }

    private void onVsyncFrame(long frameTimeNanos) {
        vsyncPending = false;
        timerFallback = false;
        main.removeCallbacks(frameTick);
        onFrame();
    }

    private void onTimerFrame() {
        timerFallback = vsyncPending;
        onFrame();
    }

    private void onFrame() {
        ticking = false;
        if (!wanted || !attached || view == null) return;
        view.invalidate();
        scheduleFrame();
    }

    private void scheduleFrame() {
        if (ticking || !attached || view == null || view.getVisibility() != View.VISIBLE) return;
        ticking = true;
        boolean playing = view.sample.playing;
        if (playing && !vsyncPending) {
            if (choreographer == null) choreographer = Choreographer.getInstance();
            vsyncPending = true;
            choreographer.postFrameCallback(vsyncTick);
        }
        main.postDelayed(frameTick, playing ? (timerFallback ? FALLBACK_FRAME_MS : VSYNC_TIMEOUT_MS) : 200L);
    }

    private void stopFrame() {
        ticking = false;
        timerFallback = false;
        main.removeCallbacks(frameTick);
        if (vsyncPending) choreographer.removeFrameCallback(vsyncTick);
        vsyncPending = false;
    }

    /** Desktop-lyric look painted with the platform canvas; self-animating at the display rate. */
    private static final class LyricView extends View {

        private static final float SIDE_SIZE_RATIO = 0.72f;
        private static final float TRANSLATION_SIZE_RATIO = 0.52f;
        private static final float TRANSLATION_OPTICAL_GAP = -3f;
        private static final long LINE_TRANSITION_NANOS = 380_000_000L;
        private static final float SHADOW_OPACITY = 0.32f;

        private final Paint surfacePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint outlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final float density;

        private Sample sample = Sample.EMPTY;
        private final Frame frame = new Frame();
        private final Paint.FontMetrics fontMetrics = new Paint.FontMetrics();

        private int fontPx = 16;
        /** Row pitch as a multiple of the main text line (settings 行间距). */
        private float spacingFactor = 2.1f;
        /** Explicit window height in dp; 0 = auto (three rows). */
        private int fixedHeightDp = 0;
        private float bgOpacity = 0.63f;
        private int sungOverride;
        private int unsungOverride;
        private boolean textOutline = true;
        private int outlineOverride;
        private int surface;
        private int outline;
        private int cSung;
        private int cPrev;
        private int cNext;
        private int cShadow = Color.BLACK;

        private Visual current;
        private Visual outgoing;
        private long transitionStart;
        private int transitionDir = 1;

        LyricView(Context context) {
            super(context);
            density = context.getResources().getDisplayMetrics().density;
            outlinePaint.setStyle(Paint.Style.STROKE);
            outlinePaint.setStrokeWidth(Math.max(1f, density));
            haloPaint.setStyle(Paint.Style.STROKE);
            haloPaint.setStrokeJoin(Paint.Join.ROUND);
            if (Build.VERSION.SDK_INT >= 28) {
                textPaint.setTypeface(Typeface.create(Typeface.DEFAULT, 500, false));
            }
            configure(16, 0.63f, 0, 0, OverlayLyricPalette.roles("", true), true, 0, 2.1f, 0);
        }

        /** @param roles the Monet roles from {@link OverlayLyricPalette#roles} */
        void configure(int fontPx, float bgOpacity, int sung, int unsung, int[] roles,
                       boolean textOutline, int outlineColor, float spacingFactor, int fixedHeightDp) {
            this.fontPx = fontPx;
            this.bgOpacity = bgOpacity;
            this.sungOverride = sung;
            this.unsungOverride = unsung;
            this.textOutline = textOutline;
            this.outlineOverride = outlineColor;
            this.spacingFactor = Math.max(1f, spacingFactor);
            this.fixedHeightDp = Math.max(0, fixedHeightDp);
            resolvePalette(roles);
            current = null;
            outgoing = null;
            requestLayout();
            invalidate();
        }

        private void resolvePalette(int[] roles) {
            surface = roles[OverlayLyricPalette.SURFACE];
            outline = roles[OverlayLyricPalette.OUTLINE];
            int primary = roles[OverlayLyricPalette.PRIMARY];
            int variant = roles[OverlayLyricPalette.ON_SURFACE_VARIANT];
            int secondary = roles[OverlayLyricPalette.SECONDARY];
            cShadow = roles[OverlayLyricPalette.SHADOW];
            cSung = sungOverride != 0 ? sungOverride : primary;
            cPrev = unsungOverride != 0 ? unsungOverride : variant;
            cNext = unsungOverride != 0 ? unsungOverride : secondary;
        }

        private float mainSize() {
            return fontPx * getResources().getDisplayMetrics().scaledDensity * 1.15f;
        }

        /** Pitch between adjacent rows: main text height scaled by the 行间距
         *  multiplier. */
        private float slot() {
            return Math.max(1f, mainSize() * spacingFactor);
        }

        /** How many rows fit the current height. Fewer than three drops the
         *  previous row, fewer than two also drops the next row, so a short
         *  window degrades to current+next, then current only. */
        private int visibleRows(float heightPx) {
            float slot = slot();
            if (slot <= 0f) return 3;
            int n = (int) Math.floor(heightPx / slot + 0.001f);
            return Math.max(1, Math.min(3, n));
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int height = fixedHeightDp > 0
                    ? Math.round(fixedHeightDp * density)
                    : Math.round(slot() * 3f);
            setMeasuredDimension(MeasureSpec.getSize(widthSpec), height);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            long now = System.nanoTime();

            rect.set(0f, 0f, w, h);
            float radius = 16f * density;
            surfacePaint.setColor(surface);
            surfacePaint.setAlpha(Math.round(bgOpacity * 255f));
            canvas.drawRoundRect(rect, radius, radius, surfacePaint);
            if (bgOpacity > 0.02f) {
                outlinePaint.setColor(outline);
                outlinePaint.setAlpha(Math.round(bgOpacity * 255f));
                rect.inset(0.5f * density, 0.5f * density);
                canvas.drawRoundRect(rect, radius, radius, outlinePaint);
            }

            Frame snapshot = readFrame(now);
            if (current == null || !current.matches(snapshot)) {
                Visual replacement = new Visual(snapshot, mainSize(), textPaint);
                if (current != null) {
                    outgoing = current;
                    transitionDir = outgoing.groupIndex >= 0 && replacement.groupIndex >= 0
                            && replacement.groupIndex < outgoing.groupIndex ? -1 : 1;
                    transitionStart = now;
                }
                current = replacement;
            }
            current.update(snapshot);

            float padX = 20f * density;
            float left = padX;
            float width = Math.max(1f, w - padX * 2f);
            float slot = slot();
            int save = canvas.save();
            canvas.clipRect(left, 0f, left + width, h);
            if (outgoing != null) {
                float raw = (now - transitionStart) / (float) LINE_TRANSITION_NANOS;
                if (raw >= 1f) {
                    outgoing = null;
                    drawVisual(canvas, current, left, width, h, 0f, 1f, false);
                } else {
                    float inv = 1f - Math.max(0f, raw);
                    float eased = 1f - inv * inv * inv;
                    drawVisual(canvas, outgoing, left, width, h,
                            transitionDir * -slot * eased, 1f - eased, true);
                    drawVisual(canvas, current, left, width, h,
                            transitionDir * slot * (1f - eased), eased, false);
                }
            } else {
                drawVisual(canvas, current, left, width, h, 0f, 1f, false);
            }
            canvas.restoreToCount(save);
        }

        private Frame readFrame(long now) {
            Sample snapshot = sample;
            long position = Math.max(0L, snapshot.clock.positionAt(now) - snapshot.offsetMs);
            frame.fallback = snapshot.fallback;
            frame.mediaId = snapshot.mediaId;
            frame.positionMs = position;
            frame.timeline = snapshot.prepared == null ? null : LyricTimeline.frameAt(snapshot.prepared, position);
            return frame;
        }

        private void drawVisual(Canvas canvas, Visual v, float left, float width, float height,
                                float dy, float alpha, boolean complete) {
            if (v == null || alpha <= 0.001f) return;
            float slot = slot();
            int rows = visibleRows(height);
            float side = v.mainSize * SIDE_SIZE_RATIO;
            float trans = Math.max(12f * density, v.mainSize * TRANSLATION_SIZE_RATIO);

            // Rows are anchored so the CURRENT line sits at slot index 1 in the
            // full 3-row layout. In the 2- and 1-row fallbacks the same pitch is
            // kept and the top rows are simply dropped, so tightening the window
            // never re-flows the text — the current line stays put.
            float topPad = Math.max(0f, (height - slot * rows) * 0.5f);
            float currentCenter = topPad + slot * (rows >= 3 ? 1.5f : 0.5f) + dy;

            if (rows >= 3) {
                drawStatic(canvas, v.previous, side, left, currentCenter - slot, width, 1f, cPrev, alpha);
            }

            float mainCenter = currentCenter;
            float transCenter = currentCenter;
            boolean hasTranslation = !v.translation.isEmpty();
            if (hasTranslation) {
                mainCenter -= (spacing(trans) + TRANSLATION_OPTICAL_GAP * density) * 0.5f;
                transCenter += (spacing(v.mainSize) + TRANSLATION_OPTICAL_GAP * density) * 0.5f;
            }
            drawCurrent(canvas, v, left, mainCenter, width, alpha, complete);
            if (hasTranslation) {
                drawStatic(canvas, v.translation, trans, left, transCenter, width,
                        v.progress, cNext, alpha * 0.88f);
            }
            if (rows >= 2) {
                drawStatic(canvas, v.next, side, left, currentCenter + slot, width, 0f, cNext, alpha);
            }
        }

        private float spacing(float size) {
            textPaint.setTextSize(size);
            textPaint.getFontMetrics(fontMetrics);
            return fontMetrics.descent - fontMetrics.ascent + fontMetrics.leading;
        }

        private void drawCurrent(Canvas canvas, Visual v, float left, float centerY,
                                 float viewport, float alpha, boolean complete) {
            if (v.current.isEmpty()) return;
            textPaint.setTextSize(v.mainSize);
            float rowWidth = textPaint.measureText(v.current);
            float baseline = baseline(centerY);
            float x = textX(left, viewport, rowWidth, v.progress);

            drawShadowAndHalo(canvas, v.current, x, baseline, v.mainSize, cSung, alpha);
            float sweep = complete ? rowWidth : v.sweepWidth(rowWidth);
            if (sweep >= rowWidth - 0.01f) {
                drawText(canvas, v.current, x, baseline, cSung, alpha);
                return;
            }
            drawText(canvas, v.current, x, baseline, cPrev, alpha);
            if (sweep <= 0.01f) return;
            int save = canvas.save();
            canvas.clipRect(x, centerY - spacing(v.mainSize), x + sweep, centerY + spacing(v.mainSize));
            drawText(canvas, v.current, x, baseline, cSung, alpha);
            canvas.restoreToCount(save);
        }

        private void drawStatic(Canvas canvas, String text, float size, float left, float centerY,
                                float viewport, float progress, int color, float alpha) {
            if (text.isEmpty()) return;
            textPaint.setTextSize(size);
            float textWidth = textPaint.measureText(text);
            float x = textX(left, viewport, textWidth, progress);
            float baseline = baseline(centerY);
            drawShadowAndHalo(canvas, text, x, baseline, size, color, alpha);
            drawText(canvas, text, x, baseline, color, alpha);
        }

        private void drawShadowAndHalo(Canvas canvas, String text, float x, float baseline,
                                       float size, int color, float alpha) {
            drawText(canvas, text, x + 0.75f * density, baseline + 1.25f * density,
                    cShadow, alpha * SHADOW_OPACITY);
            if (textOutline) {
                haloPaint.setTextSize(size);
                haloPaint.setTypeface(textPaint.getTypeface());
                haloPaint.setStrokeWidth(Math.max(1.4f * density, size * 0.10f));
                haloPaint.setColor(outlineOverride != 0 ? outlineOverride
                        : (luma(color) > 0.5f ? Color.BLACK : Color.WHITE));
                haloPaint.setAlpha(Math.round(clamp01(alpha) * 0.85f * 255f));
                canvas.drawText(text, x, baseline, haloPaint);
            }
        }

        private void drawText(Canvas canvas, String text, float x, float baseline,
                              int color, float alpha) {
            textPaint.setColor(color);
            textPaint.setAlpha(Math.round(clamp01(alpha) * (color >>> 24) ));
            canvas.drawText(text, x, baseline, textPaint);
        }

        private float baseline(float centerY) {
            textPaint.getFontMetrics(fontMetrics);
            return centerY - (fontMetrics.ascent + fontMetrics.descent) * 0.5f;
        }

        private static float textX(float left, float viewport, float textWidth, float progress) {
            if (textWidth <= viewport) return left + (viewport - textWidth) * 0.5f;
            return left - (textWidth - viewport) * clamp01(progress);
        }

        private static float luma(int argb) {
            return 0.2126f * Color.red(argb) / 255f + 0.7152f * Color.green(argb) / 255f
                    + 0.0722f * Color.blue(argb) / 255f;
        }

        private static float clamp01(float v) {
            return Math.max(0f, Math.min(1f, v));
        }
    }

    private record Sample(LyricPlaybackClock clock, long revision, long seekRevision, boolean playing, boolean active,
                          String mediaId, String fallback, int offsetMs, List<LyricLine> lines,
                          boolean linear, LyricTimeline.Prepared prepared) {
        private static final Sample EMPTY = new Sample(new LyricPlaybackClock(), -1L, -1L, false, false,
                "", "", 0, null, false, null);
    }

    /** The current lyric group at this display frame's extrapolated playback time. */
    private static final class Frame {
        String fallback = "";
        /** Canonical id of the track this frame's lyrics belong to. */
        String mediaId = "";
        long positionMs;
        LyricTimeline.Frame timeline;
    }

    /** The three rows (plus translation) for one lyric group and its sweep progress. */
    private static final class Visual {
        final int groupIndex;
        final String mediaId;
        final String previous;
        final String current;
        final String translation;
        final String next;
        final boolean animatablePerToken;
        final List<Syllable> syllables;
        final float mainSize;
        final float[] prefixWidths;
        float progress;
        long positionMs;

        Visual(Frame f, float mainSize, Paint paint) {
            LyricTimeline.Frame t = f.timeline;
            this.mainSize = mainSize;
            this.mediaId = f.mediaId;
            groupIndex = t != null ? t.groupIndex : -1;
            previous = t != null ? safe(t.previous) : "";
            String cur = t != null ? safe(t.current) : "";
            current = cur.isEmpty() ? safe(f.fallback) : cur;
            translation = t != null ? safe(t.translation) : "";
            next = t != null ? safe(t.next) : "";
            animatablePerToken = t != null && t.animatablePerToken;
            List<Syllable> s = t != null ? t.currentSyllables : null;
            syllables = s == null ? Collections.<Syllable>emptyList() : s;
            // Measure complete prefixes once rather than adding token widths:
            // cross-token kerning/shaping must stay identical to measureText.
            prefixWidths = new float[syllables.size() + 1];
            if (animatablePerToken) {
                paint.setTextSize(mainSize);
                StringBuilder prefix = new StringBuilder();
                for (int i = 0; i < syllables.size(); i++) {
                    prefix.append(syllables.get(i).text);
                    prefixWidths[i + 1] = paint.measureText(prefix.toString());
                }
            }
        }

        boolean matches(Frame f) {
            LyricTimeline.Frame t = f.timeline;
            String cur = t != null ? safe(t.current) : "";
            if (cur.isEmpty()) cur = safe(f.fallback);
            return mediaId.equals(f.mediaId)
                    && groupIndex == (t != null ? t.groupIndex : -1)
                    && previous.equals(t != null ? safe(t.previous) : "")
                    && current.equals(cur)
                    && translation.equals(t != null ? safe(t.translation) : "")
                    && next.equals(t != null ? safe(t.next) : "");
        }

        void update(Frame f) {
            LyricTimeline.Frame t = f.timeline;
            progress = t != null ? Math.max(0f, Math.min(1f, t.progress)) : 0f;
            positionMs = f.positionMs;
        }

        /** Width of the already-sung part of the current row. */
        float sweepWidth(float rowWidth) {
            if (!animatablePerToken || syllables.isEmpty()) return rowWidth * progress;
            float startX = 0f;
            for (int index = 0; index < syllables.size(); index++) {
                Syllable syllable = syllables.get(index);
                long start = syllable.startMs;
                long end = LyricTimeline.syllableEndMs(syllables, index);
                if (positionMs < start) return Math.min(rowWidth, startX);
                float endX = prefixWidths[index + 1];
                if (positionMs < end) {
                    float p = (positionMs - start) / (float) (end - start);
                    return Math.max(0f, Math.min(rowWidth, startX + (endX - startX) * p));
                }
                startX = endX;
            }
            return rowWidth;
        }

        private static String safe(String value) {
            return value == null ? "" : value;
        }
    }
}
