package dev.t1m3.qplayer.lyric.skia;

import dev.t1m3.qplayer.lyric.LyricFontHost;

/**
 * The core's font seam backed by this renderer's Skia font tables: the selection
 * and warmup go to {@link Fonts}, imported files to {@link ImportedFonts}.
 *
 * <p>A host installs it once at startup, after {@link Fonts#init} and before
 * settings load, with {@code LyricFontHost.install(new SkiaLyricFontHost())}. The
 * constructor registers the imported-font index with {@link Fonts}, so imported
 * families resolve like installed ones.
 */
public final class SkiaLyricFontHost implements LyricFontHost {

    public SkiaLyricFontHost() {
        Fonts.addFileIndex(ImportedFonts.instance());
    }

    @Override
    public void setSelection(String selection) {
        Fonts.setSelection(selection);
    }

    @Override
    public void warmupFromConfig() {
        Fonts.warmupFromConfig();
    }

    @Override
    public void reloadFileIndex() {
        Fonts.reloadFileIndex();
    }

    @Override
    public String importFont(byte[] bytes, String filename) {
        return ImportedFonts.instance().importFont(bytes, filename);
    }

    @Override
    public String[] listFamilies() {
        return Fonts.listFamilies();
    }
}
