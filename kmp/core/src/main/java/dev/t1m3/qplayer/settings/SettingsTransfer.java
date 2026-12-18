package dev.t1m3.qplayer.settings;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;

import javax.crypto.BadPaddingException;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Versioned backup for selected preferences, not a serialization of the backing store. */
public final class SettingsTransfer {
    private static final String FORMAT = "qplayer.settings";
    private static final int VERSION = 1;
    private static final String PLAIN = "plain";
    private static final String ENCRYPTED = "aes-256-gcm";
    // Version 1 fixes the KDF cost. An untrusted file cannot choose the iteration count.
    private static final int KDF_ITERATIONS = 600_000;
    private static final int SALT_BYTES = 16;
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BYTES = 16;
    private static final int MAX_BYTES = 64 * 1024;
    public static final int MAX_PASSWORD_LENGTH = 256;
    // Include only preferences known to be portable and safe to apply. In particular,
    // do not enable floating windows, cause permission requests, or move local data.
    private static final Set<String> ALLOWED = new HashSet<>(Arrays.asList(
            SettingsCatalog.LANGUAGE_KEY, "darkMode", SettingsCatalog.UI_SCALE_KEY,
            SettingsCatalog.PAGE_TRANSITION_KEY, "monet", "liquidGlassNavigation",
            SettingsCatalog.LIQUID_GLASS_EFFECTS_STYLE_KEY,
            "desktopInterfaceMode", "claudeLyricBg", "showLocalTab", SettingsCatalog.HOME_DAILY_FIRST_KEY, SettingsCatalog.HOME_PLAYLIST_LIMIT_KEY,
            SettingsCatalog.LIBRARY_LIST_VIEW_KEY, SettingsCatalog.LIBRARY_CARD_SIZE_KEY,
            "fade", "highQuality", SettingsCatalog.COVER_STYLE_KEY, "lyricProgressStyle",
            SettingsCatalog.BG_MODE_KEY, SettingsCatalog.BG_STYLE_KEY, SettingsCatalog.BG_SATURATION_KEY,
            "lyricFontSize", "lyricFontWeight", "lyricLineSpacing", "lyricSpring", "lyricScale",
            "lyricGlow", "lyricShadow", "lyricLinearAnim", "lyricEdgeBlur", "lyricFullWidth",
            "temperaWholeLine", "temperaGlyphSettleStretch", "temperaImages",
            SettingsCatalog.OVERLAY_LYRIC_FONT_SIZE_KEY, SettingsCatalog.OVERLAY_LYRIC_BG_OPACITY_KEY,
            SettingsCatalog.OVERLAY_LYRIC_LINE_SPACING_KEY, SettingsCatalog.OVERLAY_LYRIC_SUNG_COLOR_KEY,
            SettingsCatalog.OVERLAY_LYRIC_UNSUNG_COLOR_KEY, SettingsCatalog.OVERLAY_LYRIC_OUTLINE_KEY,
            SettingsCatalog.OVERLAY_LYRIC_OUTLINE_COLOR_KEY, "desktopLyricFontSize", "desktopLyricFontWeight",
            SettingsCatalog.DESKTOP_LYRIC_COLOR_SCHEME_KEY, SettingsCatalog.DESKTOP_LYRIC_SUNG_COLOR_KEY,
            SettingsCatalog.DESKTOP_LYRIC_UNSUNG_COLOR_KEY, "desktopLyricOutline", "desktopLyricShadow"));
    private static final Map<String, SettingSpec> SPECS = specs();

    private SettingsTransfer() {}

    private static Map<String, SettingSpec> specs() {
        Map<String, SettingSpec> specs = new LinkedHashMap<>();
        for (SettingSpec spec : SettingsCatalog.specs()) {
            if (ALLOWED.contains(spec.key)) specs.put(spec.key, spec);
        }
        return Collections.unmodifiableMap(specs);
    }

    /** Immutable, validated settings snapshot. Only this codec can construct one. */
    public static final class Values {
        private final Map<String, Object> values;

        private Values(Map<String, Object> values) {
            this.values = Collections.unmodifiableMap(values);
        }

        Map<String, Object> entries() {
            return values;
        }
    }

    /** Owner thread only. Snapshot effective settings, including values resolved by legacy migrations. */
    public static Values snapshot(SettingsCore core) {
        Map<String, Object> values = new TreeMap<>();
        for (String key : SPECS.keySet()) {
            if (core.has(key)) putValid(values, key, core.value(key));
        }
        putValid(values, SettingsCore.FONT_KEY, core.fontSelection());
        if (core.has("desktopLyricFontSize")) {
            putValid(values, SettingsCore.DESKTOP_LYRIC_FONT_KEY, core.fontSelectionOf(SettingsCore.DESKTOP_LYRIC_FONT_KEY));
        }
        putValid(values, SettingsCore.APP_VOLUME_KEY, core.appVolume.peek());
        return new Values(values);
    }

    private static void putValid(Map<String, Object> values, String key, Object value) {
        // A manually edited store may contain old or invalid values. Never export them.
        if (valid(key, value)) values.put(key, value);
    }

    public static byte[] encode(Values values, char[] password) throws IOException, GeneralSecurityException {
        StringWriter text = new StringWriter();
        try (JsonWriter out = new JsonWriter(text)) {
            out.setIndent("  ");
            out.beginObject();
            out.name("format").value(FORMAT);
            out.name("version").value(VERSION);
            if (password.length == 0) {
                out.name("encoding").value(PLAIN);
                out.name("settings");
                writeValues(out, values);
                out.name("sha256").value(base64(MessageDigest.getInstance("SHA-256").digest(payload(values))));
            } else {
                SecureRandom random = new SecureRandom();
                byte[] salt = new byte[SALT_BYTES];
                byte[] nonce = new byte[NONCE_BYTES];
                random.nextBytes(salt);
                random.nextBytes(nonce);
                byte[] ciphertext = cipher(Cipher.ENCRYPT_MODE, password, salt, nonce).doFinal(payload(values));
                out.name("encoding").value(ENCRYPTED);
                out.name("salt").value(base64(salt));
                out.name("nonce").value(base64(nonce));
                out.name("ciphertext").value(base64(ciphertext));
            }
            out.endObject();
        }
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Read and validate the document envelope off the owner thread; the caller closes the stream. */
    public static Document read(InputStream input) throws IOException, GeneralSecurityException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        for (int count; (count = input.read(buffer, 0, Math.min(buffer.length, MAX_BYTES - bytes.size() + 1))) != -1;) {
            if (bytes.size() + count > MAX_BYTES) throw new InvalidDocument();
            bytes.write(buffer, 0, count);
        }
        return readDocument(bytes.toByteArray());
    }

    private static Document readDocument(byte[] bytes) throws InvalidDocument, GeneralSecurityException {
        try (JsonReader in = reader(bytes)) {
            Map<String, Object> fields = new HashMap<>();
            in.beginObject();
            while (in.hasNext()) {
                String key = in.nextName();
                if (fields.containsKey(key)) throw new InvalidDocument();
                Object value;
                switch (key) {
                    case "format", "encoding", "sha256", "salt", "nonce", "ciphertext" -> value = readString(in);
                    case "version" -> value = readInt(in);
                    case "settings" -> value = readValues(in);
                    default -> throw new InvalidDocument();
                }
                fields.put(key, value);
            }
            in.endObject();
            if (in.peek() != JsonToken.END_DOCUMENT || !FORMAT.equals(fields.get("format"))
                    || !Integer.valueOf(VERSION).equals(fields.get("version"))) throw new InvalidDocument();
            Set<String> keys = fields.keySet();
            if (PLAIN.equals(fields.get("encoding")) && keys.size() == 5
                    && keys.containsAll(Arrays.asList("settings", "sha256"))) {
                Values values = (Values) fields.get("settings");
                byte[] checksum = decode(fields, "sha256", 32);
                if (!MessageDigest.isEqual(checksum, MessageDigest.getInstance("SHA-256").digest(payload(values)))) {
                    throw new InvalidDocument();
                }
                return new Document(normalizeLegacyKeys(values), null, null, null);
            }
            if (ENCRYPTED.equals(fields.get("encoding")) && keys.size() == 6
                    && keys.containsAll(Arrays.asList("salt", "nonce", "ciphertext"))) {
                byte[] ciphertext = decode(fields, "ciphertext", -1);
                if (ciphertext.length <= TAG_BYTES) throw new InvalidDocument();
                return new Document(null, decode(fields, "salt", SALT_BYTES), decode(fields, "nonce", NONCE_BYTES), ciphertext);
            }
            throw new InvalidDocument();
        } catch (IOException | IllegalStateException | IllegalArgumentException e) {
            throw new InvalidDocument();
        }
    }

    public static final class Document {
        private final Values values;
        private final byte[] salt;
        private final byte[] nonce;
        private final byte[] ciphertext;

        private Document(Values values, byte[] salt, byte[] nonce, byte[] ciphertext) {
            this.values = values;
            this.salt = salt;
            this.nonce = nonce;
            this.ciphertext = ciphertext;
        }

        public boolean encrypted() {
            return ciphertext != null;
        }

        /** Decrypt and validate before the caller hands off the settings to the owner. */
        public Values unlock(char[] password) throws InvalidDocument, GeneralSecurityException {
            if (!encrypted()) return values;
            byte[] plaintext;
            try {
                plaintext = cipher(Cipher.DECRYPT_MODE, password, salt, nonce).doFinal(ciphertext);
            } catch (BadPaddingException e) {
                throw new IncorrectPassword();
            }
            try (JsonReader in = reader(plaintext)) {
                Values result = normalizeLegacyKeys(readValues(in));
                if (in.peek() != JsonToken.END_DOCUMENT) throw new InvalidDocument();
                return result;
            } catch (IOException | IllegalStateException | IllegalArgumentException e) {
                throw new InvalidDocument();
            } finally {
                Arrays.fill(plaintext, (byte) 0);
            }
        }
    }

    public static final class InvalidDocument extends IOException {}
    public static final class IncorrectPassword extends GeneralSecurityException {}

    private static JsonReader reader(byte[] bytes) throws IOException {
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        return new JsonReader(new StringReader(text));
    }

    private static String base64(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }

    private static byte[] decode(Map<String, Object> fields, String key, int length) throws InvalidDocument {
        byte[] bytes = Base64.getDecoder().decode((String) fields.get(key));
        if (length >= 0 && bytes.length != length) throw new InvalidDocument();
        return bytes;
    }

    private static Cipher cipher(int mode, char[] password, byte[] salt, byte[] nonce) throws GeneralSecurityException {
        if (password.length == 0 || password.length > MAX_PASSWORD_LENGTH) throw new IncorrectPassword();
        PBEKeySpec spec = new PBEKeySpec(password, salt, KDF_ITERATIONS, 256);
        byte[] key;
        try {
            key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BYTES * 8, nonce));
            cipher.updateAAD((FORMAT + ":" + VERSION + ":" + ENCRYPTED).getBytes(StandardCharsets.US_ASCII));
            return cipher;
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    private static byte[] payload(Values values) throws IOException {
        StringWriter text = new StringWriter();
        try (JsonWriter out = new JsonWriter(text)) {
            writeValues(out, values);
        }
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void writeValues(JsonWriter out, Values values) throws IOException {
        out.beginObject();
        for (var entry : values.entries().entrySet()) {
            out.name(entry.getKey());
            Object value = entry.getValue();
            if (value instanceof Boolean b) out.value(b);
            else if (value instanceof Integer n) out.value(n.longValue());
            else out.value((String) value);
        }
        out.endObject();
    }

    private static Values readValues(JsonReader in) throws IOException {
        Map<String, Object> values = new TreeMap<>();
        in.beginObject();
        while (in.hasNext()) {
            String key = in.nextName();
            if (values.containsKey(key)) throw new InvalidDocument();
            Object value = switch (in.peek()) {
                case STRING -> readString(in);
                case NUMBER -> readInt(in);
                case BOOLEAN -> in.nextBoolean();
                default -> throw new InvalidDocument();
            };
            if (!valid(key, value) && !validLegacy(key, value)) throw new InvalidDocument();
            values.put(key, value);
        }
        in.endObject();
        if (values.isEmpty()) throw new InvalidDocument();
        return new Values(values);
    }

    private static String readString(JsonReader in) throws IOException {
        if (in.peek() != JsonToken.STRING) throw new InvalidDocument();
        return in.nextString();
    }

    private static int readInt(JsonReader in) throws IOException {
        if (in.peek() != JsonToken.NUMBER) throw new InvalidDocument();
        return Integer.parseInt(in.nextString());
    }

    private static boolean valid(String key, Object value) {
        if (SettingsCore.APP_VOLUME_KEY.equals(key)) return inRange(value, 0, 100);
        if (SettingsCore.FONT_KEY.equals(key) || SettingsCore.DESKTOP_LYRIC_FONT_KEY.equals(key)) {
            return value instanceof String name && name.length() <= 128 && name.codePoints().noneMatch(c ->
                    Character.isISOControl(c) || c == '/' || c == '\\' || c == ':' || c >= 0xd800 && c <= 0xdfff);
        }
        SettingSpec spec = SPECS.get(key);
        if (spec == null) return false;
        return switch (spec.type) {
            case SettingSpec.SWITCH -> value instanceof Boolean;
            case SettingSpec.STEPPER, SettingSpec.SLIDER -> inRange(value, spec.min, spec.max);
            case SettingSpec.SEGMENTED, SettingSpec.RADIO, SettingSpec.DROPDOWN -> inRange(value, 0, spec.options.size() - 1);
            case SettingSpec.COLOR -> value instanceof String color && (color.isEmpty() || color.matches("#[0-9a-fA-F]{6}"));
            default -> false;
        };
    }

    private static boolean inRange(Object value, int min, int max) {
        return value instanceof Integer n && n >= min && n <= max;
    }

    private static boolean validLegacy(String key, Object value) {
        return ("gaussianBlurStyle".equals(key) || "liquidGlassStyle".equals(key))
                && valid(SettingsCatalog.LIQUID_GLASS_EFFECTS_STYLE_KEY, value);
    }

    private static Values normalizeLegacyKeys(Values values) throws InvalidDocument {
        Map<String, Object> normalized = new TreeMap<>();
        for (var entry : values.entries().entrySet()) {
            String key = switch (entry.getKey()) {
                case "gaussianBlurStyle", "liquidGlassStyle" -> SettingsCatalog.LIQUID_GLASS_EFFECTS_STYLE_KEY;
                default -> entry.getKey();
            };
            if (normalized.put(key, entry.getValue()) != null) throw new InvalidDocument();
        }
        return new Values(normalized);
    }
}
