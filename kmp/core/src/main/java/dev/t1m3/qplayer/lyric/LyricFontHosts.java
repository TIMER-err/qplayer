package dev.t1m3.qplayer.lyric;

/** Holder behind {@link LyricFontHost#install} / {@link LyricFontHost#current}. */
final class LyricFontHosts {

    private static final LyricFontHost NONE = new LyricFontHost() {
        @Override public void setSelection(String selection) { }
        @Override public void warmupFromConfig() { }
        @Override public void reloadFileIndex() { }
        @Override public String importFont(byte[] bytes, String filename) { return null; }
        @Override public String[] listFamilies() { return new String[0]; }
    };

    private static volatile LyricFontHost host = NONE;

    private LyricFontHosts() {}

    static void install(LyricFontHost replacement) {
        if (replacement == null) throw new IllegalArgumentException("host");
        host = replacement;
    }

    static LyricFontHost current() {
        return host;
    }
}
