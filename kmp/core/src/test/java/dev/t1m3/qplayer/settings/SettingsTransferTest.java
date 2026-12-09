package dev.t1m3.qplayer.settings;

import dev.t1m3.qplayer.i18n.I18n;
import dev.t1m3.qplayer.lyric.LyricConfig;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class SettingsTransferTest {
    private final List<Runnable> restore = new ArrayList<>();

    @Before
    public void rememberSharedSettings() {
        LyricConfig config = LyricConfig.instance;
        remember(config.lyricFontSize);
        remember(config.fontWeight);
        remember(config.lineSpacing);
        remember(config.springPhysics);
        remember(config.scaleEmphasis);
        remember(config.glow);
        remember(config.dropShadow);
        remember(config.edgeBlur);
        remember(config.linearAnimForPlainLrc);
        String language = I18n.instance().language();
        restore.add(() -> I18n.instance().setLanguage(language));
    }

    private <T> void remember(LyricConfig.Val<T> property) {
        T value = property.getValue();
        restore.add(() -> property.setValue(value));
    }

    @After
    public void restoreSharedSettings() {
        restore.forEach(Runnable::run);
    }

    @Test
    public void movesMigratedPreferencesAcrossPlatformsWithoutLocalData() throws Exception {
        Store oldDesktop = new Store();
        oldDesktop.putBool("lyricBgStatic", true);
        oldDesktop.putBool("useSystemFont", true);
        oldDesktop.putString("musicFolder", "/music/local");
        oldDesktop.putString("cacheFolder", "/cache/local");
        oldDesktop.putString("loginToken", "credential");
        oldDesktop.putInt("maxCacheSizeMB", 900);
        oldDesktop.putInt("desktopLyricFontSize", 44);
        oldDesktop.putInt("volume", 23);
        byte[] encoded = SettingsTransfer.encode(SettingsTransfer.snapshot(load(oldDesktop, SettingsCatalog.DESKTOP)), new char[0]);
        assertFalse(new String(encoded, StandardCharsets.UTF_8).contains("/music/local"));

        Store android = new Store();
        android.putString("loginToken", "different account");
        android.putInt("maxCacheSizeMB", 725);
        SettingsCore restored = load(android, SettingsCatalog.ANDROID);
        restored.applyTransfer(read(encoded).unlock(new char[0]));
        assertEquals(1, restored.intOf(SettingsCatalog.BG_MODE_KEY));
        assertEquals("system", restored.fontSelection());
        assertEquals(Integer.valueOf(23), restored.appVolume.peek());
        assertEquals("different account", android.getString("loginToken", ""));
        assertEquals(725, android.getInt("maxCacheSizeMB", 0));
        assertFalse(android.has("desktopLyricFontSize"));
        assertFalse(android.has("cacheFolder"));
        assertFalse(android.has("lyricBgStatic"));
    }

    @Test
    public void renamesGaussianBlurSettingAndKeepsExistingPreferencesAndBackups() throws Exception {
        Store store = new Store();
        store.putInt("liquidGlassStyle", 1);
        SettingsCore migrated = load(store, SettingsCatalog.ANDROID);
        assertEquals(1, migrated.intOf(SettingsCatalog.LIQUID_GLASS_EFFECTS_STYLE_KEY));
        assertEquals(1, store.getInt(SettingsCatalog.LIQUID_GLASS_EFFECTS_STYLE_KEY, 0));

        Store interimStore = new Store();
        interimStore.putInt("gaussianBlurStyle", 1);
        SettingsCore interimMigrated = load(interimStore, SettingsCatalog.ANDROID);
        assertEquals(1, interimMigrated.intOf(SettingsCatalog.LIQUID_GLASS_EFFECTS_STYLE_KEY));

        SettingsCore restored = load(new Store(), SettingsCatalog.ANDROID);
        restored.applyTransfer(read(utf8(plain("{\"liquidGlassStyle\":1}"))).unlock(new char[0]));
        assertEquals(1, restored.intOf(SettingsCatalog.LIQUID_GLASS_EFFECTS_STYLE_KEY));
    }

    @Test
    public void rejectsUnrelatedUnsupportedAndHostileDocumentsWithoutChangingSettings() throws Exception {
        Store store = new Store();
        SettingsCore core = load(store, SettingsCatalog.ANDROID);
        List<byte[]> invalid = List.of(
                utf8("{\"format\":\"qplayer.playlist\",\"songs\":[]}"),
                utf8(plain("{\"volume\":21}").replace("\"version\":1", "\"version\":2")),
                utf8(plain("{\"volume\":21}").replace("\"volume\":21", "\"volume\":22")),
                utf8(plain("{\"volume\":21}") + "{}"),
                utf8(plain("{\"volume\":22}").replace("\"volume\":22", "\"volume\":21,\"volume\":22")),
                utf8(plain("{\"musicFolder\":\"/private\",\"volume\":21}")),
                utf8(plain("{\"accessToken\":\"secret\",\"volume\":21}")),
                utf8(plain("{\"overlayLyricEnabled\":true,\"volume\":21}")),
                utf8(plain("{\"desktopLyricFontSize\":2147483648,\"volume\":21}")),
                utf8(plain("{\"darkMode\":3,\"volume\":21}")),
                utf8(plain("{\"volume\":\"21\"}")),
                utf8(plain("{\"fontFamily\":\"/private/unsafe\",\"volume\":21}")),
                utf8(plain("{\"volume\":21}").replace("\"version\":1", "\"version\":1,\"iterations\":2147483647")),
                utf8(plain("{\"lyricOffsets\":{\"id\":999999},\"volume\":21}")),
                new byte[64 * 1024 + 1]);
        for (byte[] document : invalid) {
            assertThrows(SettingsTransfer.InvalidDocument.class, () -> core.applyTransfer(read(document).unlock(new char[0])));
        }
        assertEquals(Integer.valueOf(80), core.appVolume.peek());
        assertFalse(store.has("volume"));
    }

    @Test
    public void authenticatesCiphertextAndSupportsRetryWithCorrectPassword() throws Exception {
        Store store = new Store();
        SettingsCore core = load(store, SettingsCatalog.ANDROID);
        SettingsTransfer.Values values = read(utf8(plain("{\"volume\":33}"))).unlock(new char[0]);
        char[] password = "QPlayer café 音樂".toCharArray();
        byte[] encoded = SettingsTransfer.encode(values, password);
        SettingsTransfer.Document locked = read(encoded);
        assertThrows(SettingsTransfer.IncorrectPassword.class, () -> core.applyTransfer(locked.unlock("wrong".toCharArray())));
        String text = new String(encoded, StandardCharsets.UTF_8);
        String marker = "\"ciphertext\": \"";
        int index = text.indexOf(marker) + marker.length();
        String damaged = text.substring(0, index) + (text.charAt(index) == 'A' ? 'B' : 'A') + text.substring(index + 1);
        assertThrows(SettingsTransfer.IncorrectPassword.class, () -> core.applyTransfer(read(utf8(damaged)).unlock(password)));
        assertEquals(Integer.valueOf(80), core.appVolume.peek());
        core.applyTransfer(locked.unlock(password));
        assertEquals(33, store.getInt("volume", 0));
    }

    @Test
    public void persistsBeforePublishingAndOnlyNotifiesChangedPreferences() throws Exception {
        Store store = new Store();
        SettingsCore core = load(store, SettingsCatalog.ANDROID);
        SettingsTransfer.Values values = read(utf8(plain("{\"darkMode\":2,\"volume\":21}"))).unlock(new char[0]);
        List<Integer> observed = new ArrayList<>();
        core.onChange("darkMode", value -> observed.add(store.getInt("volume", 0)));
        core.onChange("overlayLyricEnabled", value -> fail("unrelated hook"));
        store.failBatch = true;
        assertThrows(IOException.class, () -> core.applyTransfer(values));
        assertFalse(core.resolvedDarkValue());
        assertEquals(Integer.valueOf(80), core.appVolume.peek());
        assertTrue(observed.isEmpty());
        store.failBatch = false;
        core.applyTransfer(values);
        core.applyTransfer(values);
        assertTrue(core.resolvedDarkValue());
        assertEquals(Integer.valueOf(21), core.appVolume.peek());
        assertEquals(List.of(21), observed);
    }

    private static String plain(String settings) throws Exception {
        String hash = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(utf8(settings)));
        return "{\"format\":\"qplayer.settings\",\"version\":1,\"encoding\":\"plain\",\"settings\":"
                + settings + ",\"sha256\":\"" + hash + "\"}";
    }

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static SettingsTransfer.Document read(byte[] bytes) throws Exception {
        return SettingsTransfer.read(new ByteArrayInputStream(bytes));
    }

    private static SettingsCore load(Store store, String platform) {
        SettingsCore core = new SettingsCore();
        core.load(store, platform);
        return core;
    }

    private static final class Store implements SettingsStore {
        private final Map<String, Object> values = new HashMap<>();
        private boolean failBatch;

        @Override public boolean getBool(String key, boolean def) { return (Boolean) values.getOrDefault(key, def); }
        @Override public int getInt(String key, int def) { return (Integer) values.getOrDefault(key, def); }
        @Override public String getString(String key, String def) { return (String) values.getOrDefault(key, def); }
        @Override public boolean has(String key) { return values.containsKey(key); }
        @Override public void putBool(String key, boolean value) { values.put(key, value); }
        @Override public void putInt(String key, int value) { values.put(key, value); }
        @Override public void putString(String key, String value) { values.put(key, value); }
        @Override public void putBatch(Map<String, Object> values) throws IOException {
            if (failBatch) throw new IOException("test write failure");
            this.values.putAll(values);
        }
    }
}
