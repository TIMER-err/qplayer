package dev.t1m3.qplayer.settings;

import dev.t1m3.qplayer.audio.AudioBackend;
import dev.t1m3.qplayer.bridge.PlayerController;
import dev.t1m3.qplayer.netease.NeteaseClient;
import dev.t1m3.qplayer.store.AppDirs;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class AudioDspSettingsTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void androidPlaybackCatalogContainsDspAndSpeedRows() {
        Set<String> androidKeys = keysFor(SettingsCatalog.ANDROID);
        Set<String> desktopKeys = keysFor(SettingsCatalog.DESKTOP);

        assertTrue(androidKeys.contains(SettingsCatalog.FADE_DURATION_MS_KEY));
        assertTrue(desktopKeys.contains(SettingsCatalog.FADE_DURATION_MS_KEY));

        assertTrue(androidKeys.contains(SettingsCatalog.PLAYBACK_SPEED_KEY));
        assertTrue(androidKeys.contains(SettingsCatalog.EQ_PRESET_KEY));
        assertTrue(androidKeys.contains(SettingsCatalog.LOUDNESS_NORMALIZATION_KEY));
        assertTrue(androidKeys.contains(SettingsCatalog.LOUDNESS_GAIN_DB_KEY));

        assertFalse(desktopKeys.contains(SettingsCatalog.PLAYBACK_SPEED_KEY));
        assertFalse(desktopKeys.contains(SettingsCatalog.EQ_PRESET_KEY));
        assertFalse(desktopKeys.contains(SettingsCatalog.LOUDNESS_NORMALIZATION_KEY));
        assertFalse(desktopKeys.contains(SettingsCatalog.LOUDNESS_GAIN_DB_KEY));
    }

    @Test
    public void settingsCoreWiresSpeedEqualizerLoudnessAndFadeDurationToController() throws Exception {
        String oldBase = AppDirs.base();
        String oldCacheBase = AppDirs.cacheBase();
        PlayerController controller = null;
        try {
            Path base = temporaryFolder.newFolder("audio-dsp-settings").toPath();
            AppDirs.setBase(base.toString());
            AppDirs.setCacheBase(base.resolve("cache").toString());

            RecordingAudioBackend backend = new RecordingAudioBackend();
            controller = new PlayerController(backend, track -> { }, NeteaseClient.INSTANCE);

            SettingsCore settings = new SettingsCore();
            settings.attach(controller);
            settings.load(new MemoryStore(), SettingsCatalog.ANDROID);

            assertEquals(1.0f, backend.speed, 0.0001f);
            assertEquals(0, backend.eqPreset);
            assertEquals(0, backend.loudnessGainMb);
            assertEquals(600L, controller.fadeDurationMs());

            float[] expectedSpeeds = {0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f};
            for (int i = 0; i < expectedSpeeds.length; i++) {
                settings.setValue(SettingsCatalog.PLAYBACK_SPEED_KEY, i);
                assertEquals(expectedSpeeds[i], backend.speed, 0.0001f);
                assertEquals(expectedSpeeds[i], controller.playbackSpeed(), 0.0001f);
            }

            for (int preset = 0; preset <= SettingsCatalog.EQ_PRESET_BASS_BOOST; preset++) {
                settings.setValue(SettingsCatalog.EQ_PRESET_KEY, preset);
                assertEquals(preset, backend.eqPreset);
            }

            settings.setValue(SettingsCatalog.LOUDNESS_GAIN_DB_KEY, 8);
            assertEquals("disabled toggle must keep LoudnessEnhancer gain at 0", 0, backend.loudnessGainMb);

            settings.setValue(SettingsCatalog.LOUDNESS_NORMALIZATION_KEY, true);
            assertEquals(800, backend.loudnessGainMb);

            settings.setValue(SettingsCatalog.LOUDNESS_GAIN_DB_KEY, 11);
            assertEquals(1100, backend.loudnessGainMb);

            settings.setValue(SettingsCatalog.LOUDNESS_NORMALIZATION_KEY, false);
            assertEquals(0, backend.loudnessGainMb);

            int[] expectedFades = {150, 300, 600, 1000};
            for (int i = 0; i < expectedFades.length; i++) {
                settings.setValue(SettingsCatalog.FADE_DURATION_MS_KEY, i);
                assertEquals(expectedFades[i], controller.fadeDurationMs());
            }
        } finally {
            if (controller != null) {
                controller.shutdownAsync().get(10, TimeUnit.SECONDS);
            }
            AppDirs.setBase(oldBase);
            AppDirs.setCacheBase(oldCacheBase);
        }
    }

    @Test
    public void allLocaleBundlesContainPlaybackDspKeys() throws IOException {
        List<String> keys = List.of(
                "settings.group.audioEffects",
                "settings.fadeDuration.title",
                "settings.fadeDuration.desc",
                "settings.fadeDuration.150",
                "settings.fadeDuration.300",
                "settings.fadeDuration.600",
                "settings.fadeDuration.1000",
                "settings.playbackSpeed.title",
                "settings.playbackSpeed.desc",
                "settings.playbackSpeed.0_5x",
                "settings.playbackSpeed.0_75x",
                "settings.playbackSpeed.1_0x",
                "settings.playbackSpeed.1_25x",
                "settings.playbackSpeed.1_5x",
                "settings.playbackSpeed.2_0x",
                "settings.equalizerPreset.title",
                "settings.equalizerPreset.desc",
                "settings.equalizerPreset.off",
                "settings.equalizerPreset.pop",
                "settings.equalizerPreset.rock",
                "settings.equalizerPreset.jazz",
                "settings.equalizerPreset.classical",
                "settings.equalizerPreset.vocal",
                "settings.equalizerPreset.bassBoost",
                "settings.loudnessNormalization.title",
                "settings.loudnessNormalization.desc",
                "settings.loudnessGainDb.title",
                "settings.loudnessGainDb.desc"
        );
        for (String lang : List.of("zh_CN", "en_US", "zh_TW", "ja_JP", "es_ES")) {
            Properties props = loadLang(lang);
            for (String key : keys) {
                String value = props.getProperty(key);
                assertNotNull("Missing key " + key + " in " + lang, value);
                assertFalse("Blank key " + key + " in " + lang, value.trim().isEmpty());
            }
        }
    }

    private static Properties loadLang(String lang) throws IOException {
        Properties props = new Properties();
        String path = "/lang/" + lang + ".properties";
        try (InputStream stream = AudioDspSettingsTest.class.getResourceAsStream(path)) {
            assertNotNull("Missing resource " + path, stream);
            props.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
        return props;
    }

    private static Set<String> keysFor(String platform) {
        Set<String> keys = new HashSet<>();
        for (SettingSpec spec : SettingsCatalog.specs()) {
            if (spec.appliesTo(platform)) {
                keys.add(spec.key);
            }
        }
        return keys;
    }

    private static final class RecordingAudioBackend implements AudioBackend {
        float speed = -1f;
        int eqPreset = -1;
        int loudnessGainMb = -1;

        @Override public void play(String source, long startMs) { }
        @Override public void pause() { }
        @Override public void resume() { }
        @Override public boolean isPlaying() { return false; }
        @Override public void seek(long ms) { }
        @Override public long position() { return 0L; }
        @Override public long duration() { return 0L; }
        @Override public void setVolume(float volume) { }
        @Override public void setOnComplete(Runnable callback) { }
        @Override public void release() { }

        @Override
        public void setPlaybackSpeed(float speed) {
            this.speed = speed;
        }

        @Override
        public void setEqualizerPreset(int presetIndex) {
            this.eqPreset = presetIndex;
        }

        @Override
        public void setLoudnessGainMb(int gainMb) {
            this.loudnessGainMb = gainMb;
        }
    }

    private static final class MemoryStore implements SettingsStore {
        private final Map<String, Object> values = new HashMap<>();

        @Override public boolean getBool(String key, boolean def) {
            Object v = values.get(key);
            return v instanceof Boolean ? (Boolean) v : def;
        }

        @Override public int getInt(String key, int def) {
            Object v = values.get(key);
            return v instanceof Number ? ((Number) v).intValue() : def;
        }

        @Override public String getString(String key, String def) {
            Object v = values.get(key);
            return v instanceof String ? (String) v : def;
        }

        @Override public boolean has(String key) {
            return values.containsKey(key);
        }

        @Override public void putBool(String key, boolean value) {
            values.put(key, value);
        }

        @Override public void putInt(String key, int value) {
            values.put(key, value);
        }

        @Override public void putString(String key, String value) {
            values.put(key, value);
        }

        @Override public void putBatch(Map<String, Object> batch) {
            values.putAll(batch);
        }
    }
}
