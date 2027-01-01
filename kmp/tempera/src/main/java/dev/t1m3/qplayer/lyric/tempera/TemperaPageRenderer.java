package dev.t1m3.qplayer.lyric.tempera;

import dev.t1m3.qplayer.lyric.tempera.TemperaGraphics.Geometry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 「凝彩」全屏页的运行时，1:1 移植自 folia-major {@code tempera/createTemperaPixiRuntime.ts}
 * 的 {@code renderFrame}（去掉 Pixi 生命周期与外部贴图）。
 *
 * <p>它拥有段落场景缓存，并按<b>绝对播放时间</b>直接改写有界的场景视图——所以一次 seek 会画出
 * 与连续播放完全相同的帧。缓存按「当前段 ± 1」保留，并逐帧预构建相邻段落。
 *
 * <p>与 folia 的已知差异（其余逐字一致）：没有歌曲交接的两帧切歌动画（切歌直接清缓存重建）、
 * 没有 Pixi 的 GPU 后处理链（镜头畸变/颗粒/对比度/RGB 偏移需要采样背景的着色器）。暗角
 * （vignette）用一层径向渐变近似，这是后处理里唯一对「凝彩」观感贡献最大的一项。
 */
public final class TemperaPageRenderer {

    private TemperaTypes.Program program;
    private TemperaPalette.Theme theme;
    private TemperaTuning tuning = new TemperaTuning();
    private String[] coverColors = new String[0];
    private float lyricsFontScale = 1f;
    private boolean staticMode;

    private float width;
    private float height;
    private TemperaPalette.Palette palette;

    private final TreeMap<Integer, TemperaScene> sceneCache = new TreeMap<>();
    private int activeParagraphIndex = -1;
    /** 用户插图素材池（<数据目录>/tempera/images/）。 */
    private final TemperaImagePool imagePool;
    private long imageRevision;

    private final TemperaMeasure measure;
    private final TemperaTextView textViews = new TemperaTextView();
    private final TemperaIdle idle = new TemperaIdle(textViews);
    private final int[] vignetteColors = new int[3];
    private static final float[] VIGNETTE_STOPS = {0f, 0.52f, 1f};
    private final int[] blobColors = new int[2];
    private static final float[] BLOB_STOPS = {0f, 1f};
    private Geometry wipePath;
    private float wipeSpan;
    private float wipeLength;
    private float wipeNotch;

    TemperaPageRenderer(TemperaGraphics graphics) {
        measure = new TemperaMeasure(graphics);
        imagePool = new TemperaImagePool(graphics.imageDecoder());
    }
    /** 当前帧的绝对播放秒数；暗角等随时间缓动的后处理读它。 */
    private double frameTime;

    /** 换歌：seed/歌词程序变了，整首歌的场景都要重建。 */
    public void setProgram(TemperaTypes.Program program, TemperaPalette.Theme theme,
                           String[] coverColors) {
        if (this.program == program && this.theme == theme
                && java.util.Arrays.equals(this.coverColors, coverColors)) {
            return;
        }
        this.program = program;
        this.theme = theme;
        this.coverColors = coverColors == null ? new String[0] : coverColors;
        this.palette = theme == null ? null
                : TemperaPalette.resolve(theme, tuning.colorMode, this.coverColors);
        clearScenes();
    }

    public void setTuning(TemperaTuning tuning) {
        if (tuning == null || tuning == this.tuning) return;
        boolean rebuild = !java.util.Objects.equals(this.tuning.colorMode, tuning.colorMode)
                || this.tuning.textureResolution != tuning.textureResolution
                || this.tuning.glyphSettleStretch != tuning.glyphSettleStretch
                || this.tuning.showBlocks != tuning.showBlocks
                || this.tuning.showDecor != tuning.showDecor
                || this.tuning.textInversion != tuning.textInversion
                || this.tuning.enableTransitions != tuning.enableTransitions
                || this.tuning.wholeLineLyrics != tuning.wholeLineLyrics
                || this.tuning.layerImagesEnabled != tuning.layerImagesEnabled
                || this.tuning.layerImageFrequency != tuning.layerImageFrequency
                || this.tuning.layerImageDepth != tuning.layerImageDepth;
        this.tuning = tuning;
        if (theme != null) {
            this.palette = TemperaPalette.resolve(theme, tuning.colorMode, coverColors);
        }
        if (rebuild) clearScenes();
    }

    public void setLyricsFontScale(float scale) {
        if (scale > 0f && Math.abs(scale - lyricsFontScale) > 0.001f) {
            lyricsFontScale = scale;
            clearScenes();
        }
    }

    public void setStaticMode(boolean staticMode) {
        if (this.staticMode != staticMode) {
            this.staticMode = staticMode;
            clearScenes();
        }
    }

    /** 释放全部缓存的场景与原生绘制资源。 */
    public void dispose() {
        clearScenes();
        textViews.dispose();
        idle.dispose();
        imagePool.dispose();
        clearWipePath();
    }

    private void clearScenes() {
        for (TemperaScene scene : sceneCache.values()) {
            scene.dispose();
        }
        sceneCache.clear();
        activeParagraphIndex = -1;
    }


    private void pruneScenes(int index) {
        List<Integer> drop = new ArrayList<>();
        for (int key : sceneCache.keySet()) {
            if (Math.abs(key - index) > 1) drop.add(key);
        }
        for (int key : drop) {
            TemperaScene scene = sceneCache.remove(key);
            if (scene != null) {
                scene.dispose();
            }
        }
    }

    private TemperaScene ensureScene(int index) {
        if (program == null || index < 0 || index >= program.paragraphs.size()) return null;
        TemperaScene cached = sceneCache.get(index);
        if (cached != null) return cached;
        TemperaScene scene = TemperaScene.build(program.seed, program.paragraphs.get(index),
                palette, tuning, lyricsFontScale, staticMode, width, height, imagePool, measure, textViews);
        sceneCache.put(index, scene);
        return scene;
    }

    private float animationScale() {
        // qplayer 的主题没有 animationIntensity 三档，默认取中间的 1（与 folia 的 'normal' 一致）。
        return 1f;
    }

    /**
     * 画一帧。{@code time} 是相对本曲起点的绝对秒数；{@code w}/{@code h} 是逻辑像素尺寸，
     * {@code uiScale} 由画布尺寸换算。
     *
     * <p>纸色底<b>永远</b>先铺一层：没有歌词、还没唱到、已经唱完都还在画面里，绝不留黑屏。
     * 在那三段空档里再垫一层会缓慢流动的标题卡（见 {@link TemperaIdle}）；标题卡画在场景
     * <b>下面</b>，开场与第一镜交叉淡入淡出，结尾最后一镜淡出时又把它露出来。
     *
     * @param title  待机卡上的曲名
     * @param artist 待机卡上的歌手
     */
    void render(TemperaGraphics canvas, double time, float uiScale, float w, float h,
                       String title, String artist) {
        if (palette == null || w < 1f || h < 1f) return;
        frameTime = time;
        if (tuning.layerImagesEnabled) {
            long revision = imagePool.revision();
            if (revision != imageRevision) {
                imageRevision = revision;
                clearScenes();
            }
        }
        if (Math.abs(w - width) > 0.5f || Math.abs(h - height) > 0.5f) {
            width = w;
            height = h;
            clearScenes();
            clearWipePath();
        }

        int save = canvas.save();
        canvas.scale(uiScale, uiScale);
        // 满屏纸色底：构图自带纸色洗底，但关掉色块层或还没进场时也要有一层不透明底，
        // 否则会透出下面的宿主场景（甚至是一块黑板）。
        canvas.drawRect(0f, 0f, w, h, TemperaColor.withAlpha(palette.paper, 1f), 1f);
        if (tuning.fluidBackdrop) {
            drawFluidBackdrop(canvas, w, h, time);
        }

        boolean hasProgram = program != null && !program.paragraphs.isEmpty();
        if (!hasProgram) {
            idle.paint(canvas, palette, w, h, time, title, artist,
                    tuning.textInversion);
            canvas.restoreToCount(save);
            return;
        }

        TemperaTypes.Shot first = firstShot();
        TemperaTypes.Shot last = lastShot();
        float introAlpha = first == null ? 1f : TemperaMotionEasing.easeInOut(
                TemperaMotionEasing.clamp01((time - first.startTime) / shotHandoff(first)));
        float outroAlpha = last == null ? 1f : 1f - TemperaMotionEasing.easeInOut(
                TemperaMotionEasing.clamp01((time - last.endTime) / shotHandoff(last)));
        float bookendAlpha = introAlpha * outroAlpha;
        if (showIdleCard(time)) {
            float cardAlpha = 1f - bookendAlpha;
            // Sparse scenes do not cover the whole title card. Fade it in/out
            // smoothly at both ends so neither text nor scene pops abruptly.
            int cardSave = cardAlpha >= 0.999f ? canvas.save() : canvas.saveAlpha(0f, 0f, w, h, cardAlpha);
            idle.paint(canvas, palette, w, h, time, title, artist, tuning.textInversion);
            canvas.restoreToCount(cardSave);
        }

        int paragraphIndex = TemperaProgram.findTemperaParagraphIndexAtTime(program, time);
        if (paragraphIndex != activeParagraphIndex) {
            activeParagraphIndex = paragraphIndex;
            ensureScene(paragraphIndex);
            pruneScenes(paragraphIndex);
        } else {
            int next = paragraphIndex + 1;
            int previous = paragraphIndex - 1;
            if (next < program.paragraphs.size() && !sceneCache.containsKey(next)) {
                ensureScene(next);
            } else if (previous >= 0 && !sceneCache.containsKey(previous)) {
                ensureScene(previous);
            }
        }

        boolean transitionsEnabled = tuning.enableTransitions && !staticMode;
        TemperaTypes.Transition outgoing = program.paragraphs.get(paragraphIndex).transitionOut;
        boolean preRoll = transitionsEnabled && outgoing != null
                && !"block-wipe".equals(outgoing.kind) && time >= outgoing.startTime;
        if (preRoll && paragraphIndex + 1 < program.paragraphs.size()
                && !sceneCache.containsKey(paragraphIndex + 1)) {
            ensureScene(paragraphIndex + 1);
        }
        float motion = tuning.glyphMotion * animationScale();

        for (Map.Entry<Integer, TemperaScene> entry : sceneCache.entrySet()) {
            int index = entry.getKey();
            TemperaScene scene = entry.getValue();
            boolean isActive = index == paragraphIndex;
            boolean isIncoming = preRoll && index == paragraphIndex + 1;
            // The paragraph lookup returns index 0 even before the song's first
            // lyric. Keep its frozen opening pose off the animated title card,
            // then fade the whole scene in during the first shot's handoff (and
            // symmetrically out during the outro handoff).
            boolean visible = (isActive || isIncoming) && bookendAlpha > 0.001f;
            scene.visible = visible;
            // 到达的场景必须叠在它替换的那个之上；缓存的插入顺序说明不了段落顺序。
            scene.zIndex = index;
            if (!visible) {
                for (TemperaScene.ShotView shot : scene.shots) shot.visible = false;
                scene.activeShotIndex = -1;
                continue;
            }

            TemperaTypes.Transition previousTransition = index > 0
                    ? program.paragraphs.get(index - 1).transitionOut : null;
            double enterDuration = previousTransition != null
                    ? Math.max(0.35, Math.min(1,
                            previousTransition.endTime - previousTransition.startTime))
                    : 0;
            // 只有擦除仍在边界之后入场；其余在边界前就已经抵达，因为它们是穿过出场的窗口预滚的。
            boolean entering = transitionsEnabled && previousTransition != null
                    && "block-wipe".equals(previousTransition.kind)
                    && time >= scene.paragraph.startTime
                    && time <= scene.paragraph.startTime + enterDuration;
            TemperaTransitions.TemperaTransitionFrame transition;
            if (isIncoming && outgoing != null) {
                transition = TemperaTransitions.resolveTemperaEnterTransitionFrame(
                        outgoing.kind, time - outgoing.startTime,
                        Math.max(0.001, outgoing.endTime - outgoing.startTime), true, flowAngle(scene));
            } else if (entering && previousTransition != null) {
                transition = TemperaTransitions.resolveTemperaEnterTransitionFrame(
                        previousTransition.kind, time - scene.paragraph.startTime,
                        enterDuration, true, flowAngle(scene));
            } else {
                transition = TemperaTransitions.resolveTemperaExitTransitionFrame(
                        scene.paragraph, time, transitionsEnabled);
            }

            // 严格确定这个场景里唯一的活动镜头，避免场景内的残留。
            int activeShotIndex = 0;
            for (int i = scene.shots.size() - 1; i >= 0; i--) {
                if (time >= scene.shots.get(i).shot.startTime) {
                    activeShotIndex = i;
                    break;
                }
            }
            for (int i = 0; i < scene.shots.size(); i++) {
                TemperaScene.ShotView shot = scene.shots.get(i);
                // 离场的镜头在它的交接窗口里留在画面上，于是两幅构图恰好在一次推挤中重叠。
                boolean shotActive = i == activeShotIndex;
                boolean handingOff = i < activeShotIndex && resolveShotExit(shot, time) < 1f;
                shot.visible = shotActive || handingOff;
                // 字 / 水印 / 边角批注只属于当前正在唱的那个镜头；交接时退场镜头只让色块
                // 淡出，否则反色滤镜读到「上一句色块 + 这一句色块」的复合底色，字会算成中灰。
                shot.paintText = shotActive;
            }
            scene.updateShots(time, tuning, animationScale());
            scene.activeShotIndex = activeShotIndex;

            scene.scenePivotX = w / 2f;
            scene.scenePivotY = h / 2f;
            scene.sceneX = w / 2f + transition.x * w;
            scene.sceneY = h / 2f + transition.y * h;
            scene.sceneScale = transition.scale;
            scene.sceneRotation = transition.rotation;
            scene.sceneAlpha = transition.alpha * bookendAlpha;
            scene.paint(canvas, time, tuning, tuning.textInversion);

            if (transition.wipe > 0.001f && transition.wipe < 1.999f) {
                drawWipe(canvas, transition.wipe, transition.wipeAngle, w, h, palette.tone3);
            }
        }

        if (tuning.postProcessEnabled && tuning.postProcessVignette > 0.001f) {
            drawVignette(canvas, w, h, tuning.postProcessVignette);
        }
        canvas.restoreToCount(save);
    }


    /**
     * 现在该不该垫待机卡：开场第一镜进场之前，以及最后一镜退场之后。
     *
     * <p>两端都用第一/最后一镜自己的 handoff 时长（与 {@link TemperaScene} 同一公式），于是
     * 「卡还在」与「场景已经盖住画面」的交接正好落在镜头滑动／淡出的那段时间里，两头都不会
     * 出现空帧。
     */
    private boolean showIdleCard(double time) {
        TemperaTypes.Shot first = firstShot();
        if (first != null && time < first.startTime + shotHandoff(first)) return true;
        TemperaTypes.Shot last = lastShot();
        return last != null && time > last.endTime;
    }

    private TemperaTypes.Shot firstShot() {
        for (TemperaTypes.Paragraph paragraph : program.paragraphs) {
            if (paragraph.shots != null && !paragraph.shots.isEmpty()) {
                return paragraph.shots.get(0);
            }
        }
        return null;
    }

    private TemperaTypes.Shot lastShot() {
        for (int index = program.paragraphs.size() - 1; index >= 0; index -= 1) {
            TemperaTypes.Paragraph paragraph = program.paragraphs.get(index);
            if (paragraph.shots != null && !paragraph.shots.isEmpty()) {
                return paragraph.shots.get(paragraph.shots.size() - 1);
            }
        }
        return null;
    }

    /** 一个镜头的交接时长；与 {@link TemperaScene#updateShots} 用同一条公式。 */
    private static float shotHandoff(TemperaTypes.Shot shot) {
        return (float) TemperaMotionEasing.resolveShotPacedDuration(
                shot.endTime - shot.startTime, 0.3, 0.4, 1.1);
    }

    private float flowAngle(TemperaScene scene) {
        if (scene.paragraph.shots == null || scene.paragraph.shots.isEmpty()) return 0f;
        return scene.paragraph.shots.get(0).flowAngle;
    }

    private float resolveShotHandoff(TemperaScene.ShotView view) {
        return (float) TemperaMotionEasing.resolveShotPacedDuration(
                view.shot.endTime - view.shot.startTime, 0.3, 0.4, 1.1);
    }

    private float resolveShotExit(TemperaScene.ShotView view, double time) {
        return TemperaMotionEasing.clamp01(
                (float) ((time - view.shot.endTime) / resolveShotHandoff(view)));
    }

    /** 沿 {@code angle} 滑过一块满屏的块；{@code travel} 跑 0..2，1 时恰好完全覆盖。 */
    private void drawWipe(TemperaGraphics canvas, float travel, float angle, float w, float h, String color) {
        if (travel <= 0.001f || travel >= 1.999f) return;
        // 在一个按屏幕对角线放大的旋转局部系里绘制，于是任何角度都满幅。
        if (wipePath == null) {
            wipeSpan = (float) Math.hypot(w, h);
            wipeNotch = wipeSpan * 0.08f;
            wipeLength = wipeSpan + wipeNotch * 2f;
            float half = wipeSpan / 2f;
            wipePath = canvas.path(false);
            TemperaDraw.addPolygon(wipePath, new float[]{
                    0f, -half, wipeLength, -half, wipeLength + wipeNotch, 0f,
                    wipeLength, half, 0f, half, wipeNotch, 0f
            }, true);
            wipePath.finish();
        }
        float start = -wipeSpan / 2f - wipeNotch + (travel - 1f) * wipeLength;
        int save = canvas.save();
        canvas.translate(w / 2f, h / 2f);
        canvas.rotate((float) Math.toDegrees(angle));
        canvas.translate(start, 0f);
        canvas.drawPath(wipePath, TemperaColor.withAlpha(color, 1f), 1f, 0f, null);
        canvas.restoreToCount(save);
    }

    private void clearWipePath() {
        if (wipePath != null) wipePath.close();
        wipePath = null;
    }

    /** 暗角：中心透明、边缘压暗的一层径向渐变，是后处理里对观感贡献最大的一项。
     *  半径随时间做一次极缓的正弦呼吸（±3.5%），让画面像一直在「吸气」而不是钉死。 */
    private void drawVignette(TemperaGraphics canvas, float w, float h, float amount) {
        float strength = Math.min(1f, Math.max(0f, amount));
        float breath = 1f + 0.035f * (float) Math.sin(frameTime * 0.5);
        float radius = (float) Math.hypot(w, h) * 0.62f * breath;
        vignetteColors[2] = TemperaColor.withAlpha("#000000", strength);
        canvas.drawRadial(w, h, w / 2f, h / 2f, radius, vignetteColors, VIGNETTE_STOPS, 1f);
    }

    /**
     * 流体色斑底：三团大半径软渐变（取自构图的 blockA/B 与重音色），圆心沿互不同步的
     * 正弦慢漂。它替代了「一张死白纸 + 一堆格点」的观感——整张底始终在缓流，但 alpha 极
     * 低，绝不抢过构图与反色文字。绝对时间求值，所以 seek 与连续播放逐帧一致。
     */
    private void drawFluidBackdrop(TemperaGraphics canvas, float w, float h, double time) {
        if (palette == null) return;
        drawBlob(canvas, w, h, time, 0.013, 0.30, 0.34, palette.blockA, 0.22f, 0);
        drawBlob(canvas, w, h, time, 0.011, 0.72, 0.66, palette.blockB, 0.18f, 1);
        drawBlob(canvas, w, h, time, 0.009, 0.50, 0.50, palette.accent, 0.14f, 2);
    }

    /** 一团软色斑：圆心漂移 + 半径呼吸，从纯色渐隐到透明。 */
    private void drawBlob(TemperaGraphics canvas, float w, float h, double time,
                          double freq, double cx0, double cy0, String color,
                          float alpha, int phase) {
        double tau = time * Math.PI * 2.0 * freq;
        float cx = (float) (w * (cx0 + Math.sin(tau + phase) * 0.20));
        float cy = (float) (h * (cy0 + Math.cos(tau * 1.3 + phase * 1.7) * 0.18));
        float r = (float) (Math.max(w, h) * (0.44 + Math.sin(tau * 0.7 + phase) * 0.07));
        if (r < 1f) return;
        blobColors[0] = TemperaColor.withAlpha(color, 1f);
        canvas.drawRadial(w, h, cx, cy, r, blobColors, BLOB_STOPS, alpha);
    }
}
