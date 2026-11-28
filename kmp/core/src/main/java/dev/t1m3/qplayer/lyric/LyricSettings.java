package dev.t1m3.qplayer.lyric;

/** The host settings the lyric page reads. {@code SettingsCore} implements it. */
public interface LyricSettings {
    /** Status-bar inset in logical px reserved above the lyric column (0 on desktop). */
    float topInset();
    /** Static cached backdrop instead of the animated fluid (battery saver). */
    boolean lyricBgStatic();
    /** Fluid renderer selected in settings; see SettingsCatalog.BG_STYLE_* values. */
    int lyricBgStyle();
    /** Percent, 100 = unmodified, 0 = greyscale; see SettingsCatalog.BG_SATURATION_KEY. */
    default int lyricBgSaturation() { return 100; }
    default boolean temperaWholeLine() { return false; }
    default int temperaGlyphSettleStretch() { return 50; }
    default boolean temperaImages() { return false; }
    default int lyricFontSize() { return 28; }
    default boolean resolvedDarkValue() { return true; }
    /** Wide-window layout: no cover, lyrics across the whole page, transport and
     *  progress along the bottom. Desktop-only, so false on hosts without the row. */
    default boolean lyricFullWidth() { return false; }
}
