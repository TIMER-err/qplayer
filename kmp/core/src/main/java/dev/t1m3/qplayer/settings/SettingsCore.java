package dev.t1m3.qplayer.settings;

import dev.t1m3.qplayer.bridge.PlayerController;
import dev.t1m3.qplayer.i18n.I18n;
import dev.t1m3.qplayer.lyric.LyricConfig;
import dev.t1m3.qplayer.lyric.LyricFontHost;
import dev.t1m3.qplayer.lyric.LyricSettings;
import dev.t1m3.qplayer.reactive.Property;
import java.io.IOException;
import java.util.Objects;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The {@code settings} context global: one value store, one set of side effects,
 * one UI, shared by both hosts.
 *
 * <p>The settings page reads {@link #categories()} and {@link #rows(String)} and
 * renders whatever comes back — there is no hand-written row per setting on
 * either side. The UI reads a value with {@link #value(String)}, backed by one
 * {@link Property} per setting, so generated rows stay as current as
 * hand-written ones were.
 *
 * <p>What each host still owns: a {@link SettingsStore} (JSON file vs
 * SharedPreferences), the platform id (so desktop-only rows don't show up on
 * Android), defaults that depend on the environment ({@link #setDefault}),
 * actions and live text the page can invoke/show ({@link #registerAction},
 * {@link #registerInfo}), and any extra reaction to a change
 * ({@link #onChange}). Everything else — persistence, clamping, the lyric/font/
 * player-controller wiring — happens here.
 */
public final class SettingsCore implements LyricSettings {
    static final String APP_VOLUME_KEY = "volume";

    /** Resolved dark flag (mode + system state), read by the theme. Derived,
     *  never persisted. */
    public final Property<Boolean> resolvedDark = new Property<>(Boolean.FALSE);
    /** Safe-area insets in logical px; Android publishes system-bar/cutout values,
     *  desktop leaves the side and bottom values at 0. */
    public final Property<Double> topInset = new Property<>(0.0);
    public final Property<Double> bottomInset = new Property<>(0.0);
    public final Property<Double> leftInset = new Property<>(0.0);
    public final Property<Double> rightInset = new Property<>(0.0);
    /** Installed font families for the picker dialog. Not persisted. */
    public final Property<List<String>> availableFontFamilies =
            new Property<>(Collections.emptyList());
    /** Desktop sets this when a requested Vulkan backend failed and startup
     *  continued with OpenGL. Non-persistent; Main.qml presents the explanation. */
    public final Property<Boolean> graphicsFallbackNotice = new Property<>(Boolean.FALSE);
    /** App-local playback gain in percent. Stored outside the generated catalog
     *  because its controls live in player chrome, not on the settings page. */
    public final Property<Integer> appVolume = new Property<>(80);

    private final Map<String, SettingSpec> specsByKey = new LinkedHashMap<>();
    private final Map<String, Property<Object>> values = new HashMap<>();
    private final Map<String, List<Consumer<Object>>> hooks = new HashMap<>();
    private final Map<String, Object> defaultOverrides = new HashMap<>();
    private final Map<String, Runnable> actions = new HashMap<>();
    private final Map<String, Supplier<String>> infos = new HashMap<>();

    private List<SettingSpec> specs = Collections.emptyList();
    private SettingsStore store;
    private String platform = SettingSpec.ANY;
    private PlayerController controller;
    private volatile DirectoryPicker directoryPicker;
    /** Plain thread-safe mirror for non-QML consumers such as desktop lyrics. */
    private volatile boolean resolvedDarkSnapshot;
    private boolean systemDark;
    private boolean loaded;

    // ---- host setup ---------------------------------------------------------

    /** Override a default that only the host knows (a home-relative music folder,
     *  the platform cache directory). Call before {@link #load}. */
    public void setDefault(String key, Object value) {
        defaultOverrides.put(key, value);
    }

    /** Wire the settings that drive playback. Call before {@link #load} so the
     *  controller sees the persisted values as they're seeded. */
    public void attach(PlayerController controller) {
        this.controller = controller;
    }

    /** A button row's handler ({@link SettingSpec#action}). */
    public void registerAction(String id, Runnable r) {
        actions.put(id, r);
    }

    /** Live text for an info row or an action row's subtitle
     *  ({@link SettingSpec#provider}). */
    public void registerInfo(String id, Supplier<String> s) {
        infos.put(id, s);
    }

    /** Extra reaction to a value change, on top of the built-in effects. Fires
     *  after the new value is stored and persisted. */
    public void onChange(String key, Consumer<Object> handler) {
        synchronized (hooks) {
            hooks.computeIfAbsent(key, k -> new ArrayList<>()).add(handler);
        }
    }

    public void removeOnChange(String key, Consumer<Object> handler) {
        synchronized (hooks) {
            List<Consumer<Object>> handlers = hooks.get(key);
            if (handlers == null) return;
            handlers.remove(handler);
            if (handlers.isEmpty()) hooks.remove(key);
        }
    }

    /** Host hook for a platform directory chooser. The host must invoke the
     *  supplied callback on the QML/render thread. Desktop installs this after
     *  its window has been initialized; Android currently has no directory rows. */
    @FunctionalInterface
    public interface DirectoryPicker {
        void pick(String initialPath, Consumer<String> onPicked);
    }

    public void setDirectoryPicker(DirectoryPicker picker) {
        this.directoryPicker = picker;
    }

    /** Host hook for choosing a font file. The host opens its own chooser and
     *  hands the bytes back through {@link #importFontBytes} on the QML/render
     *  thread — it is not a {@code Consumer<String>} like the directory picker
     *  because Android's picker returns a content:// URI, not a path. */
    @FunctionalInterface
    public interface FontPicker {
        void pick();
    }

    private volatile FontPicker fontPicker;

    public void setFontPicker(FontPicker picker) {
        this.fontPicker = picker;
    }

    /** Raised by the picker dialog's "import from file" row. */
    public void openFontImport() {
        FontPicker picker = fontPicker;
        if (picker != null) picker.pick();
    }

    /**
     * Store a font file the user picked and switch to it.
     *
     * <p>Selecting it immediately is the point of the gesture: nobody imports a
     * font to then hunt for it in a list of two hundred. It is applied to
     * whichever font source the picker was opened for ({@link #fontPickerTarget},
     * still set — the dialog closes when the chooser opens, and the host's
     * chooser answers much later). Must run on the QML/render thread.
     */
    public void importFontBytes(byte[] bytes, String filename) {
        LyricFontHost fonts = LyricFontHost.current();
        String family = fonts.importFont(bytes, filename);
        if (family == null || family.isEmpty()) {
            toast(I18n.tr("font.import.failed"));
            return;
        }
        fonts.reloadFileIndex();
        refreshFontFamilies();
        setFontSelectionFor(fontPickerTarget.peek(), family);
        toast(I18n.tr("font.import.done", family));
    }

    private void toast(String message) {
        PlayerController c = controller;
        if (c != null) c.toast.set(message);
    }

    /**
     * Seed every value from {@code store} and start persisting writes.
     *
     * @param platform {@link SettingsCatalog#DESKTOP} or
     *                 {@link SettingsCatalog#ANDROID} — filters the row list.
     */
    public void load(SettingsStore store, String platform) {
        this.store = store;
        this.platform = platform;
        appVolume.set(Math.max(0, Math.min(100, store.getInt(APP_VOLUME_KEY, 80))));
        migrateLegacyKeys();
        this.specs = new ArrayList<>();
        for (SettingSpec s : SettingsCatalog.specs()) {
            if (!s.appliesTo(platform)) continue;
            specs.add(s);
            specsByKey.put(s.key, s);
            if (s.hasValue()) values.put(s.key, new Property<>(read(s)));
        }
        specs = Collections.unmodifiableList(specs);
        availableFontFamilies.set(sortedFontFamilies());
        registerFontProviders();
        loaded = true;
        applyAll();
    }

    // ---- QML API ------------------------------------------------------------

    /**
     * Tab ids, in declaration order, minus any that this host has no rows for.
     *
     * <p>A category can be entirely platform-specific (桌面歌词 is desktop-only),
     * and a tab that opens onto nothing is worse than no tab. The plugins tab is
     * the one exception: its content is contributed by the page itself rather
     * than by catalog rows, so it stays even while the catalog has none.
     */
    public List<String> categories() {
        List<String> out = new ArrayList<>(SettingsCatalog.CATEGORIES.size());
        for (String category : SettingsCatalog.CATEGORIES) {
            if (SettingsCatalog.PLUGINS.equals(category) || !rows(category).isEmpty()) {
                out.add(category);
            }
        }
        return Collections.unmodifiableList(out);
    }

    /** The rows of one category, in declaration order. */
    public List<SettingSpec> rows(String category) {
        List<SettingSpec> out = new ArrayList<>();
        for (SettingSpec s : specs) {
            if (!s.hidden && s.category.equals(category)) out.add(s);
        }
        return out;
    }

    /** The cards of one category: consecutive rows sharing a group id, in
     *  declaration order. The page renders one card per group. */
    public List<SettingGroup> groups(String category) {
        List<SettingGroup> out = new ArrayList<>();
        List<SettingSpec> current = null;
        String currentId = null;
        for (SettingSpec s : rows(category)) {
            if (current == null || !s.group.equals(currentId)) {
                current = new ArrayList<>();
                currentId = s.group;
                out.add(new SettingGroup(currentId, current));
            }
            current.add(s);
        }
        return out;
    }

    /** Current value, as a reactive read: called inside a QML binding this
     *  registers the backing Property, so the binding re-evaluates on change. */
    public Object value(String key) {
        Property<Object> p = values.get(key);
        return p != null ? p.get() : null;
    }

    /** Whether this build has the setting at all (desktop-only rows on Android). */
    public boolean has(String key) {
        return values.containsKey(key);
    }

    /** Write from the UI: normalizes (QML hands integers over as Long), clamps a
     *  numeric control to its declared range, persists, then applies. */
    public void setValue(String key, Object raw) {
        SettingSpec spec = specsByKey.get(key);
        Property<Object> p = values.get(key);
        if (spec == null || p == null) return;
        Object v = normalize(spec, raw);
        if (v == null || v.equals(p.peek())) return;
        p.set(v);
        persist(spec, v);
        apply(spec, v);
    }

    /** Persist and apply the app-local gain used by the player chrome. */
    public void setAppVolume(int percent) {
        int clamped = Math.max(0, Math.min(100, percent));
        if (clamped == appVolume.peek()) return;
        appVolume.set(clamped);
        if (store != null) store.putInt(APP_VOLUME_KEY, clamped);
        if (controller != null) controller.setVolume(clamped / 100f);
    }

    /** Owner thread only. Persist the validated, changed values as one batch before publishing
     *  properties or notifying any consumer. Host-specific preferences are skipped on other hosts. */
    public void applyTransfer(SettingsTransfer.Values backup) throws IOException {
        Map<String, Object> changed = new LinkedHashMap<>();
        backup.entries().forEach((key, value) -> {
            Object old;
            if (APP_VOLUME_KEY.equals(key)) old = appVolume.peek();
            else if (FONT_KEY.equals(key)) old = fontSelection();
            else if (DESKTOP_LYRIC_FONT_KEY.equals(key) && SettingsCatalog.DESKTOP.equals(platform)) {
                old = fontSelectionOf(key);
            } else if (has(key)) {
                old = peek(key);
            } else {
                return;
            }
            if (!Objects.equals(old, value)) changed.put(key, value);
        });
        if (changed.isEmpty()) return;
        store.putBatch(changed);
        changed.forEach((key, value) -> {
            Property<Object> property = values.get(key);
            if (property != null) property.set(value);
        });
        if (changed.containsKey(SettingsCatalog.LANGUAGE_KEY)) applyLanguage();
        if (changed.containsKey("darkMode")) recomputeDark();
        if (changed.containsKey(FONT_KEY)) {
            LyricFontHost.current().setSelection((String) changed.get(FONT_KEY));
        }
        if (changed.keySet().stream().anyMatch(SettingsCore::affectsLyricConfig)) applyLyricConfig();
        else if (changed.containsKey(FONT_KEY)) LyricFontHost.current().warmupFromConfig();
        if (changed.containsKey(FONT_KEY) || changed.containsKey(DESKTOP_LYRIC_FONT_KEY)) {
            fontFamilyChanged.set(fontFamilyChanged.peek() + 1);
        }
        if (changed.get(APP_VOLUME_KEY) instanceof Integer volume) {
            appVolume.set(volume);
            if (controller != null) controller.setVolume(volume / 100f);
        }
        changed.forEach((key, value) -> {
            if (has(key)) applyControllerSetting(key);
            if (has(key) || DESKTOP_LYRIC_FONT_KEY.equals(key)) fireHooks(key, value);
        });
    }

    /** Stepper -/+ , clamped. Keeps the arithmetic out of every generated row. */
    public void bump(String key, int direction) {
        SettingSpec spec = specsByKey.get(key);
        if (spec == null || !SettingSpec.STEPPER.equals(spec.type)) return;
        setValue(key, intOf(key) + direction * spec.step);
    }

    /** Text shown by an info row / an action row's subtitle. */
    public String info(String provider) {
        Supplier<String> s = infos.get(provider);
        if (s == null) return "";
        String v = s.get();
        return v != null ? v : "";
    }

    /** Run an action row's handler. */
    public void invoke(String action) {
        Runnable r = actions.get(action);
        if (r != null) r.run();
    }

    /** Open the host directory chooser for a PATH setting. Cancelling leaves the
     *  current value untouched. */
    public void pickDirectory(String key) {
        SettingSpec spec = specsByKey.get(key);
        DirectoryPicker picker = directoryPicker;
        if (picker == null || spec == null || !SettingSpec.PATH.equals(spec.type)) return;
        picker.pick(str(key), selected -> {
            if (selected == null || selected.trim().isEmpty()) return;
            setValue(key, selected);
        });
    }

    // ---- Java API -----------------------------------------------------------

    public boolean bool(String key) {
        return Boolean.TRUE.equals(peek(key));
    }

    public int intOf(String key) {
        Object v = peek(key);
        return v instanceof Number ? ((Number) v).intValue() : 0;
    }

    /** User interface zoom as a multiplier of the display scale. Out-of-range
     *  persisted values (hand-edited or from another build) are clamped. */
    public float uiScaleFactor() {
        Object v = peek(SettingsCatalog.UI_SCALE_KEY);
        int percent = v instanceof Number ? ((Number) v).intValue() : SettingsCatalog.UI_SCALE_DEFAULT;
        return Math.max(SettingsCatalog.UI_SCALE_MIN,
                Math.min(SettingsCatalog.UI_SCALE_MAX, percent)) / 100f;
    }

    public String str(String key) {
        Object v = peek(key);
        return v instanceof String ? (String) v : "";
    }

    /** Host-side write (not from QML) — same path, so effects still run. */
    public void put(String key, Object value) {
        setValue(key, value);
    }

    private Object peek(String key) {
        Property<Object> p = values.get(key);
        return p != null ? p.peek() : null;
    }

    // ---- dark mode ----------------------------------------------------------

    /** Safe-area insets in logical px (render thread). */
    public void setInsets(double left, double top, double right, double bottom) {
        leftInset.set(left);
        topInset.set(top);
        rightInset.set(right);
        bottomInset.set(bottom);
    }

    /** Desktop only reserves a custom title bar at the top. */
    public void setInsets(double top, double bottom) {
        setInsets(0, top, 0, bottom);
    }

    /** The OS's current dark state; hosts that can observe it live call this on
     *  every change, the others once at startup. */
    public void setSystemDark(boolean dark) {
        if (systemDark == dark && loaded) return;
        systemDark = dark;
        recomputeDark();
    }

    public boolean resolvedDarkValue() {
        return resolvedDarkSnapshot;
    }

    private void recomputeDark() {
        int mode = intOf("darkMode");
        boolean dark = mode == SettingsCatalog.MODE_DARK
                || (mode == SettingsCatalog.MODE_SYSTEM && systemDark);
        resolvedDarkSnapshot = dark;
        resolvedDark.set(dark);
    }

    // ---- LyricSettings ------------------------------------------------------

    @Override public boolean temperaWholeLine() { return bool("temperaWholeLine"); }
    @Override public int temperaGlyphSettleStretch() { return intOf("temperaGlyphSettleStretch"); }
    @Override public boolean temperaImages() { return bool("temperaImages"); }
    @Override public int lyricFontSize() { return intOf("lyricFontSize"); }
    @Override public boolean lyricFullWidth() { return bool("lyricFullWidth"); }

    @Override
    public float topInset() {
        Double v = topInset.peek();
        return v != null ? v.floatValue() : 0f;
    }

    @Override
    public boolean lyricBgStatic() {
        return intOf(SettingsCatalog.BG_MODE_KEY) == 1;
    }

    @Override
    public int lyricBgStyle() {
        return intOf(SettingsCatalog.BG_STYLE_KEY);
    }

    @Override
    public int lyricBgSaturation() {
        return intOf(SettingsCatalog.BG_SATURATION_KEY);
    }

    // ---- value plumbing -----------------------------------------------------

    private Object read(SettingSpec spec) {
        Object def = defaultOverrides.containsKey(spec.key) ? defaultOverrides.get(spec.key) : spec.def;
        switch (spec.type) {
            case SettingSpec.SWITCH:
                return store.getBool(spec.key, Boolean.TRUE.equals(def));
            case SettingSpec.STEPPER:
            case SettingSpec.SLIDER:
            case SettingSpec.SEGMENTED:
            case SettingSpec.RADIO:
            case SettingSpec.DROPDOWN:
                return store.getInt(spec.key, def instanceof Number ? ((Number) def).intValue() : 0);
            case SettingSpec.TEXT:
            case SettingSpec.PATH:
            case SettingSpec.COLOR:
                return store.getString(spec.key, def instanceof String ? (String) def : "");
            default:
                return null;
        }
    }

    private void persist(SettingSpec spec, Object v) {
        switch (spec.type) {
            case SettingSpec.SWITCH:
                store.putBool(spec.key, Boolean.TRUE.equals(v));
                break;
            case SettingSpec.STEPPER:
            case SettingSpec.SLIDER:
            case SettingSpec.SEGMENTED:
            case SettingSpec.RADIO:
            case SettingSpec.DROPDOWN:
                store.putInt(spec.key, v instanceof Number ? ((Number) v).intValue() : 0);
                break;
            case SettingSpec.TEXT:
            case SettingSpec.PATH:
            case SettingSpec.COLOR:
                store.putString(spec.key, v instanceof String ? (String) v : "");
                break;
            default:
                break;
        }
    }

    /** QML writes arrive as Long/Double for numbers and can be anything for a
     *  text field; coerce to the spec's own type and clamp numeric controls. */
    private Object normalize(SettingSpec spec, Object raw) {
        switch (spec.type) {
            case SettingSpec.SWITCH:
                return Boolean.TRUE.equals(raw);
            case SettingSpec.STEPPER:
            case SettingSpec.SLIDER: {
                if (!(raw instanceof Number)) return null;
                int v = ((Number) raw).intValue();
                int clamped = Math.max(spec.min, Math.min(spec.max, v));
                if (SettingSpec.SLIDER.equals(spec.type) && spec.dots && spec.step > 0) {
                    int steps = Math.round((clamped - spec.min) / (float) spec.step);
                    clamped = Math.max(spec.min,
                            Math.min(spec.max, spec.min + steps * spec.step));
                }
                return clamped;
            }
            case SettingSpec.SEGMENTED:
            case SettingSpec.RADIO:
            case SettingSpec.DROPDOWN: {
                if (!(raw instanceof Number)) return null;
                int v = ((Number) raw).intValue();
                int last = Math.max(0, spec.options.size() - 1);
                return Math.max(0, Math.min(last, v));
            }
            case SettingSpec.TEXT:
            case SettingSpec.PATH:
                return raw != null ? raw.toString() : "";
            case SettingSpec.COLOR:
                return normalizeColor(raw);
            default:
                return null;
        }
    }

    /** "#rrggbb", lowercased; anything else (including QML's "#aarrggbb" form and
     *  the picker's reset) becomes empty, i.e. "use this row's automatic default". */
    private static String normalizeColor(Object raw) {
        if (raw == null) return "";
        String hex = raw.toString().trim();
        if (hex.startsWith("#")) hex = hex.substring(1);
        if (hex.length() == 8) hex = hex.substring(2);
        if (hex.length() != 6) return "";
        for (int i = 0; i < 6; i++) {
            if (Character.digit(hex.charAt(i), 16) < 0) return "";
        }
        return "#" + hex.toLowerCase(java.util.Locale.ROOT);
    }

    // ---- side effects -------------------------------------------------------

    /** Push every seeded value into whatever consumes it. Runs once at load, so
     *  a consumer sees the persisted state without the host replaying it. */
    private void applyAll() {
        // Before anything reads a string: every other consumer resolves keys
        // through whatever language is active at that moment.
        applyLanguage();
        recomputeDark();
        applyLyricConfig();
        LyricFontHost.current().setSelection(fontSelection());
        if (controller != null) controller.setVolume(appVolume.peek() / 100f);
        for (SettingSpec s : specs) {
            if (!s.hasValue()) continue;
            applyControllerSetting(s.key);
            fireHooks(s.key, peek(s.key));
        }
    }

    private void apply(SettingSpec spec, Object v) {
        if (SettingsCatalog.LANGUAGE_KEY.equals(spec.key)) {
            applyLanguage();
        } else if (affectsLyricConfig(spec.key)) {
            applyLyricConfig();
        } else if ("darkMode".equals(spec.key)) {
            recomputeDark();
        } else {
            applyControllerSetting(spec.key);
        }
        fireHooks(spec.key, v);
    }

    private static boolean affectsLyricConfig(String key) {
        return key.startsWith("lyric") && !SettingsCatalog.BG_MODE_KEY.equals(key);
    }

    private void fireHooks(String key, Object v) {
        List<Consumer<Object>> listeners;
        synchronized (hooks) {
            List<Consumer<Object>> registered = hooks.get(key);
            if (registered == null) return;
            listeners = new ArrayList<>(registered);
        }
        for (Consumer<Object> listener : listeners) listener.accept(v);
    }

    private void applyControllerSetting(String key) {
        if (controller == null) return;
        switch (key) {
            case "mirror": controller.setUpdateMirror(bool(key)); break;
            case "fade": controller.setFadeEnabled(bool(key)); break;
            case SettingsCatalog.FADE_DURATION_MS_KEY:
                controller.setFadeDurationMs(fadeDurationMsForOption(intOf(key)));
                break;
            case "highQuality": controller.setHighQualityEnabled(bool(key)); break;
            case SettingsCatalog.PLAYBACK_SPEED_KEY:
                controller.setPlaybackSpeed(playbackSpeedForOption(intOf(key)));
                break;
            case SettingsCatalog.EQ_PRESET_KEY:
                controller.setEqualizerPreset(intOf(key));
                break;
            case SettingsCatalog.LOUDNESS_NORMALIZATION_KEY:
            case SettingsCatalog.LOUDNESS_GAIN_DB_KEY:
                applyLoudnessSetting();
                break;
            case "maxCacheSizeMB": controller.setCacheMaxSizeMB(intOf(key)); break;
            case SettingsCatalog.HOME_PLAYLIST_LIMIT_KEY:
                controller.setHomePlaylistLimit(intOf(key));
                break;
            default: break;
        }
    }

    private static int fadeDurationMsForOption(int option) {
        return switch (option) {
            case SettingsCatalog.FADE_DURATION_150 -> 150;
            case SettingsCatalog.FADE_DURATION_300 -> 300;
            case SettingsCatalog.FADE_DURATION_1000 -> 1000;
            default -> 600;
        };
    }

    private static float playbackSpeedForOption(int option) {
        return switch (option) {
            case SettingsCatalog.PLAYBACK_SPEED_0_5X -> 0.5f;
            case SettingsCatalog.PLAYBACK_SPEED_0_75X -> 0.75f;
            case SettingsCatalog.PLAYBACK_SPEED_1_25X -> 1.25f;
            case SettingsCatalog.PLAYBACK_SPEED_1_5X -> 1.5f;
            case SettingsCatalog.PLAYBACK_SPEED_2_0X -> 2.0f;
            default -> 1.0f;
        };
    }

    private void applyLoudnessSetting() {
        if (controller == null) return;
        boolean enabled = bool(SettingsCatalog.LOUDNESS_NORMALIZATION_KEY);
        int gainDb = intOf(SettingsCatalog.LOUDNESS_GAIN_DB_KEY);
        controller.setLoudnessGainMb(enabled ? Math.max(0, gainDb) * 100 : 0);
    }

    private void applyLanguage() {
        int choice = intOf(SettingsCatalog.LANGUAGE_KEY);
        I18n.instance().setLanguage(switch (choice) {
            case SettingsCatalog.LANGUAGE_ZH_CN -> "zh_CN";
            case SettingsCatalog.LANGUAGE_EN_US -> "en_US";
            case SettingsCatalog.LANGUAGE_ZH_TW -> "zh_TW";
            case SettingsCatalog.LANGUAGE_JA_JP -> "ja_JP";
            case SettingsCatalog.LANGUAGE_ES_ES -> "es_ES";
            default -> I18n.systemLanguage();
        });
    }

    private void applyLyricConfig() {
        LyricConfig c = LyricConfig.instance;
        c.lyricFontSize.setValue(intOf("lyricFontSize"));
        int w = Math.max(0, Math.min(3, intOf("lyricFontWeight")));
        c.fontWeight.setValue(LyricConfig.FontWeight.values()[w]);
        c.lineSpacing.setValue(intOf("lyricLineSpacing") / 100f);
        c.springPhysics.setValue(bool("lyricSpring"));
        c.scaleEmphasis.setValue(bool("lyricScale"));
        c.glow.setValue(bool("lyricGlow"));
        c.dropShadow.setValue(bool("lyricShadow"));
        c.linearAnimForPlainLrc.setValue(bool("lyricLinearAnim"));
        c.edgeBlur.setValue(bool("lyricEdgeBlur"));
        LyricFontHost.current().warmupFromConfig();
    }

    // ---- fonts --------------------------------------------------------------

    /** The font source is stored under its own key rather than as a catalog row:
     *  it's picked from a dialog (bundled / system default / any installed
     *  family), not from a row widget. */
    public static final String FONT_KEY = "fontFamily";

    /** Desktop lyrics' own font source, stored the same way but resolved by the
     *  desktop-lyric renderer rather than through the process-wide selection.
     *  Empty means "follow the main font", which is the default. */
    public static final String DESKTOP_LYRIC_FONT_KEY = "desktopLyricFont";

    public String fontSelection() {
        if (store == null) return "";
        return store.getString(FONT_KEY, migratedFontSelection());
    }

    /** Set from the font picker dialog. */
    public void setFontSelection(String family) {
        String v = family != null ? family : "";
        if (store != null) store.putString(FONT_KEY, v);
        LyricFontHost fonts = LyricFontHost.current();
        fonts.setSelection(v);
        fonts.warmupFromConfig();
        fontFamilyChanged.set(fontFamilyChanged.peek() + 1);
    }

    /** The picker writes whichever font source it was opened for: empty key (or
     *  {@link #FONT_KEY}) is the app-wide selection, anything else a secondary one
     *  stored under its own key. */
    public void setFontSelectionFor(String key, String family) {
        if (key == null || key.isEmpty() || FONT_KEY.equals(key)) {
            setFontSelection(family);
            return;
        }
        if (store != null) store.putString(key, family != null ? family : "");
        fontFamilyChanged.set(fontFamilyChanged.peek() + 1);
        fireHooks(key, family != null ? family : "");
    }

    /** Reactive current value of one font source; see {@link #fontFamily()}. */
    public String fontFamilyFor(String key) {
        fontFamilyChanged.get();
        if (key == null || key.isEmpty() || FONT_KEY.equals(key)) return fontSelection();
        return store != null ? store.getString(key, "") : "";
    }

    /** Non-reactive read for host code (the desktop-lyric window). */
    public String fontSelectionOf(String key) {
        if (key == null || key.isEmpty() || FONT_KEY.equals(key)) return fontSelection();
        return store != null ? store.getString(key, "") : "";
    }

    /** Bumped on every font change so QML rows showing the current font
     *  re-evaluate (the value itself lives in the store, not in a Property). */
    public final Property<Integer> fontFamilyChanged = new Property<>(0);
    /** The font picker is a dialog rather than a row widget, so the "pickFont"
     *  action just raises this flag and the settings page binds its dialog to it. */
    public final Property<Boolean> fontPickerOpen = new Property<>(Boolean.FALSE);
    /** Which font source {@link #fontPickerOpen} is currently editing: empty for
     *  the app-wide font, {@link #DESKTOP_LYRIC_FONT_KEY} for desktop lyrics. */
    public final Property<String> fontPickerTarget = new Property<>("");
    /** Key of the COLOR row whose picker dialog is open, empty when none is. One
     *  dialog serves every colour row, the same way one dialog serves both fonts. */
    public final Property<String> colorPickerKey = new Property<>("");

    /** Reactive current-font readout for the picker dialog and the 外观 row. */
    public String fontFamily() {
        fontFamilyChanged.get();
        return fontSelection();
    }

    /** The font row's action and live text: core-owned (the selection lives in
     *  the store, not in a catalog row), so neither host has to wire them. A host
     *  may still override either by registering the same id first. */
    private void registerFontProviders() {
        infos.putIfAbsent("fontName", () -> {
            String sel = fontFamily();
            if (sel.isEmpty()) return I18n.tr("settings.font.current",
                    I18n.tr("font.picker.bundled"));
            if (LyricFontHost.SYSTEM.equals(sel)) return I18n.tr("settings.font.current",
                    I18n.tr("font.picker.system"));
            return I18n.tr("settings.font.current", sel);
        });
        actions.putIfAbsent("pickFont", () -> {
            fontPickerTarget.set("");
            fontPickerOpen.set(Boolean.TRUE);
        });
        infos.putIfAbsent("desktopLyricFontName", () -> {
            String sel = fontFamilyFor(DESKTOP_LYRIC_FONT_KEY);
            if (sel.isEmpty()) return I18n.tr("font.picker.followMain");
            if (LyricFontHost.BUNDLED.equals(sel)) return I18n.tr("font.picker.bundled");
            if (LyricFontHost.SYSTEM.equals(sel)) return I18n.tr("font.picker.system");
            return sel;
        });
        actions.putIfAbsent("pickDesktopLyricFont", () -> {
            fontPickerTarget.set(DESKTOP_LYRIC_FONT_KEY);
            fontPickerOpen.set(Boolean.TRUE);
        });
    }

    /** Open the shared colour dialog for a COLOR row. */
    public void openColorPicker(String key) {
        SettingSpec spec = specsByKey.get(key);
        if (spec == null || !SettingSpec.COLOR.equals(spec.type)) return;
        colorPickerKey.set(key);
    }

    /** One-time key moves, run before anything is read: the store keeps whatever
     *  type it was first written with, so a setting that changed shape needs a new
     *  key seeded from the old one. */
    private void migrateLegacyKeys() {
        // "lyricBgStatic" (bool) -> "lyricBgMode" (0 dynamic / 1 static).
        if (!store.has(SettingsCatalog.BG_MODE_KEY) && store.getBool("lyricBgStatic", false)) {
            store.putInt(SettingsCatalog.BG_MODE_KEY, 1);
        }
    }

    /** Fold in the two settings the single font selection replaced. */
    private String migratedFontSelection() {
        String legacyFamily = store.getString("lyricFontFamily", "");
        if (!legacyFamily.isEmpty()) return legacyFamily;
        return store.getBool("useSystemFont", false) ? LyricFontHost.SYSTEM : "";
    }

    /** Re-read the installed font families. Hosts that index font files
     *  asynchronously (Android has to parse every file to learn its family name)
     *  call this when that finishes, so the picker gains them without a restart.
     *  Must run on the thread that owns the QML scene. */
    public void refreshFontFamilies() {
        availableFontFamilies.set(sortedFontFamilies());
    }

    private static List<String> sortedFontFamilies() {
        String[] names = LyricFontHost.current().listFamilies();
        java.util.Arrays.sort(names, String.CASE_INSENSITIVE_ORDER);
        return java.util.Arrays.asList(names);
    }
}
