package dev.t1m3.qplayer.settings;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Every setting the app has, declared once. The settings page is generated from
 * this list at runtime — adding a row here is the whole change, on both
 * platforms at once.
 *
 * <p>Rows render in declaration order under the category they name, and
 * consecutive rows sharing a {@code group} share one card. Related preferences share a Miuix section; the UI always renders sections
 * in one column, with platform-specific rows filtered before layout.
 *
 * <p>A row limited to one host (the desktop-only folder paths) carries
 * {@link SettingSpec.Builder#onlyOn}; the other host never sees it, which
 * replaces the {@code typeof settings.x !== "undefined"} guards the QML used to
 * carry.
 */
public final class SettingsCatalog {

    public static final String DESKTOP = "desktop";
    public static final String ANDROID = "android";

    // Stable ids, not labels: the page titles a tab with
    // settings.category.<id> from the language catalog.
    public static final String APPEARANCE = "appearance";
    /** Home + library layout: used to live under 外观, which buried "歌单卡片大小"
     *  behind language/theme/window. Its own tab is the place people look. */
    public static final String PAGES = "pages";
    public static final String PLAYBACK = "playback";
    public static final String LYRIC = "lyric";
    /** Android overlay lyrics gets its own tab rather than sitting under 歌词:
     *  same reasoning as {@link #DESKTOP_LYRIC}. Desktop never shows this. */
    public static final String OVERLAY_LYRIC = "overlayLyric";
    /** Desktop lyrics gets its own tab rather than sitting under 歌词: it is a
     *  separate surface with its own typography and colours, and every row in it
     *  is desktop-only. A category with no rows on the running host is dropped —
     *  see {@link SettingsCore#categories()} — so Android never shows this. */
    public static final String DESKTOP_LYRIC = "desktopLyric";
    public static final String LIQUID_GLASS_EFFECTS_STYLE_KEY = "liquidGlassEffectsStyle";
    /** Android: reduce the liquid-glass mini player height and cover size for more title room. */
    public static final String COMPACT_MINI_PLAYER_KEY = "compactMiniPlayer";
    public static final String LOCAL = "local";
    /** Embed the cover into downloaded songs. */
    public static final String DOWNLOAD_COVER_KEY = "downloadCover";
    /** Save lyrics next to downloaded songs and embed them. */
    public static final String DOWNLOAD_LYRICS_KEY = "downloadLyrics";
    public static final String PLUGINS = "plugins";
    public static final String ABOUT = "about";

    public static final List<String> CATEGORIES = Collections.unmodifiableList(
            Arrays.asList(APPEARANCE, PAGES, PLAYBACK, LYRIC, OVERLAY_LYRIC, DESKTOP_LYRIC,
                    LOCAL, PLUGINS, ABOUT));

    /** Fluid-background mode, 0 dynamic / 1 static. Stored under a new key
     *  because the same setting used to be a boolean ("lyricBgStatic") and a
     *  store can't reinterpret a persisted bool as an int — see the one-time
     *  migration in SettingsCore.load. */
    public static final String BG_MODE_KEY = "lyricBgMode";

    /** Fluid backdrop renderer, kept separate from dynamic/static so every style
     *  can still use the existing battery-saving static cache. */
    public static final String BG_STYLE_KEY = "lyricBgStyle";
    public static final int BG_STYLE_PIXI_RENDERER = 0;
    public static final int BG_STYLE_MESH_GRADIENT = 1;
    public static final int BG_STYLE_CLASSIC = 2;

    /** Saturation percent applied to the fluid backdrop's final composite, every
     *  style — 100 is the unmodified original, 0 is greyscale. Independent of the
     *  cover-derived contrast/brightness baked into the mesh/classic textures at
     *  decode time; this is a live multiplier over whichever style is active. */
    public static final String BG_SATURATION_KEY = "lyricBgSaturation";

    /** Lyric-page artwork: 0 the original rounded square, 1 a spinning vinyl disc. */
    public static final String COVER_STYLE_KEY = "lyricCoverStyle";
    public static final int COVER_STYLE_ORIGINAL = 0;
    public static final int COVER_STYLE_VINYL = 1;
    /** Android overlay lyrics: TYPE_APPLICATION_OVERLAY, no root. */
    public static final String OVERLAY_LYRIC_KEY = "overlayLyricEnabled";
    public static final String OVERLAY_LYRIC_LOCKED_KEY = "overlayLyricLocked";
    public static final String OVERLAY_LYRIC_HIDE_ON_PAUSE_KEY = "overlayLyricHideOnPause";
    public static final String OVERLAY_LYRIC_FONT_SIZE_KEY = "overlayLyricFontSize";
    public static final String OVERLAY_LYRIC_WIDTH_KEY = "overlayLyricWidth";
    public static final String OVERLAY_LYRIC_BG_OPACITY_KEY = "overlayLyricBgOpacity";
    /** Line pitch multiplier in percent: 100 packs rows tight, 200 is the
     *  historical default spacing. */
    public static final String OVERLAY_LYRIC_LINE_SPACING_KEY = "overlayLyricLineSpacing";
    /** Window height in dp; content (rows) is derived from it, and a window too
     *  short for 3 rows falls back to current+next, then current only. */
    public static final String OVERLAY_LYRIC_HEIGHT_KEY = "overlayLyricHeight";
    public static final String OVERLAY_LYRIC_SUNG_COLOR_KEY = "overlayLyricSungColor";
    public static final String OVERLAY_LYRIC_UNSUNG_COLOR_KEY = "overlayLyricUnsungColor";
    public static final String OVERLAY_LYRIC_OUTLINE_KEY = "overlayLyricOutline";
    public static final String OVERLAY_LYRIC_OUTLINE_COLOR_KEY = "overlayLyricOutlineColor";

    // Dark-mode row values (the segmented control's indices).
    public static final int MODE_SYSTEM = 0;
    public static final int MODE_LIGHT = 1;
    public static final int MODE_DARK = 2;

    public static final String FADE_DURATION_KEY = "fadeDuration";

    /** Shared full-page transition presets. */
    public static final String PAGE_TRANSITION_KEY = "pageTransitionPreset";
    public static final int PAGE_TRANSITION_ZOOM = 0;
    public static final int PAGE_TRANSITION_FADE = 1;
    public static final int PAGE_TRANSITION_SLIDE_HORIZONTAL = 2;
    public static final int PAGE_TRANSITION_SLIDE_VERTICAL = 3;
    public static final int PAGE_TRANSITION_NONE = 4;

    /** Persistent language indices; append new languages without moving existing choices. */
    public static final String LANGUAGE_KEY = "language";
    public static final int LANGUAGE_SYSTEM = 0;
    public static final int LANGUAGE_ZH_CN = 1;
    public static final int LANGUAGE_EN_US = 2;
    public static final int LANGUAGE_ZH_TW = 3;
    public static final int LANGUAGE_JA_JP = 4;
    public static final int LANGUAGE_ES_ES = 5;
    /** Interface zoom in percent, multiplied with the display's own scale. */
    public static final String UI_SCALE_KEY = "uiScale";
    public static final int UI_SCALE_DEFAULT = 100;
    public static final int UI_SCALE_MIN = 80;
    public static final int UI_SCALE_MAX = 150;

    /** Desktop-lyric click-through. Shared with the floating window's own lock
     *  button, which writes the same key — the two stay in sync in both directions. */
    public static final String DESKTOP_LYRIC_LOCKED_KEY = "desktopLyricMousePassthrough";
    /** Explicit desktop-lyric colours, "#rrggbb" or empty. Empty keeps the Monet
     *  role the window has always used (primary for sung, onSurfaceVariant/secondary
     *  for the rest), so the default look is unchanged. */
    public static final String DESKTOP_LYRIC_SUNG_COLOR_KEY = "desktopLyricSungColor";
    public static final String DESKTOP_LYRIC_UNSUNG_COLOR_KEY = "desktopLyricUnsungColor";
    /** Percent of the window's 900x180 base size (aspect ratio fixed); the
     *  same value a corner-drag on the floating window itself writes. */
    public static final String DESKTOP_LYRIC_SCALE_KEY = "desktopLyricScale";
    /** Background opacity percent while the pointer is away from the window —
     *  the state it is in almost all the time during normal playback. */
    public static final String DESKTOP_LYRIC_IDLE_OPACITY_KEY = "desktopLyricIdleOpacity";
    /** Which Monet scheme (light/dark) the floating window's text extracts its
     *  colours from — independent of the app's own darkMode, since the window
     *  floats over arbitrary desktop content, not the app's own backdrop.
     *  MODE_SYSTEM here means "whatever the app resolved", not literally the
     *  OS state; reuses MODE_SYSTEM/MODE_LIGHT/MODE_DARK from darkMode above. */
    public static final String DESKTOP_LYRIC_COLOR_SCHEME_KEY = "desktopLyricColorScheme";
    /** Fourth option, meaningful only here (not part of the shared darkMode
     *  trio above): pick light/dark text by periodically sampling the real
     *  screen content behind the window instead of any fixed scheme. Desktop
     *  (Windows) only — see ScreenContrastSampler. */
    public static final int MODE_CONTRAST = 3;

    /** Daily picks above the recommendation grid instead of below it. */
    public static final String HOME_DAILY_FIRST_KEY = "homeDailyFirst";
    /** How many plain recommended playlists the home page asks a source for. */
    public static final String HOME_PLAYLIST_LIMIT_KEY = "homePlaylistLimit";
    /** Playlist card width on 我的/本地歌单's grid, in dp; only affects the grid —
     *  list mode (below) always uses a fixed row height instead. */
    public static final String LIBRARY_CARD_SIZE_KEY = "libraryCardSize";
    /** Grid of cover cards (false, default) vs. a compact row list. */
    public static final String LIBRARY_LIST_VIEW_KEY = "libraryListView";
    private static final String HIDDEN_PLAYLIST_IDS_KEY = "hiddenPlaylistIds";
    private static final String LIBRARY_DISPLAY_SORT_KEY = "libraryPlaylistDisplaySort";

    public static final String ALLOW_MIX_AUDIO_KEY = "allowMixWithOtherApps";

    /** Android: hold the screen awake while the lyric (now-playing) page is
     *  open, the one surface people leave up for a whole song. */
    public static final String KEEP_SCREEN_ON_KEY = "keepScreenOnPlayerPage";

    private SettingsCatalog() {}

    public static List<SettingSpec> specs() {
        List<SettingSpec> out = new ArrayList<>();

        // ---- 外观 -----------------------------------------------------------
        out.add(SettingSpec.dropdown(LANGUAGE_KEY, APPEARANCE, "settings.language.title",
                        LANGUAGE_SYSTEM, "settings.language.system",
                        "settings.language.zhCN", "settings.language.enUS", "settings.language.zhTW",
                        "settings.language.jaJP", "settings.language.esES")
                .group("interface")
                .build());
        out.add(SettingSpec.segmented("darkMode", APPEARANCE, "settings.darkMode.title", MODE_SYSTEM,
                        "settings.darkMode.system", "settings.darkMode.light",
                        "settings.darkMode.dark")
                .group("interface")
                .build());
        // Master switch for every AI surface (DJ chat, daily playlists, AI home shelves,
        // posters, rhyme refinement, the service settings button). Off: none of them show or run.
        out.add(SettingSpec.toggle("aiFeatures", APPEARANCE, "settings.aiFeatures.title", false)
                .desc("settings.aiFeatures.desc")
                .onlyOn(DESKTOP).group("interface").build());
        out.add(SettingSpec.segmented("desktopInterfaceMode", APPEARANCE, "settings.desktopInterfaceMode.title", 0,
                        "settings.interface.md3", "settings.interface.ios", "settings.interface.anthropic")
                .onlyOn(DESKTOP).group("interface").build());
        out.add(SettingSpec.dropdown("claudeLyricBg", APPEARANCE, "settings.claudeLyricBg.title", 0,
                        "settings.claudeLyricBg.green", "settings.claudeLyricBg.parchment",
                        "settings.claudeLyricBg.charcoal", "settings.claudeLyricBg.ivory",
                        "settings.claudeLyricBg.mirrorCover", "settings.claudeLyricBg.fluid")
                .desc("settings.claudeLyricBg.desc")
                .onlyOn(DESKTOP).group("interface").build());
        out.add(SettingSpec.slider(UI_SCALE_KEY, APPEARANCE, "settings.uiScale.title",
                        UI_SCALE_DEFAULT, UI_SCALE_MIN, UI_SCALE_MAX, 5)
                .desc("settings.uiScale.desc")
                .unit("%").dots()
                .group("interface")
                .build());
        out.add(SettingSpec.dropdown(PAGE_TRANSITION_KEY, APPEARANCE,
                        "settings.pageTransition.title", PAGE_TRANSITION_ZOOM,
                        "settings.pageTransition.zoom", "settings.pageTransition.fade",
                        "settings.pageTransition.slideH", "settings.pageTransition.slideV",
                        "settings.pageTransition.none")
                .desc("settings.pageTransition.desc")
                .group("interface")
                .build());
        out.add(SettingSpec.toggle("monet", APPEARANCE, "settings.monet.title", true)
                .desc("settings.monet.desc")
                .accessory("swatch")
                .group("interface")
                .build());
        out.add(SettingSpec.toggle("liquidGlassNavigation", APPEARANCE,
                        "settings.liquidGlassEffects.title", false)
                .desc("settings.liquidGlassEffects.desc")
                .group("interface")
                .build());
        out.add(SettingSpec.segmented(LIQUID_GLASS_EFFECTS_STYLE_KEY, APPEARANCE,
                        "settings.liquidGlassEffectsStyle.title", 0,
                        "settings.liquidGlassEffectsStyle.style1", "settings.liquidGlassEffectsStyle.style2")
                .desc("settings.liquidGlassEffectsStyle.desc")
                .dependsOn("liquidGlassNavigation")
                .group("interface")
                .build());
        out.add(SettingSpec.toggle(COMPACT_MINI_PLAYER_KEY, APPEARANCE,
                        "settings.compactMiniPlayer.title", false)
                .desc("settings.compactMiniPlayer.desc")
                .onlyOn(ANDROID)
                .dependsOn("liquidGlassNavigation")
                .group("interface")
                .build());
        out.add(SettingSpec.action("pickFont", APPEARANCE, "settings.font.title",
                        "settings.font.button")
                .provider("fontName")
                .desc("settings.font.desc")
                .group("interface")
                .build());
        out.add(SettingSpec.radio("graphicsBackend", APPEARANCE, "settings.graphicsBackend.title", 0,
                        "settings.graphicsBackend.opengl", "settings.graphicsBackend.vulkan")
                .desc("settings.graphicsBackend.desc")
                .onlyOn(DESKTOP)
                .group("window")
                .build());
        out.add(SettingSpec.toggle("windowDecorated", APPEARANCE,
                        "settings.windowDecorated.title", false)
                .desc("settings.windowDecorated.desc")
                .onlyOn(DESKTOP)
                .group("window")
                .build());
        // ---- 页面 -----------------------------------------------------------
        out.add(SettingSpec.toggle("showLocalTab", PAGES, "settings.showLocalTab.title", true)
                .desc("settings.showLocalTab.desc")
                .group("home")
                .build());
        out.add(SettingSpec.toggle(HOME_DAILY_FIRST_KEY, PAGES,
                        "settings.homeDailyFirst.title", false)
                .desc("settings.homeDailyFirst.desc")
                .group("home")
                .build());
        out.add(SettingSpec.stepper(HOME_PLAYLIST_LIMIT_KEY, PAGES,
                        "settings.homePlaylistLimit.title", 12, 4, 50, 2)
                .desc("settings.homePlaylistLimit.desc")
                .group("home")
                .build());
        out.add(SettingSpec.toggle(LIBRARY_LIST_VIEW_KEY, PAGES,
                        "settings.libraryListView.title", false)
                .desc("settings.libraryListView.desc")
                .group("library")
                .build());
        out.add(SettingSpec.slider(LIBRARY_CARD_SIZE_KEY, PAGES,
                        "settings.libraryCardSize.title", 200, 100, 260, 10)
                .desc("settings.libraryCardSize.desc")
                .unit("dp")
                .group("library")
                .build());
        out.add(SettingSpec.hidden(HIDDEN_PLAYLIST_IDS_KEY, SettingSpec.TEXT, "").build());
        out.add(SettingSpec.hidden(LIBRARY_DISPLAY_SORT_KEY, SettingSpec.TEXT, "").build());

        // ---- 播放 -----------------------------------------------------------
        out.add(SettingSpec.toggle("fade", PLAYBACK, "settings.fade.title", false)
                .desc("settings.fade.desc")
                .group("audio")
                .build());
        out.add(SettingSpec.dropdown(FADE_DURATION_KEY, PLAYBACK,
                        "settings.fadeDuration.title", 0,
                        "settings.fadeDuration.default",
                        "settings.fadeDuration.150",
                        "settings.fadeDuration.300",
                        "settings.fadeDuration.600",
                        "settings.fadeDuration.1000")
                .desc("settings.fadeDuration.desc")
                .group("audio")
                .build());
        out.add(SettingSpec.toggle("highQuality", PLAYBACK, "settings.highQuality.title", true)
                .desc("settings.highQuality.desc")
                .group("audio")
                .build());
        out.add(SettingSpec.toggle(ALLOW_MIX_AUDIO_KEY, PLAYBACK,
                        "settings.allowMixAudio.title", false)
                .desc("settings.allowMixAudio.desc")
                .onlyOn(ANDROID)
                .group("audio")
                .build());
        // 播放页常亮: the value says how the PAGE behaves while a track plays, and
        // the lyric page toggles it from its own top row (LyricOverlay's
        // keepAwakeBtn) -- but it also keeps a row here, because people look for
        // it under 设置 → 播放 first. Android only: a desktop window has no
        // display timeout to defeat, so settings.has() is false there and the
        // page button never appears.
        out.add(SettingSpec.toggle(KEEP_SCREEN_ON_KEY, PLAYBACK,
                        "settings.keepScreenOn.title", true)
                .desc("settings.keepScreenOn.desc")
                .onlyOn(ANDROID)
                .group("screen")
                .build());

        // ---- 歌词 -----------------------------------------------------------
        // Display/background first: those are what people open this tab to
        // change. Typography and the six motion toggles used to sit above them
        // and bury 背景饱和度 / 封面样式 a full screen down.
        out.add(SettingSpec.radio(COVER_STYLE_KEY, LYRIC, "settings.lyricCoverStyle.title",
                        COVER_STYLE_ORIGINAL,
                        "settings.lyricCoverStyle.original",
                        "settings.lyricCoverStyle.vinyl")
                .desc("settings.lyricCoverStyle.desc")
                .group("lyricDisplay")
                .build());
        // Opt-in: looks up the artist/album being viewed on Apple's public pages.
        out.add(SettingSpec.toggle("desktopAppleEditorial", LYRIC, "settings.desktopAppleEditorial.title", false)
                .desc("settings.desktopAppleEditorial.desc")
                .onlyOn(DESKTOP)
                .group("lyricDisplay")
                .build());
        out.add(SettingSpec.segmented("lyricProgressStyle", LYRIC,
                        "settings.lyricProgressStyle.title", 1,
                        "settings.lyricProgressStyle.wave",
                        "settings.lyricProgressStyle.line")
                .group("lyricDisplay")
                .build());
        out.add(SettingSpec.radio(BG_MODE_KEY, LYRIC, "settings.lyricBgMode.title", 0,
                        "settings.lyricBgMode.dynamic", "settings.lyricBgMode.static")
                .desc("settings.lyricBgMode.desc")
                .group("background")
                .build());
        out.add(SettingSpec.dropdown(BG_STYLE_KEY, LYRIC, "settings.lyricBgStyle.title",
                        BG_STYLE_MESH_GRADIENT,
                        "settings.lyricBgStyle.pixi", "settings.lyricBgStyle.mesh",
                        "settings.lyricBgStyle.classic")
                .desc("settings.lyricBgStyle.desc")
                .group("background")
                .build());
        out.add(SettingSpec.slider(BG_SATURATION_KEY, LYRIC, "settings.lyricBgSaturation.title",
                        100, 0, 200, 10)
                .desc("settings.lyricBgSaturation.desc")
                .unit("%").dots()
                .group("background")
                .build());
        out.add(SettingSpec.slider("lyricFontSize", LYRIC, "settings.lyricFontSize.title",
                        28, 14, 40, 1)
                .unit(" px").dots()
                .group("lyricText")
                .build());
        out.add(SettingSpec.segmented("lyricFontWeight", LYRIC, "settings.lyricFontWeight.title", 2,
                        "settings.lyricFontWeight.thin", "settings.lyricFontWeight.light",
                        "settings.lyricFontWeight.regular", "settings.lyricFontWeight.medium")
                .group("lyricText")
                .build());
        out.add(SettingSpec.slider("lyricLineSpacing", LYRIC, "settings.lyricLineSpacing.title",
                        200, 100, 250, 5)
                .scale(100).unit("×").dots()
                .group("lyricText")
                .build());
        out.add(SettingSpec.toggle("lyricSpring", LYRIC, "settings.lyricSpring.title", true)
                .desc("settings.lyricSpring.desc")
                .group("lyricMotion")
                .build());
        out.add(SettingSpec.toggle("lyricScale", LYRIC, "settings.lyricScale.title", true)
                .desc("settings.lyricScale.desc")
                .group("lyricMotion")
                .build());
        out.add(SettingSpec.toggle("lyricGlow", LYRIC, "settings.lyricGlow.title", true)
                .desc("settings.lyricGlow.desc")
                .group("lyricMotion")
                .build());
        out.add(SettingSpec.toggle("lyricShadow", LYRIC, "settings.lyricShadow.title", true)
                .desc("settings.lyricShadow.desc")
                .group("lyricMotion")
                .build());
        out.add(SettingSpec.toggle("lyricLinearAnim", LYRIC, "settings.lyricLinearAnim.title", false)
                .desc("settings.lyricLinearAnim.desc")
                .group("lyricMotion")
                .build());
        out.add(SettingSpec.toggle("lyricEdgeBlur", LYRIC, "settings.lyricEdgeBlur.title", false)
                .desc("settings.lyricEdgeBlur.desc")
                .group("lyricMotion")
                .build());
        // Opt-in and desktop-only: rap rhyme emphasis re-lays out every line of the song.
        out.add(SettingSpec.toggle("lyricRhymeHighlight", LYRIC, "settings.lyricRhymeHighlight.title", false)
                .desc("settings.lyricRhymeHighlight.desc")
                .onlyOn(DESKTOP)
                .group("lyricMotion")
                .build());
        // Opt-in: sends each track's lyrics to the configured AI endpoint.
        out.add(SettingSpec.toggle("lyricRhymeAi", LYRIC, "settings.lyricRhymeAi.title", false)
                .desc("settings.lyricRhymeAi.desc")
                .onlyOn(DESKTOP)
                .group("lyricMotion")
                .build());
        // Wide-window layout: no cover, lyrics across the whole page, transport
        // and progress along the bottom. Desktop only — it needs a window much
        // wider than it is tall to read well, which a phone never is.
        //
        // Stored like any setting but with no row of its own: it is a way of
        // LOOKING at the lyric page, so it is toggled from the page itself,
        // next to the cover/lyrics switch, rather than from a list two screens
        // away. Same reasoning as the lyric timing offset.
        out.add(SettingSpec.hidden("lyricFullWidth", SettingSpec.SWITCH, false)
                .onlyOn(DESKTOP)
                .build());
        out.add(SettingSpec.toggle("temperaWholeLine", LYRIC, "settings.temperaWholeLine.title", false)
                .desc("settings.temperaWholeLine.desc")
                .group("tempera")
                .build());
        out.add(SettingSpec.slider("temperaGlyphSettleStretch", LYRIC, "settings.temperaGlyphSettleStretch.title", 50, 0, 100, 5)
                .unit(" %")
                .desc("settings.temperaGlyphSettleStretch.desc")
                .group("tempera")
                .build());
        out.add(SettingSpec.toggle("temperaImages", LYRIC, "settings.temperaImages.title", false)
                .desc("settings.temperaImages.desc")
                .group("tempera")
                .build());
        // ---- 悬浮歌词 (its own tab, Android only) -----------------------------
        // Same split as 桌面歌词: a separate surface with its own typography
        // and colours. A category with no rows on the running host is dropped,
        // so desktop never shows this tab.
        out.add(SettingSpec.toggle(OVERLAY_LYRIC_KEY, OVERLAY_LYRIC, "settings.overlayLyric.title", false)
                .desc("settings.overlayLyric.desc")
                .onlyOn(ANDROID)
                .group("overlayLyricGeneral")
                .build());
        out.add(SettingSpec.toggle(OVERLAY_LYRIC_LOCKED_KEY, OVERLAY_LYRIC, "settings.overlayLyricLocked.title", false)
                .desc("settings.overlayLyricLocked.desc")
                .onlyOn(ANDROID)
                .dependsOn(OVERLAY_LYRIC_KEY)
                .group("overlayLyricGeneral")
                .build());
        out.add(SettingSpec.toggle(OVERLAY_LYRIC_HIDE_ON_PAUSE_KEY, OVERLAY_LYRIC,
                        "settings.overlayLyricHideOnPause.title", false)
                .desc("settings.overlayLyricHideOnPause.desc")
                .onlyOn(ANDROID)
                .dependsOn(OVERLAY_LYRIC_KEY)
                .group("overlayLyricGeneral")
                .build());
        out.add(SettingSpec.slider(OVERLAY_LYRIC_FONT_SIZE_KEY, OVERLAY_LYRIC,
                        "settings.overlayLyricFontSize.title", 16, 12, 28, 1)
                .unit(" px").dots()
                .onlyOn(ANDROID)
                .dependsOn(OVERLAY_LYRIC_KEY)
                .group("overlayLyricLook")
                .build());
        out.add(SettingSpec.slider(OVERLAY_LYRIC_WIDTH_KEY, OVERLAY_LYRIC,
                        "settings.overlayLyricWidth.title", 90, 50, 100, 5)
                .unit("%").dots()
                .onlyOn(ANDROID)
                .dependsOn(OVERLAY_LYRIC_KEY)
                .group("overlayLyricLook")
                .build());
        out.add(SettingSpec.action("centerOverlayLyric", OVERLAY_LYRIC,
                        "settings.overlayLyricCenter.title", "settings.overlayLyricCenter.button")
                .onlyOn(ANDROID)
                .dependsOn(OVERLAY_LYRIC_KEY)
                .group("overlayLyricLook")
                .build());
        out.add(SettingSpec.slider(OVERLAY_LYRIC_BG_OPACITY_KEY, OVERLAY_LYRIC,
                        "settings.overlayLyricBgOpacity.title", 63, 0, 100, 5)
                .unit("%").dots()
                .onlyOn(ANDROID)
                .dependsOn(OVERLAY_LYRIC_KEY)
                .group("overlayLyricLook")
                .build());
        out.add(SettingSpec.slider(OVERLAY_LYRIC_LINE_SPACING_KEY, OVERLAY_LYRIC,
                        "settings.overlayLyricLineSpacing.title", 210, 100, 300, 10)
                .scale(100).unit("×").dots()
                .desc("settings.overlayLyricLineSpacing.desc")
                .onlyOn(ANDROID)
                .dependsOn(OVERLAY_LYRIC_KEY)
                .group("overlayLyricLook")
                .build());
        out.add(SettingSpec.slider(OVERLAY_LYRIC_HEIGHT_KEY, OVERLAY_LYRIC,
                        "settings.overlayLyricHeight.title", 0, 0, 200, 4)
                .unit("dp").dots()
                .desc("settings.overlayLyricHeight.desc")
                .onlyOn(ANDROID)
                .dependsOn(OVERLAY_LYRIC_KEY)
                .group("overlayLyricLook")
                .build());
        out.add(SettingSpec.color(OVERLAY_LYRIC_SUNG_COLOR_KEY, OVERLAY_LYRIC,
                        "settings.overlayLyricSungColor.title", "")
                .desc("settings.overlayLyricSungColor.desc")
                .onlyOn(ANDROID)
                .dependsOn(OVERLAY_LYRIC_KEY)
                .group("overlayLyricInk")
                .build());
        out.add(SettingSpec.color(OVERLAY_LYRIC_UNSUNG_COLOR_KEY, OVERLAY_LYRIC,
                        "settings.overlayLyricUnsungColor.title", "")
                .desc("settings.overlayLyricUnsungColor.desc")
                .onlyOn(ANDROID)
                .dependsOn(OVERLAY_LYRIC_KEY)
                .group("overlayLyricInk")
                .build());
        out.add(SettingSpec.toggle(OVERLAY_LYRIC_OUTLINE_KEY, OVERLAY_LYRIC,
                        "settings.overlayLyricOutline.title", true)
                .desc("settings.overlayLyricOutline.desc")
                .onlyOn(ANDROID)
                .dependsOn(OVERLAY_LYRIC_KEY)
                .group("overlayLyricInk")
                .build());
        out.add(SettingSpec.color(OVERLAY_LYRIC_OUTLINE_COLOR_KEY, OVERLAY_LYRIC,
                        "settings.overlayLyricOutlineColor.title", "")
                .desc("settings.overlayLyricOutlineColor.desc")
                .onlyOn(ANDROID)
                .dependsOn(OVERLAY_LYRIC_KEY)
                .group("overlayLyricInk")
                .build());
        // ---- 桌面歌词 (its own tab, desktop only) -----------------------------
        // Everything below the master switch is deliberately independent of the
        // lyric page's own typography: the floating window sits on the wallpaper,
        // not on a controlled backdrop, so it needs its own size/weight/colours.
        // dependsOn hides the whole block while the feature is off.
        out.add(SettingSpec.toggle("desktopLyricEnabled", DESKTOP_LYRIC,
                        "settings.desktopLyric.title", false)
                .desc("settings.desktopLyric.desc")
                .onlyOn(DESKTOP)
                .group("desktopLyricGeneral")
                .build());
        out.add(SettingSpec.toggle(DESKTOP_LYRIC_LOCKED_KEY, DESKTOP_LYRIC,
                        "settings.desktopLyricLocked.title", false)
                .desc("settings.desktopLyricLocked.desc")
                .onlyOn(DESKTOP)
                .dependsOn("desktopLyricEnabled")
                .group("desktopLyricGeneral")
                .build());
        // The window itself can also be dragged from its bottom-right corner —
        // this slider and that drag write the same value, so either one moves
        // the other. Percent of the 900x180 base size, aspect ratio fixed: an
        // arbitrarily stretched pill never looked intentional in practice.
        out.add(SettingSpec.slider(DESKTOP_LYRIC_SCALE_KEY, DESKTOP_LYRIC,
                        "settings.desktopLyricScale.title", 100, 70, 160, 5)
                .unit("%").dots()
                .onlyOn(DESKTOP)
                .dependsOn("desktopLyricEnabled")
                .group("desktopLyricGeneral")
                .build());
        // Default (45) is higher than the old hidden-state 28%: at 28% the
        // backdrop was close enough to invisible that legibility depended on
        // outline/shadow. Floor is 0 so the window can sit with no black box.
        out.add(SettingSpec.slider(DESKTOP_LYRIC_IDLE_OPACITY_KEY, DESKTOP_LYRIC,
                        "settings.desktopLyricIdleOpacity.title", 45, 0, 90, 5)
                .desc("settings.desktopLyricIdleOpacity.desc")
                .unit("%").dots()
                .onlyOn(DESKTOP)
                .dependsOn("desktopLyricEnabled")
                .group("desktopLyricGeneral")
                .build());
        out.add(SettingSpec.action("pickDesktopLyricFont", DESKTOP_LYRIC,
                        "settings.desktopLyricFont.title", "")
                .provider("desktopLyricFontName")
                .onlyOn(DESKTOP)
                .dependsOn("desktopLyricEnabled")
                .group("desktopLyricText")
                .build());
        out.add(SettingSpec.slider("desktopLyricFontSize", DESKTOP_LYRIC,
                        "settings.desktopLyricFontSize.title", 26, 18, 38, 1)
                .unit(" px").dots()
                .onlyOn(DESKTOP)
                .dependsOn("desktopLyricEnabled")
                .group("desktopLyricText")
                .build());
        out.add(SettingSpec.segmented("desktopLyricFontWeight", DESKTOP_LYRIC,
                        "settings.desktopLyricFontWeight.title", 2,
                        "settings.lyricFontWeight.thin", "settings.lyricFontWeight.light",
                        "settings.lyricFontWeight.regular", "settings.lyricFontWeight.medium")
                .onlyOn(DESKTOP)
                .dependsOn("desktopLyricEnabled")
                .group("desktopLyricText")
                .build());
        // The window floats over whatever is on screen, not the app's own
        // backdrop, so a text colour picked for the app's current theme can be
        // the wrong one for what happens to be underneath. This decouples the
        // two; the two colour rows below still win over either when set.
        out.add(SettingSpec.segmented(DESKTOP_LYRIC_COLOR_SCHEME_KEY, DESKTOP_LYRIC,
                        "settings.desktopLyricColorScheme.title", MODE_SYSTEM,
                        "settings.desktopLyricColorScheme.app", "settings.desktopLyricColorScheme.light",
                        "settings.desktopLyricColorScheme.dark", "settings.desktopLyricColorScheme.contrast")
                .desc("settings.desktopLyricColorScheme.desc")
                .onlyOn(DESKTOP)
                .dependsOn("desktopLyricEnabled")
                .group("desktopLyricInk")
                .build());
        out.add(SettingSpec.color(DESKTOP_LYRIC_SUNG_COLOR_KEY, DESKTOP_LYRIC,
                        "settings.desktopLyricSungColor.title", "")
                .desc("settings.desktopLyricSungColor.desc")
                .onlyOn(DESKTOP)
                .dependsOn("desktopLyricEnabled")
                .group("desktopLyricInk")
                .build());
        out.add(SettingSpec.color(DESKTOP_LYRIC_UNSUNG_COLOR_KEY, DESKTOP_LYRIC,
                        "settings.desktopLyricUnsungColor.title", "")
                .desc("settings.desktopLyricUnsungColor.desc")
                .onlyOn(DESKTOP)
                .dependsOn("desktopLyricEnabled")
                .group("desktopLyricInk")
                .build());
        out.add(SettingSpec.toggle("desktopLyricOutline", DESKTOP_LYRIC,
                        "settings.desktopLyricOutline.title", true)
                .desc("settings.desktopLyricOutline.desc")
                .onlyOn(DESKTOP)
                .dependsOn("desktopLyricEnabled")
                .group("desktopLyricInk")
                .build());
        out.add(SettingSpec.toggle("desktopLyricShadow", DESKTOP_LYRIC,
                        "settings.desktopLyricShadow.title", true)
                .desc("settings.desktopLyricShadow.desc")
                .onlyOn(DESKTOP)
                .dependsOn("desktopLyricEnabled")
                .group("desktopLyricInk")
                .build());
        // ---- 本地 -----------------------------------------------------------
        out.add(SettingSpec.slider("maxCacheSizeMB", LOCAL, "settings.maxCacheSize.title",
                        200, 50, 1024, 1)
                .unit(" MB").group("cache")
                .build());
        out.add(SettingSpec.action("clearCache", LOCAL, "settings.cacheUsage.title",
                        "settings.cacheUsage.button")
                .provider("cacheUsage").inlineProvider().buttonType("outlined")
                .group("cache")
                .build());
        out.add(SettingSpec.path("cacheFolder", LOCAL, "settings.cacheFolder.title", "")
                .desc("settings.cacheFolder.desc")
                .hint("settings.folder.hint")
                .group("cache")
                .onlyOn(DESKTOP)
                .build());
        out.add(SettingSpec.path("musicFolder", LOCAL, "settings.musicFolder.title", "")
                .desc("settings.musicFolder.desc")
                .hint("settings.folder.hint")
                .onlyOn(DESKTOP)
                .group("folders")
                .build());
        out.add(SettingSpec.path("downloadFolder", LOCAL, "settings.downloadFolder.title", "")
                .desc("settings.downloadFolder.desc")
                .hint("settings.folder.hint")
                .onlyOn(DESKTOP)
                .group("folders")
                .build());
        out.add(SettingSpec.action("chooseDownloadFolder", LOCAL, "settings.downloadFolder.title",
                        "settings.downloadFolder.choose")
                .provider("downloadFolder")
                .onlyOn(ANDROID)
                .group("folders")
                .build());
        out.add(SettingSpec.toggle(DOWNLOAD_COVER_KEY, LOCAL, "settings.downloadCover.title", true)
                .desc("settings.downloadCover.desc")
                .group("folders")
                .build());
        out.add(SettingSpec.toggle(DOWNLOAD_LYRICS_KEY, LOCAL, "settings.downloadLyrics.title", true)
                .desc("settings.downloadLyrics.desc")
                .group("folders")
                .build());
        for (String platform : new String[] { DESKTOP, ANDROID }) {
            out.add(SettingSpec.action("resetDownloadFolder", LOCAL, "settings.downloadFolder.reset",
                            "settings.downloadFolder.resetButton")
                    .onlyOn(platform)
                    .group("folders")
                    .build());
        }

        // ---- 关于 -----------------------------------------------------------
        // GitHub mirror used to sit under 播放 even though it only accelerates
        // app/plugin downloads — next to 检查更新 is where people look for it.
        out.add(SettingSpec.toggle("mirror", ABOUT, "settings.mirror.title",
                        isSimplifiedChinese())
                .desc("settings.mirror.desc")
                .group("network")
                .build());
        out.add(SettingSpec.action("openRepo", ABOUT, "QPlayer", "")
                .provider("version").inlineProvider()
                // Hard-coded breaks keep each feature line whole at this width.
                .desc("settings.about.desc")
                .group("app")
                .build());
        out.add(SettingSpec.action("checkUpdate", ABOUT, "settings.checkUpdate.title", "")
                .icon("system_update")
                .group("app")
                .build());

        return out;
    }

    /** Mainland-Chinese UI locale (zh, not Traditional, not TW/HK/MO) — the one
     *  place that test lives now; both platform Settings classes used to carry
     *  their own copy of it. */
    public static boolean isSimplifiedChinese() {
        java.util.Locale l = java.util.Locale.getDefault();
        if (!"zh".equalsIgnoreCase(l.getLanguage())) return false;
        if ("Hant".equalsIgnoreCase(l.getScript())) return false;
        String country = l.getCountry();
        return !("TW".equalsIgnoreCase(country) || "HK".equalsIgnoreCase(country)
                || "MO".equalsIgnoreCase(country));
    }
}
