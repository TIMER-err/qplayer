package dev.t1m3.qplayer.i18n;

import org.junit.After;
import org.junit.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.Properties;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class I18nTest {

    @After
    public void restoreDefaultLanguage() {
        I18n.instance().setLanguage(I18n.FALLBACK);
    }

    @Test
    public void switchesLanguageAndFormatsArguments() {
        I18n i18n = I18n.instance();
        String fallbackTitle = i18n.t("settings.title");

        i18n.setLanguage("en_US");
        assertEquals("en_US", i18n.language());
        assertTrue(!fallbackTitle.equals(i18n.t("settings.title")));
        assertTrue(I18n.tr("toast.plugin.installed", "sentinel").contains("sentinel"));
        i18n.setLanguage("kl_KL");
        assertEquals("en_US", i18n.language());
    }

    @Test
    public void missingKeyShowsTheKeyRatherThanNothing() {
        assertEquals("nope.not.a.key", I18n.tr("nope.not.a.key"));
    }

    @Test
    public void systemLocaleSelectsASupportedLanguageAndHonorsChineseScript() {
        assertEquals("zh_TW", I18n.systemLanguage(Locale.forLanguageTag("zh-Hant")));
        assertEquals("zh_TW", I18n.systemLanguage(Locale.forLanguageTag("zh-HK")));
        assertEquals("zh_CN", I18n.systemLanguage(Locale.forLanguageTag("zh-Hans-HK")));
        assertEquals("ja_JP", I18n.systemLanguage(Locale.JAPAN));
        assertEquals("es_ES", I18n.systemLanguage(Locale.forLanguageTag("es-MX")));
        assertEquals("en_US", I18n.systemLanguage(Locale.KOREA));
    }

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\d+}");

    /** A catalog must translate every app key and retain its formatting arguments. */
    @Test
    public void everyLanguageDefinesTheSameKeysAndPlaceholders() throws Exception {
        Properties base = catalog("zh_CN");
        for (String tag : List.of("en_US", "zh_TW", "ja_JP", "es_ES")) {
            Properties translated = catalog(tag);
            assertEquals(tag, new TreeSet<>(base.stringPropertyNames()), new TreeSet<>(translated.stringPropertyNames()));
            for (String key : base.stringPropertyNames()) {
                String value = translated.getProperty(key);
                assertTrue(tag + " has a blank string: " + key, !value.isBlank());
                assertEquals(tag + ": " + key, placeholders(base.getProperty(key)), placeholders(value));
            }
        }
    }

    private static TreeSet<String> placeholders(String value) {
        TreeSet<String> found = new TreeSet<>();
        PLACEHOLDER.matcher(value).results().forEach(match -> found.add(match.group()));
        return found;
    }

    private static Properties catalog(String tag) throws Exception {
        Properties properties = new Properties();
        try (InputStream input = I18n.class.getResourceAsStream("/lang/" + tag + ".properties");
             Reader reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties;
    }
}
