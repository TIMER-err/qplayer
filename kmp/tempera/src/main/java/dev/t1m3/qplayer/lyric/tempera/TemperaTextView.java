package dev.t1m3.qplayer.lyric.tempera;

import dev.t1m3.qplayer.lyric.tempera.TemperaGraphics.Text;
import dev.t1m3.qplayer.lyric.tempera.TemperaMeasure.TextKey;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * 字形视图，1:1 移植自 folia-major {@code tempera/temperaTextView.ts}。
 *
 * <p>每个字素一个视图，外加一份偏移的「重影」拷贝，读起来像印刷套印没对准。
 *
 * <p>重影<b>位于反色层内部</b>，而不是它下面。放到下面，重影就成了滤镜采样的背景的一部分：
 * 每个字随后会相对自己的影子翻转颜色，沿笔画裂成硬块。放在层内，滤镜把重影与字一样上色，
 * 于是那份偏移拷贝读起来像是第二块印版，而不是污染了判定。也从不画什么在字后面强调它——
 * 与作品之间的反色本身就是强调。
 */
public final class TemperaTextView {
    private static final float SHADOW_OFFSET_X = 0.06f;
    private static final float SHADOW_OFFSET_Y = 0.08f;
    /** 重影由滤镜上色，所以只有不透明度归它自己。 */
    private static final float SHADOW_ALPHA = 0.34f;

    /** 一个字素的全部绘制常量；运行时只读，不再回看排版。 */
    public static final class View {
        public String charText;
        public int fontWeight;
        public float fontSize;
        /** display 的填充色：关键字色或 palette.ink。 */
        public String displayColor;
        /** 残影的填充色：关键字色或 palette.tone4。 */
        public String echoColor;
        public String shadowColor;
        /** 关键字字形在反色层之上、永不参与反色，于是主题的色相得以保留。 */
        public boolean keyword;
        public float baseX;
        public float baseY;
        public float shadowDX;
        public float shadowDY;
        /** 逐帧求解的输入。 */
        public final TemperaMotion.Input motion = new TemperaMotion.Input();
        private final TemperaMotion.Frame frame = new TemperaMotion.Frame();
        private Text line;
        private float width;
        private float baseline;
        private int displayArgb;
        private int echoArgb;
        private int shadowArgb;
        private long generation = -1;
    }

    /**
     * 从排版结果构建视图。{@code shadowEnabled} 与 {@code echoCount} 对应
     * {@code tuning.showDecor} 与静态模式。
     */
    public static List<View> build(List<TemperaLayout.GlyphPlacement> placements,
                                   TemperaPalette.Palette palette,
                                   int fontWeight,
                                   boolean shadowEnabled,
                                   int echoCount) {
        List<View> views = new ArrayList<>();
        for (TemperaLayout.GlyphPlacement placement : placements) {
            if (placement.charText == null || placement.charText.trim().isEmpty()) continue;
            View view = new View();
            view.charText = placement.charText;
            view.fontWeight = fontWeight;
            view.fontSize = placement.fontSize;
            view.displayColor = placement.color != null ? placement.color : palette.ink;
            view.echoColor = placement.color != null ? placement.color : palette.tone4;
            view.shadowColor = palette.ink;
            view.displayArgb = TemperaColor.withAlpha(view.displayColor, 1f);
            view.echoArgb = TemperaColor.withAlpha(view.echoColor, 1f);
            view.shadowArgb = TemperaColor.withAlpha(view.shadowColor, 1f);
            view.keyword = placement.color != null;
            view.baseX = placement.x;
            view.baseY = placement.y;
            view.shadowDX = placement.fontSize * SHADOW_OFFSET_X;
            view.shadowDY = placement.fontSize * SHADOW_OFFSET_Y;
            view.motion.startTime = placement.startTime;
            view.motion.settleTime = placement.settleTime;
            view.motion.endTime = placement.endTime;
            view.motion.enterX = placement.enterX;
            view.motion.enterY = placement.enterY;
            view.motion.enterRotation = placement.enterRotation;
            view.motion.enterScale = placement.enterScale;
            view.motion.rotation = placement.rotation;
            view.motion.enterStyle = placement.enterStyle;
            view.motion.releaseTime = placement.releaseTime;
            view.motion.trackingX = placement.trackingX;
            view.motion.trackingY = placement.trackingY;
            views.add(view);
        }
        return views;
    }

    /** Shaped lines own their glyph runs independently of the measuring font cache. */
    private static final int LINE_CACHE_LIMIT = 8192;
    private final LinkedHashMap<TextKey, Text> lines = new LinkedHashMap<>(64, 0.75f, true);
    private long generation;

    private Text lineFor(TemperaGraphics canvas, int weight, float size, String text) {
        TextKey key = new TextKey(weight, size, text);
        Text cached = lines.get(key);
        if (cached != null) return cached;
        Text line = canvas.shape(weight, size, text);
        if (line == null) return null;
        if (lines.size() >= LINE_CACHE_LIMIT) {
            Iterator<Text> oldest = lines.values().iterator();
            Text evicted = oldest.next();
            oldest.remove();
            evicted.close();
            generation++;
        }
        lines.put(key, line);
        return line;
    }

    void dispose() {
        generation++;
        lines.values().forEach(Text::close);
        lines.clear();
    }

    /** 画一个字素（含影子的调用方自行传偏移）。反色由宿主画布层控制。 */
    private void drawGlyph(TemperaGraphics canvas, View view, float x, float y,
                           float rotation, float scaleX, float scaleY, float alpha, int color) {
        if (alpha <= 0.002f) return;
        if (view.generation != generation) {
            view.line = lineFor(canvas, view.fontWeight, view.fontSize, view.charText);
            if (view.line == null) return;
            view.width = view.line.width();
            view.baseline = view.line.centeredBaseline();
            view.generation = generation;
        }
        int save = canvas.save();
        canvas.translate(x, y);
        if (rotation != 0f) canvas.rotate((float) Math.toDegrees(rotation));
        if (scaleX != 1f || scaleY != 1f) canvas.scale(scaleX, scaleY);
        canvas.drawText(view.line, -view.width / 2f, view.baseline, color, alpha);
        canvas.restoreToCount(save);
    }

    /**
     * Shadows and echoes go behind every ordinary glyph. Inversion is applied once
     * to the composed layer, so an opaque letter never inverts its own shadow.
     * Keywords retain their theme colors above this layer.
     */
    void paint(TemperaGraphics canvas, List<View> views, double time, float motionAmount,
               int echoCount, boolean shadowEnabled, boolean inversion) {
        for (int i = 0; i < views.size(); i++) {
            View view = views.get(i);
            TemperaMotion.resolve(view.motion, time, motionAmount, view.frame);
        }
        int layer = inversion ? canvas.saveInversion() : -1;
        try {
            if (shadowEnabled) {
                for (int i = 0; i < views.size(); i++) {
                    View view = views.get(i);
                    TemperaMotion.Frame frame = view.frame;
                    if (view.keyword || !frame.visible) continue;
                    drawGlyph(canvas, view, view.baseX + frame.x + view.shadowDX,
                            view.baseY + frame.y + view.shadowDY,
                            frame.rotation, frame.scaleX, frame.scaleY,
                            frame.alpha * SHADOW_ALPHA,
                            inversion ? 0xFFFFFFFF : view.shadowArgb);
                }
            }
            if (echoCount > 0) {
                for (int i = 0; i < views.size(); i++) {
                    View view = views.get(i);
                    TemperaMotion.Frame frame = view.frame;
                    if (view.keyword || !frame.visible || frame.echoAlpha <= 0.004f) continue;
                    for (int index = 0; index < echoCount; index++) {
                        float depth = 1f + index * 0.85f;
                        drawGlyph(canvas, view,
                                view.baseX + frame.echoX * depth,
                                view.baseY + frame.echoY * depth,
                                frame.rotation, frame.scaleX, frame.scaleY,
                                frame.echoAlpha / (index + 1.4f),
                                inversion ? 0xFFFFFFFF : view.echoArgb);
                    }
                }
            }
            // All decorations are already present; opaque bodies cover their overlaps.
            for (int i = 0; i < views.size(); i++) {
                View view = views.get(i);
                TemperaMotion.Frame frame = view.frame;
                if (view.keyword || !frame.visible) continue;
                drawGlyph(canvas, view, view.baseX + frame.x, view.baseY + frame.y,
                        frame.rotation, frame.scaleX, frame.scaleY,
                        frame.alpha, inversion ? 0xFFFFFFFF : view.displayArgb);
            }
        } finally {
            if (layer >= 0) canvas.restoreToCount(layer);
        }
        for (int i = 0; i < views.size(); i++) {
            View view = views.get(i);
            TemperaMotion.Frame frame = view.frame;
            if (!view.keyword || !frame.visible) continue;
            drawGlyph(canvas, view, view.baseX + frame.x, view.baseY + frame.y,
                    frame.rotation, frame.scaleX, frame.scaleY,
                    frame.alpha, view.displayArgb);
        }
    }

    /*
     * 静态装饰（fragments / watermark）没有时间线：它们由镜头自己的入/退场不透明度接管，
     * 所以播放永远不碰这些节点。下面两个方法在构建场景时一次性记录，绘制时按镜头的
     * 容器变换一起走。
     */

    /** 背景装饰词：刻意放在反色文字层<b>之下</b>，于是歌词横穿它的笔画时翻色。 */
    void drawWatermark(TemperaGraphics canvas, TemperaTypes.DecorWatermark watermark,
                       TemperaPalette.Palette palette, int fontWeight,
                       float baseFontSize, float width, float height) {
        if (watermark == null || watermark.text == null || watermark.text.trim().isEmpty()) return;
        float size = Math.max(48f, baseFontSize * watermark.scale);
        Text line = lineFor(canvas, fontWeight, size, watermark.text);
        if (line == null) return;
        int save = canvas.save();
        canvas.translate(watermark.x * width, watermark.y * height);
        if (watermark.rotation != 0f) canvas.rotate((float) Math.toDegrees(watermark.rotation));
        canvas.drawText(line, -line.width() / 2f, line.centeredBaseline(),
                TemperaColor.withAlpha(palette.tone4, 1f), 0.16f);
        canvas.restoreToCount(save);
    }

    /** 停在稀疏构图边角上的孤立字形，不携带时间线；属于反色层，故与普通字形同样混合。 */
    void drawFragment(TemperaGraphics canvas, TemperaTypes.DecorFragment fragment,
                      TemperaPalette.Palette palette, int fontWeight,
                      float baseFontSize, float width, float height, boolean inversion) {
        if (fragment == null || fragment.charText == null || fragment.charText.trim().isEmpty()) return;
        float size = Math.max(12f, baseFontSize * fragment.scale);
        Text line = lineFor(canvas, fontWeight, size, fragment.charText);
        if (line == null) return;
        int invert = inversion ? canvas.saveInversion() : -1;
        int save = canvas.save();
        canvas.translate(fragment.x * width, fragment.y * height);
        if (fragment.rotation != 0f) canvas.rotate((float) Math.toDegrees(fragment.rotation));
        canvas.drawText(line, -line.width() / 2f, line.centeredBaseline(),
                inversion ? 0xFFFFFFFF : TemperaColor.withAlpha(palette.ink, 1f), 0.42f);
        canvas.restoreToCount(save);
        if (invert >= 0) canvas.restoreToCount(invert);
    }

    /**
     * 一行会自己缩到 {@code maxWidth} 以内的居中文本，用于待机/前奏的曲名。
     *
     * <p>返回真正使用的字号，方便调用方按同一比例摆放副标题。行太长就按比例缩小（而不是
     * 截断），这样中英混排的长曲名不会溢出画面。
     */
    float drawFittedLine(TemperaGraphics canvas, String text, int fontWeight,
                         float fontSize, float maxWidth, String color, float alpha,
                         float centerX, float centerY, boolean difference) {
        if (text == null || text.trim().isEmpty()) return 0f;
        String trimmed = text.trim();
        Text line = lineFor(canvas, fontWeight, fontSize, trimmed);
        if (line == null) return 0f;
        float width = line.width();
        if (width > maxWidth && width > 1f) {
            fontSize = Math.max(14f, fontSize * (maxWidth / width));
            line = lineFor(canvas, fontWeight, fontSize, trimmed);
            if (line == null) return 0f;
        }
        int invert = difference ? canvas.saveInversion() : -1;
        int save = canvas.save();
        canvas.translate(centerX, centerY);
        canvas.drawText(line, -line.width() / 2f, line.centeredBaseline(),
                difference ? 0xFFFFFFFF : TemperaColor.withAlpha(color, 1f), alpha);
        canvas.restoreToCount(save);
        if (invert >= 0) canvas.restoreToCount(invert);
        return fontSize;
    }
}
