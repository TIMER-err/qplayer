package dev.t1m3.qplayer.plugin;

import static dev.t1m3.qplayer.plugin.PluginHashes.hex;
import static dev.t1m3.qplayer.plugin.PluginHashes.sha256;

import com.google.gson.Gson;
import dev.t1m3.qplayer.store.AppDirs;
import dev.t1m3.qplayer.store.StorageFiles;
import dev.t1m3.qplayer.util.Logger;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import okhttp3.Response;
import java.net.InetAddress;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;

/** Core-owned, namespaced implementations of the non-UI plugin host services. */
public final class CorePluginHostApi implements PolicyAwarePluginHostApi, AutoCloseable {
    /** Provider-neutral player services supplied by PlayerController. Keeping the
     * delegate here lets plugins coordinate playback without exposing the controller
     * object, Java reflection, or source-specific protocol code. */
    public interface AppBridge {
        CompletableFuture<Object> call(String pluginId, String method, Map<String, Object> arguments);
        void unavailable(String pluginId);
    }
    private static final long MAX_STORAGE_BYTES = 1024L * 1024L;
    private static final long MAX_HTTP_BYTES = 16L * 1024L * 1024L;
    private static final int MAX_URL_CHARS = 16 * 1024;
    private static final int MAX_HEADER_COUNT = 64;
    private static final int MAX_HEADER_VALUE_CHARS = 8192;
    private static final int MAX_REDIRECTS = 5;
    /**
     * Schemes a login challenge may ask the host to open. These are the official
     * apps a phone-side "one-tap" confirmation jumps into; anything else
     * (file/content/intent/javascript, arbitrary custom schemes) is dropped.
     */
    private static final Set<String> LOGIN_APP_SCHEMES = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList(
                    "snssdk1128", "snssdk2329", "snssdk8478", "snssdk8663",
                    "luna", "aweme",
                    "orpheus", "orpheuswidget",
                    "wtloginmqq", "mqqapi", "mqq", "qqmusic")));
    private final Map<String, PluginManifest> policies = new ConcurrentHashMap<>();
    /** Memoized {@link #allowsReturnedUrl} answers, keyed plugin + scheme + host. */
    private static final int MAX_URL_GRANT_ENTRIES = 512;
    private final Map<String, Boolean> urlGrants = new ConcurrentHashMap<>();
    private final PluginNetworkOperations network =
            new PluginNetworkOperations(4, "qplayer-plugin-net");
    private final Path storageRoot;
    private final PluginCredentialVault credentials;
    private final Gson gson = new Gson();
    private volatile AppBridge appBridge;

    public CorePluginHostApi() {
        this(AppDirs.configFile("plugin-data"), new PluginCredentialVault());
    }

    CorePluginHostApi(Path storageRoot, PluginCredentialVault credentials) {
        this.storageRoot = storageRoot.toAbsolutePath().normalize();
        this.credentials = credentials;
    }

    public void setCredentialListener(PluginCredentialVault.CredentialListener listener) {
        credentials.setCredentialListener(listener);
    }

    public void setAppBridge(AppBridge bridge) { this.appBridge = bridge; }

    public boolean consumeCredentialUnlock() { return credentials.consumeCredentialUnlock(); }
    public boolean retryCredentialUnlock() { return credentials.retryCredentialUnlock(); }
    public boolean fallbackUnreadableCredentials() {
        return credentials.fallbackUnreadableCredentials();
    }
    public boolean resetUnreadableCredentialsForPlatformLogin() {
        return credentials.resetUnreadableCredentialsForPlatformLogin();
    }
    public boolean enableSystemCredentialProtection() {
        return credentials.enableSystemCredentialProtection();
    }
    public boolean usesOwnerOnlyCredentialProtection() {
        return credentials.usesOwnerOnlyCredentialProtection();
    }

    public boolean hasPermission(String pluginId, PluginPermission permission) {
        PluginManifest manifest = policies.get(pluginId);
        return manifest != null && manifest.permissionSet().contains(permission);
    }

    @Override public void register(PluginManifest manifest) {
        manifest.validate();
        policies.put(manifest.id, manifest);
        // A new or updated manifest carries a different domain grant, so nothing
        // decided under the old one may survive.
        urlGrants.clear();
    }

    @Override public void unregister(String pluginId) {
        policies.remove(pluginId);
        urlGrants.clear();
        AppBridge bridge = appBridge;
        if (bridge != null) bridge.unavailable(pluginId);
    }

    /**
     * Validate a URL returned to a host-owned Image/audio path, where the plugin
     * cannot rely on qplayer.http to enforce its domain grant.
     *
     * <p>Answers are cached per plugin and host. The check ends in
     * {@code InetAddress.getAllByName}, and this runs twice for every song in a
     * response (artwork and its thumbnail), so parsing a playlist was doing
     * hundreds of blocking lookups. With a warm resolver that costs microseconds
     * and hides the problem; with a slow or failing one — the state a user actually
     * complains about — it was seconds, and measured here at 448 ms to validate a
     * single-track playlist.
     *
     * <p>The lookup being cached is the loopback/LAN screen, and the JDK already
     * caches the resolution behind it, so this does not widen anything: a name that
     * resolves publicly now cannot be re-pointed at localhost for this host until
     * the entry is dropped. Entries are bounded and cleared whenever the plugin set
     * changes, so a re-registered plugin re-screens from scratch.
     */
    public boolean allowsReturnedUrl(String pluginId, String url) {
        PluginManifest manifest = policies.get(pluginId);
        if (manifest == null) return false;
        String host;
        boolean clearText;
        try {
            URI uri = URI.create(url);
            host = uri.getHost();
            clearText = "http".equalsIgnoreCase(uri.getScheme());
        } catch (RuntimeException malformed) {
            return false;
        }
        if (host == null) return false;
        String scheme = URI.create(url).getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) return false;
        // Scheme is part of the key: http and https on the same host are different
        // answers, since clear text needs its own permission.
        String key = pluginId + "|" + (clearText ? "http" : "https")
                + "|" + host.toLowerCase(Locale.ROOT);
        Boolean cached = urlGrants.get(key);
        if (cached != null) return cached;
        boolean allowed;
        try {
            validateNetworkUrl(manifest, url);
            allowed = true;
        } catch (IOException transientFailure) {
            // Resolution/transport failure is not a grant decision. Retry after
            // connectivity recovers instead of poisoning this host's cache.
            return false;
        } catch (SecurityException | IllegalArgumentException denied) {
            allowed = false;
        }
        // A pathological response could otherwise name an unbounded set of hosts.
        if (urlGrants.size() >= MAX_URL_GRANT_ENTRIES) urlGrants.clear();
        urlGrants.put(key, allowed);
        return allowed;
    }

    /**
     * A login-challenge deep link the host may hand to the OS. HTTPS must still
     * sit inside the plugin's network grant; everything else has to be one of
     * the known music-app schemes, never file/content/intent.
     */
    public boolean allowsAppUrl(String pluginId, String url) {
        String scheme = loginAppScheme(url);
        if (scheme.isEmpty()) return false;
        if ("https".equals(scheme)) return allowsReturnedUrl(pluginId, url);
        return LOGIN_APP_SCHEMES.contains(scheme);
    }

    static String loginAppScheme(String url) {
        if (url == null || url.isEmpty() || url.length() > MAX_URL_CHARS) return "";
        int sep = url.indexOf("://");
        if (sep <= 0 || sep > 32) return "";
        String scheme = url.substring(0, sep).toLowerCase(Locale.ROOT);
        if (!scheme.matches("[a-z][a-z0-9+.-]{0,31}")) return "";
        if ("http".equals(scheme) || "file".equals(scheme) || "content".equals(scheme)
                || "intent".equals(scheme) || "package".equals(scheme)
                || "javascript".equals(scheme) || "data".equals(scheme)
                || "about".equals(scheme)) {
            return "";
        }
        return scheme;
    }

    /** Policy used by UI image loading when the owning row no longer carries a
     * plugin id. A URL is accepted only if at least one active plugin declared it. */
    public boolean allowsAnyReturnedUrl(String url) {
        for (String pluginId : policies.keySet()) {
            if (allowsReturnedUrl(pluginId, url)) return true;
        }
        return false;
    }

    /** Fetch a host-rendered plugin asset under the same redirect, DNS and domain
     * policy as qplayer.http. This prevents artwork paths from becoming a bypass. */
    public CompletableFuture<byte[]> fetchReturnedBytes(String pluginId, String url,
                                                         Map<String, String> headers,
                                                         long maxBytes, int timeoutMs) {
        PluginManifest manifest = policies.get(pluginId);
        if (manifest == null) return failed(new SecurityException("plugin is not active"));
        final long limit = Math.max(1L, Math.min(MAX_HTTP_BYTES, maxBytes));
        final int timeout = Math.max(1_000, Math.min(30_000, timeoutMs));
        final Map<String, String> safeHeaders = headers != null
                ? new LinkedHashMap<>(headers) : Collections.<String, String>emptyMap();
        return network.submit(() -> requestBytes(manifest, url, safeHeaders, limit, timeout));
    }

    /** Stream a provider-returned asset into a host-selected cache path without
     * exposing filesystem access to JavaScript. A pending sibling is atomically
     * promoted only after a complete bounded download.
     *
     * <p>{@code followPlaybackRedirects} matches the media stack: the initial URL
     * still needs the plugin grant, but CDN hops after that are not re-checked
     * against {@code networkDomains}. Artwork, {@code http.request}, and
     * {@code files.save} keep checking every hop. */
    public CompletableFuture<Boolean> downloadReturnedFile(String pluginId, String url,
                                                            Map<String, String> headers,
                                                            Path target, long maxBytes,
                                                            int timeoutMs) {
        return downloadReturnedFile(pluginId, url, headers, target, maxBytes, timeoutMs, false);
    }

    public CompletableFuture<Boolean> downloadReturnedFile(String pluginId, String url,
                                                            Map<String, String> headers,
                                                            Path target, long maxBytes,
                                                            int timeoutMs,
                                                            boolean followPlaybackRedirects) {
        return downloadReturnedFile(pluginId, url, headers, target, maxBytes, timeoutMs,
                followPlaybackRedirects, null);
    }

    /** Receives transferred and expected bytes; expected is -1 when the server sends no length.
     *  Called on the network thread. */
    @FunctionalInterface
    public interface DownloadProgress {
        void update(long transferred, long expected);
    }

    public CompletableFuture<Boolean> downloadReturnedFile(String pluginId, String url,
                                                            Map<String, String> headers,
                                                            Path target, long maxBytes,
                                                            int timeoutMs,
                                                            boolean followPlaybackRedirects,
                                                            DownloadProgress progress) {
        PluginManifest manifest = policies.get(pluginId);
        if (manifest == null) return failed(new SecurityException("plugin is not active"));
        if (target == null) return failed(new IllegalArgumentException("target is null"));
        final long limit = Math.max(1L, Math.min(1024L * 1024L * 1024L, maxBytes));
        final int timeout = Math.max(1_000, Math.min(120_000, timeoutMs));
        final Map<String, String> safeHeaders = headers != null
                ? new LinkedHashMap<>(headers) : Collections.<String, String>emptyMap();
        return network.submit(() -> {
            downloadFile(manifest, url, safeHeaders, target, limit, timeout,
                    followPlaybackRedirects, progress);
            return Boolean.TRUE;
        });
    }

    @Override public CompletableFuture<Object> call(String pluginId, String method,
                                                     Map<String, Object> arguments) {
        PluginManifest manifest = policies.get(pluginId);
        if (manifest == null) return failed(new SecurityException("plugin is not active"));
        Map<String, Object> args = arguments != null ? arguments : Collections.emptyMap();
        try {
            network.checkCancelled();
            PluginPermission required = PluginHostMethods.requiredPermission(method);
            if (required != null) require(manifest, required);
            switch (method) {
                case "storage.get": return completed(storageGet(pluginId, string(args, "key")));
                case "storage.put":
                    storagePut(pluginId, string(args, "key"), args.get("value"));
                    return completed(Boolean.TRUE);
                case "storage.delete":
                    return completed(Files.deleteIfExists(storagePath(pluginId, string(args, "key"))));
                case "credentials.get":
                    return completed(readCredential(pluginId, string(args, "key")));
                case "credentials.put":
                    credentials.put(pluginId, string(args, "key"),
                            string(args, "value").getBytes(StandardCharsets.UTF_8));
                    return completed(Boolean.TRUE);
                case "credentials.delete":
                    return completed(credentials.delete(pluginId, string(args, "key")));
                case "crypto.sha256":
                case "crypto.digest":
                case "crypto.random":
                case "crypto.aes":
                case "crypto.hmac":
                case "crypto.modPow":
                case "crypto.x25519":
                case "compression.gunzip":
                    return completed(PluginCryptoServices.call(method, args));
                case "http.request":
                    return network.submit(() -> {
                        long startedAtNanos = System.nanoTime();
                        try { return request(manifest, args); }
                        finally {
                            // Splits a slow provider call into "the service was slow"
                            // versus "the plugin's own JS was". Only the slow ones, so
                            // ordinary browsing does not fill the log panel.
                            long elapsedMs = (System.nanoTime() - startedAtNanos) / 1_000_000L;
                            if (elapsedMs >= 1_000L) {
                                Logger.info("plugin {} http {} ms: {}", pluginId, elapsedMs,
                                        requestHost(args));
                            }
                        }
                    });
                default:
                    AppBridge bridge = appBridge;
                    return bridge != null && PluginHostMethods.isAppMethod(method)
                            ? bridge.call(pluginId, method, args)
                            : failed(new UnsupportedOperationException(
                                    "host method is not implemented: " + method));
            }
        } catch (Exception error) {
            return failed(error);
        }
    }


    private Object storageGet(String pluginId, String key) throws IOException {
        Path file = storagePath(pluginId, key);
        if (!Files.isRegularFile(file)) return null;
        StoredValue stored = gson.fromJson(StorageFiles.readUtf8(file), StoredValue.class);
        if (stored == null || !key.equals(stored.key)) throw new IOException("plugin storage namespace mismatch");
        return stored.value;
    }

    private void storagePut(String pluginId, String key, Object value) throws IOException {
        StoredValue stored = new StoredValue();
        stored.key = key;
        stored.value = value;
        String json = gson.toJson(stored);
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_STORAGE_BYTES) {
            throw new IOException("plugin storage value is too large");
        }
        StorageFiles.writeUtf8Atomic(storagePath(pluginId, key), json);
    }

    private Path storagePath(String pluginId, String key) {
        if (key == null || !key.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")) {
            throw new IllegalArgumentException("invalid storage key");
        }
        Path pluginRoot = storageRoot.resolve(pluginId).normalize();
        Path target = pluginRoot.resolve(hex(sha256(key.getBytes(StandardCharsets.UTF_8))) + ".json")
                .normalize();
        if (!pluginRoot.startsWith(storageRoot) || !target.startsWith(pluginRoot)) {
            throw new IllegalArgumentException("storage path escapes plugin namespace");
        }
        return target;
    }

    private String readCredential(String pluginId, String key)
            throws IOException, GeneralSecurityException {
        byte[] value = credentials.get(pluginId, key);
        return value != null ? new String(value, StandardCharsets.UTF_8) : null;
    }

    private Map<String, Object> request(PluginManifest manifest, Map<String, Object> args)
            throws IOException {
        String current = string(args, "url");
        String method = args.containsKey("method")
                ? string(args, "method").toUpperCase(Locale.ROOT) : "GET";
        Set<String> methods = new LinkedHashSet<>(manifest.networkMethods);
        if (methods.isEmpty()) {
            methods.add("GET");
            methods.add("POST");
        }
        if (!methods.contains(method)) throw new SecurityException("HTTP method is not declared: " + method);
        int timeout = number(args.get("timeoutMs"), 10_000);
        timeout = Math.max(1_000, Math.min(30_000, timeout));
        Outgoing outgoing = outgoing(args);
        byte[] body = outgoing.body;
        Map<String, String> requestHeaders = stringMap(args.get("headers"));
        if (outgoing.contentType != null && !hasHeader(requestHeaders, "Content-Type")) {
            requestHeaders.put("Content-Type", outgoing.contentType);
        }
        // Negotiate compression for the plugin, the way any HTTP client does. A
        // playlist page is JSON that compresses better than 3:1, and a plugin
        // that asks for a thousand tracks otherwise pays for every byte of it.
        // A plugin that sets its own Accept-Encoding keeps the raw bytes.
        boolean hostNegotiatedGzip = !hasHeader(requestHeaders, "Accept-Encoding");
        if (hostNegotiatedGzip) requestHeaders.put("Accept-Encoding", "gzip");
        // Some OAuth-style exchanges (a login redirect chain carrying a one-time
        // code in its Location header, say) need the redirect itself, not wherever
        // it eventually leads. Default stays true: every existing caller wants the
        // final page and none of them pass this.
        boolean followRedirects = !Boolean.FALSE.equals(args.get("followRedirects"));
        List<String> setCookies = new ArrayList<>();

        for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect++) {
            URL url = validateNetworkUrl(manifest, current);
            try (Response response = network.execute(url, method, requestHeaders, body, timeout, timeout)) {
                int status = response.code();
                collectSetCookies(response, setCookies);
                String location = response.header("Location");
                if (status >= 300 && status < 400 && followRedirects) {
                    if (isPtloginHandoff(url, location)) {
                        return ptloginHandoffResult(status, current, location, setCookies,
                                response, Boolean.TRUE.equals(args.get("includeBase64")));
                    }
                    if (location == null || redirect == MAX_REDIRECTS) {
                        throw new IOException("HTTP redirect limit reached");
                    }
                    URL nextUrl = new URL(url, location);
                    requestHeaders = stripRedirectHeaders(requestHeaders, url, nextUrl);
                    current = nextUrl.toString();
                    if (status == 303 || ((status == 301 || status == 302) && "POST".equals(method))) {
                        method = "GET";
                        body = null;
                        if (!methods.contains(method)) {
                            throw new SecurityException("redirected HTTP method is not declared: " + method);
                        }
                    }
                    continue;
                }
                byte[] bytes = readLimited(response.body().byteStream(), MAX_HTTP_BYTES);
                boolean decoded = hostNegotiatedGzip
                        && "gzip".equalsIgnoreCase(trimmed(response.header("Content-Encoding")));
                if (decoded) bytes = gunzipLimited(bytes, MAX_HTTP_BYTES);
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("status", status);
                result.put("finalUrl", current);
                result.put("body", new String(bytes, StandardCharsets.UTF_8));
                if (Boolean.TRUE.equals(args.get("includeBase64"))) {
                    result.put("bodyBase64", Base64.getEncoder().encodeToString(bytes));
                }
                Map<String, String> responseHeaders = new LinkedHashMap<>();
                for (Map.Entry<String, List<String>> header : response.headers().toMultimap().entrySet()) {
                    if (decoded && ("Content-Encoding".equalsIgnoreCase(header.getKey())
                            || "Content-Length".equalsIgnoreCase(header.getKey()))) continue;
                    responseHeaders.put(header.getKey(), String.join(", ", header.getValue()));
                }
                result.put("headers", responseHeaders);
                result.put("setCookies", setCookies);
                // Closing the consumed body returns the socket to OkHttp's pool.
                return result;
            }
        }
        throw new IOException("HTTP request failed");
    }

    /** ptlogin QR success is a 302 whose Location is the next login hop.
     *  The plugin's poll parser only understands JSONP {@code ptuiCB('0',...url)}. */
    private static boolean isPtloginHandoff(URL request, String location) {
        if (location == null || location.isEmpty()) return false;
        String host = request.getHost();
        if (host == null) return false;
        host = host.toLowerCase(java.util.Locale.ROOT);
        if (!host.contains("ptlogin")) return false;
        String path = request.getPath();
        if (path == null || !path.contains("ptqrlogin")) return false;
        String hop = location.toLowerCase(java.util.Locale.ROOT);
        return hop.contains("uin=") && hop.contains("ptsigx=");
    }

    private static Map<String, Object> ptloginHandoffResult(int status, String finalUrl,
            String location, List<String> setCookies, Response response,
            boolean includeBase64) {
        String escaped = location.replace("\\", "\\\\").replace("'", "\\'");
        String body = "ptuiCB('0','0','" + escaped + "','0','','')";
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", status);
        result.put("finalUrl", finalUrl);
        result.put("body", body);
        if (includeBase64) {
            result.put("bodyBase64", Base64.getEncoder()
                    .encodeToString(body.getBytes(StandardCharsets.UTF_8)));
        }
        Map<String, String> responseHeaders = new LinkedHashMap<>();
        Map<String, List<String>> headers = response.headers().toMultimap();
        if (headers != null) {
            for (Map.Entry<String, List<String>> header : headers.entrySet()) {
                if (header.getKey() != null && header.getValue() != null) {
                    responseHeaders.put(header.getKey(), String.join(", ", header.getValue()));
                }
            }
        }
        result.put("headers", responseHeaders);
        result.put("setCookies", setCookies);
        return result;
    }

    /** Login redirects often plant session cookies on the 302 itself. Dropping
     *  those made QR confirm look successful in Douyin while QPlayer never saw
     *  a sessionid. */
    private static void collectSetCookies(Response response, List<String> out) {
        out.addAll(response.headers().values("Set-Cookie"));
    }

    private static boolean sameOrigin(URL from, URL to) {
        String fromScheme = from.getProtocol();
        String toScheme = to.getProtocol();
        String fromHost = from.getHost();
        String toHost = to.getHost();
        return fromScheme != null && fromScheme.equalsIgnoreCase(toScheme)
                && fromHost != null && fromHost.equalsIgnoreCase(toHost)
                && effectivePort(from) == effectivePort(to);
    }

    private static int effectivePort(URL url) {
        int port = url.getPort();
        if (port >= 0) return port;
        if ("https".equalsIgnoreCase(url.getProtocol())) return 443;
        if ("http".equalsIgnoreCase(url.getProtocol())) return 80;
        return url.getDefaultPort();
    }

    private static Map<String, String> stripRedirectHeaders(Map<String, String> headers,
                                                            URL from, URL to) {
        if (headers == null || headers.isEmpty()) return headers;
        boolean crossOrigin = !sameOrigin(from, to);
        boolean schemeDowngrade = "https".equalsIgnoreCase(from.getProtocol())
                && !"https".equalsIgnoreCase(to.getProtocol());
        if (!crossOrigin && !schemeDowngrade) return headers;
        boolean needsCopy = false;
        for (String key : headers.keySet()) {
            if (shouldStripOnRedirect(key, crossOrigin, schemeDowngrade)) {
                needsCopy = true;
                break;
            }
        }
        if (!needsCopy) return headers;
        Map<String, String> filtered = new LinkedHashMap<>(headers.size());
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (!shouldStripOnRedirect(entry.getKey(), crossOrigin, schemeDowngrade)) {
                filtered.put(entry.getKey(), entry.getValue());
            }
        }
        return filtered;
    }

    private static boolean shouldStripOnRedirect(String name, boolean crossOrigin,
                                                 boolean schemeDowngrade) {
        if (crossOrigin && ("Authorization".equalsIgnoreCase(name)
                || "Proxy-Authorization".equalsIgnoreCase(name)
                || "Cookie".equalsIgnoreCase(name))) {
            return true;
        }
        return schemeDowngrade && "Cookie".equalsIgnoreCase(name);
    }

    private byte[] requestBytes(PluginManifest manifest, String initial,
                                Map<String, String> headers, long limit, int timeout)
            throws IOException {
        String current = initial;
        Map<String, String> currentHeaders = headers == null ? Collections.emptyMap() : headers;
        for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect++) {
            URL url = validateNetworkUrl(manifest, current);
            try (Response response = network.execute(url, "GET", currentHeaders, null, timeout, timeout)) {
                int status = response.code();
                if (status >= 300 && status < 400) {
                    String location = response.header("Location");
                    if (location == null || redirect == MAX_REDIRECTS) {
                        throw new IOException("HTTP redirect limit reached");
                    }
                    URL nextUrl = new URL(url, location);
                    currentHeaders = stripRedirectHeaders(currentHeaders, url, nextUrl);
                    current = nextUrl.toString();
                    continue;
                }
                if (status >= 400) throw new IOException("HTTP " + status);
                return readLimited(response.body().byteStream(), limit);
            }
        }
        throw new IOException("HTTP request failed");
    }

    /** A progress observer must never break the transfer it watches. */
    private static void reportProgress(DownloadProgress progress, long transferred, long expected) {
        try {
            progress.update(transferred, expected);
        } catch (RuntimeException error) {
            Logger.warn("download progress observer failed: {}", error.getMessage());
        }
    }

    private void downloadFile(PluginManifest manifest, String initial,
                              Map<String, String> headers, Path target,
                              long limit, int timeout,
                              boolean followPlaybackRedirects,
                              DownloadProgress progress) throws IOException {
        String current = initial;
        Map<String, String> currentHeaders = headers == null ? Collections.emptyMap() : headers;
        Path normalized = target.toAbsolutePath().normalize();
        Path parent = normalized.getParent();
        if (parent == null) throw new IOException("download target has no parent");
        Files.createDirectories(parent);
        Path pending = StorageFiles.pendingPath(normalized);
        try {
            for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect++) {
                boolean enforceDomain = !followPlaybackRedirects || redirect == 0;
                URL url = validateNetworkUrl(manifest, current, enforceDomain);
                try (Response response = network.execute(url, "GET", currentHeaders, null, timeout, timeout)) {
                    int status = response.code();
                    if (status >= 300 && status < 400) {
                        String location = response.header("Location");
                        if (location == null || redirect == MAX_REDIRECTS) {
                            throw new IOException("HTTP redirect limit reached");
                        }
                        URL nextUrl = new URL(url, location);
                        currentHeaders = stripRedirectHeaders(currentHeaders, url, nextUrl);
                        current = nextUrl.toString();
                        continue;
                    }
                    if (status >= 400) throw new IOException("HTTP " + status);
                    if (response.body().contentLength() > limit) {
                        throw new IOException("plugin download exceeds size limit");
                    }
                    long expected = response.body().contentLength();
                    try (InputStream input = response.body().byteStream();
                         OutputStream output = Files.newOutputStream(pending)) {
                        byte[] buffer = new byte[32 * 1024];
                        long total = 0L;
                        long reported = 0L;
                        int count;
                        while ((count = input.read(buffer)) >= 0) {
                            total += count;
                            if (total > limit) throw new IOException("plugin download exceeds size limit");
                            network.checkCancelled();
                            output.write(buffer, 0, count);
                            if (progress != null && total - reported >= 256L * 1024L) {
                                reported = total;
                                reportProgress(progress, total, expected);
                            }
                        }
                        if (progress != null) reportProgress(progress, total, expected);
                    }
                    network.checkCancelled();
                    StorageFiles.replace(pending, normalized);
                    return;
                }
            }
            throw new IOException("HTTP request failed");
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    /** Host of a pending request, for logging. Never the full URL: query strings on
     *  these APIs carry uin, tokens and cookies. */
    private static String requestHost(Map<String, Object> args) {
        try {
            String host = URI.create(String.valueOf(args.get("url"))).getHost();
            return host != null ? host : "?";
        } catch (RuntimeException ignored) {
            return "?";
        }
    }

    private static URL validateNetworkUrl(PluginManifest manifest, String raw) throws IOException {
        return validateNetworkUrl(manifest, raw, true);
    }

    private static URL validateNetworkUrl(PluginManifest manifest, String raw,
                                          boolean enforceDomainGrant) throws IOException {
        if (raw == null || raw.isEmpty() || raw.length() > MAX_URL_CHARS) {
            throw new IOException("invalid plugin URL length");
        }
        final URI uri;
        try { uri = URI.create(raw); }
        catch (IllegalArgumentException error) { throw new IOException("invalid plugin URL", error); }
        String scheme = uri.getScheme();
        String host = uri.getHost();
        if (host == null || !("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))) {
            throw new SecurityException("only HTTP(S) plugin URLs are allowed");
        }
        if ("http".equalsIgnoreCase(scheme)
                && !manifest.permissionSet().contains(PluginPermission.CLEAR_TEXT_NETWORK)) {
            throw new SecurityException("clear-text HTTP permission was not granted");
        }
        if (enforceDomainGrant) {
            String normalized = host.toLowerCase(Locale.ROOT);
            boolean allowed = false;
            for (String declared : manifest.networkDomains) {
                String domain = declared.toLowerCase(Locale.ROOT);
                if (domain.startsWith("*.")) {
                    String suffix = domain.substring(1);
                    if (normalized.endsWith(suffix) && normalized.length() > suffix.length()) allowed = true;
                } else if (normalized.equals(domain)) {
                    allowed = true;
                }
            }
            if (!allowed) throw new SecurityException("network domain is not declared: " + host);
        }
        // Screen the declared host's addresses so a plugin cannot aim a permitted
        // name at the loopback/LAN services around it.
        //
        // Note this is resolve-then-connect: the transport performs its own
        // lookup afterwards, so a hostile DNS server answering with a public address
        // here and 127.0.0.1 there (classic rebinding) is not excluded by this check
        // alone. What closes it in practice is TLS — the local service the second
        // answer points at cannot present a valid certificate for the declared name,
        // so the handshake fails before any body is read. That leaves plain HTTP as
        // the only exposed shape, and reaching it already requires the separately
        // declared, user-visible CLEAR_TEXT_NETWORK permission checked above.
        // A request-specific pinned DNS resolver is not configured here.
        if (!manifest.permissionSet().contains(PluginPermission.LOCAL_NETWORK)) {
            for (InetAddress address : InetAddress.getAllByName(host)) {
                if (isPrivateOrNonGlobalAddress(address)) {
                    throw new SecurityException("private and local network addresses are blocked");
                }
            }
        }
        return uri.toURL();
    }

    /** Block loopback, private, link-local, ULA, CGNAT, 0.0.0.0/8, multicast, and reserved ranges. */
    public static boolean isPrivateOrNonGlobalAddress(InetAddress address) {
        if (address == null) return true;
        if (address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] raw = address.getAddress();
        if (raw.length == 4) {
            return isNonGlobalIpv4(raw, 0);
        }
        if (raw.length == 16) {
            int b0 = raw[0] & 0xFF;
            int b1 = raw[1] & 0xFF;
            // RFC 4193 IPv6 Unique Local (fc00::/7)
            if ((b0 & 0xFE) == 0xFC) return true;
            // fe80::/10 link-local, fec0::/10 deprecated site-local, ff00::/8 multicast
            if (b0 == 0xFE && (b1 & 0xC0) == 0x80) return true;
            if (b0 == 0xFE && (b1 & 0xC0) == 0xC0) return true;
            if (b0 == 0xFF) return true;
            // 2001:db8::/32 documentation
            if (b0 == 0x20 && b1 == 0x01 && (raw[2] & 0xFF) == 0x0D && (raw[3] & 0xFF) == 0xB8) return true;
            // 100::/64 discard-only
            if (b0 == 0x01 && b1 == 0x00 && hasZeroPrefix(raw, 2, 8)) return true;
            // IPv4-compatible ::/96 and IPv4-mapped ::ffff:0:0/96
            if (hasZeroPrefix(raw, 0, 10)
                    && ((raw[10] == 0 && raw[11] == 0)
                    || ((raw[10] & 0xFF) == 0xFF && (raw[11] & 0xFF) == 0xFF))) {
                return isNonGlobalIpv4(raw, 12);
            }
            // NAT64 well-known prefix 64:ff9b::/96 and 64:ff9b:1::/48
            if (b0 == 0x00 && b1 == 0x64 && (raw[2] & 0xFF) == 0xFF && (raw[3] & 0xFF) == 0x9B) {
                if (hasZeroPrefix(raw, 4, 12)) return isNonGlobalIpv4(raw, 12);
                if (raw[4] == 0 && raw[5] == 1) return true;
            }
        }
        return false;
    }

    private static boolean hasZeroPrefix(byte[] raw, int from, int to) {
        for (int i = from; i < to; i++) {
            if (raw[i] != 0) return false;
        }
        return true;
    }

    private static boolean isNonGlobalIpv4(byte[] raw, int off) {
        int b0 = raw[off] & 0xFF;
        int b1 = raw[off + 1] & 0xFF;
        int b2 = raw[off + 2] & 0xFF;
        if (b0 == 0 || b0 == 10 || b0 == 127 || b0 >= 224) return true;
        if (b0 == 100 && (b1 & 0xC0) == 64) return true; // 100.64.0.0/10 CGNAT
        if (b0 == 169 && b1 == 254) return true; // link-local
        if (b0 == 172 && (b1 & 0xF0) == 16) return true; // 172.16.0.0/12
        if (b0 == 192 && b1 == 0 && (b2 == 0 || b2 == 2)) return true; // 192.0.0.0/24, TEST-NET-1
        if (b0 == 192 && b1 == 168) return true; // 192.168.0.0/16
        if (b0 == 198 && (b1 == 18 || b1 == 19)) return true; // benchmarking
        if (b0 == 198 && b1 == 51 && b2 == 100) return true; // TEST-NET-2
        return b0 == 203 && b1 == 0 && b2 == 113; // TEST-NET-3
    }

    private static byte[] readLimited(InputStream input, long limit) throws IOException {
        try (InputStream source = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            long total = 0;
            int count;
            while ((count = source.read(buffer)) >= 0) {
                total += count;
                if (total > limit) throw new IOException("plugin HTTP response is too large");
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    /** Decompress a response the host itself asked to have compressed. The output
     * is held to the same cap as the raw body, so a small archive cannot expand
     * into an unbounded one. A body labelled gzip that does not start like one is
     * handed back untouched rather than failing the whole request. */
    static byte[] gunzipLimited(byte[] compressed, long limit) throws IOException {
        if (compressed == null || compressed.length < 2) return compressed;
        if ((compressed[0] & 0xFF) != 0x1F || (compressed[1] & 0xFF) != 0x8B) return compressed;
        try (GZIPInputStream input = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
            return readLimited(input, limit);
        }
    }

    static boolean hasHeader(Map<String, String> headers, String name) {
        if (headers == null) return false;
        for (String key : headers.keySet()) {
            if (name.equalsIgnoreCase(key)) return true;
        }
        return false;
    }

    private static String trimmed(String value) {
        return value == null ? "" : value.trim();
    }

    private static void require(PluginManifest manifest, PluginPermission permission) {
        if (!manifest.permissionSet().contains(permission)) {
            throw new SecurityException("plugin permission not declared: " + permission.wireName());
        }
    }

    /**
     * {@code body} / {@code bodyBase64} / {@code multipart}, at most one of them.
     *
     * <p>Multipart exists so a plugin can upload a picked image without first
     * decoding the file into a JS string and re-encoding the whole form — that
     * path stalls the UI for a multi-megabyte cover and is what the QQ cover
     * upload used to do.
     */
    static Outgoing outgoing(Map<String, Object> args) throws IOException {
        if (args.containsKey("multipart")) {
            if (args.containsKey("body") || args.containsKey("bodyBase64")) {
                throw new IllegalArgumentException("pass either multipart or a body, not both");
            }
            return multipart(args.get("multipart"));
        }
        return new Outgoing(requestBody(args), null);
    }

    static final class Outgoing {
        final byte[] body;
        final String contentType;
        Outgoing(byte[] body, String contentType) {
            this.body = body;
            this.contentType = contentType;
        }
    }

    static Outgoing multipart(Object raw) throws IOException {
        if (!(raw instanceof Map)) {
            throw new IllegalArgumentException("multipart must be an object");
        }
        Map<?, ?> spec = (Map<?, ?>) raw;
        String boundary = "----QPlayerForm" + Long.toUnsignedString(System.nanoTime(), 16);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Object fields = spec.get("fields");
        if (fields instanceof Map) {
            Map<?, ?> map = (Map<?, ?>) fields;
            if (map.size() > 32) {
                throw new IllegalArgumentException("too many multipart fields");
            }
            for (Map.Entry<?, ?> item : map.entrySet()) {
                String name = multipartName(String.valueOf(item.getKey()));
                String value = item.getValue() == null ? "" : String.valueOf(item.getValue());
                if (value.length() > 4096) {
                    throw new IllegalArgumentException("multipart field is too large");
                }
                writeMultipartDisposition(out, boundary, name, null, null);
                out.write(value.getBytes(StandardCharsets.UTF_8));
                out.write(new byte[]{'\r', '\n'});
            }
        }
        Object file = spec.get("file");
        if (file instanceof Map) {
            Map<?, ?> part = (Map<?, ?>) file;
            String name = multipartName(stringOr(part, "field", "file"));
            String filename = multipartFilename(stringOr(part, "filename", "upload.bin"));
            String mime = multipartMime(stringOr(part, "mimeType", "application/octet-stream"));
            byte[] data;
            try {
                data = Base64.getDecoder().decode(stringOr(part, "bodyBase64", ""));
            } catch (IllegalArgumentException malformed) {
                throw new IllegalArgumentException("multipart file bodyBase64 is not valid base64", malformed);
            }
            if (data.length == 0) {
                throw new IllegalArgumentException("multipart file is empty");
            }
            if (data.length > MAX_HTTP_BYTES) {
                throw new IOException("plugin HTTP request body is too large");
            }
            writeMultipartDisposition(out, boundary, name, filename, mime);
            out.write(data);
            out.write(new byte[]{'\r', '\n'});
        }
        out.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.US_ASCII));
        byte[] body = out.toByteArray();
        if (body.length > MAX_HTTP_BYTES) {
            throw new IOException("plugin HTTP request body is too large");
        }
        return new Outgoing(body, "multipart/form-data; boundary=" + boundary);
    }

    private static void writeMultipartDisposition(ByteArrayOutputStream out, String boundary,
                                                  String name, String filename, String mime)
            throws IOException {
        StringBuilder header = new StringBuilder();
        header.append("--").append(boundary).append("\r\n");
        header.append("Content-Disposition: form-data; name=\"").append(name).append('"');
        if (filename != null) {
            header.append("; filename=\"").append(filename).append('"');
        }
        header.append("\r\n");
        if (mime != null) {
            header.append("Content-Type: ").append(mime).append("\r\n");
        }
        header.append("\r\n");
        out.write(header.toString().getBytes(StandardCharsets.US_ASCII));
    }

    private static String stringOr(Map<?, ?> map, String key, String fallback) {
        Object value = map.get(key);
        if (value == null) return fallback;
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? fallback : text;
    }

    private static String multipartName(String value) {
        if (value == null || !value.matches("[A-Za-z0-9_][A-Za-z0-9_.-]{0,63}")) {
            throw new IllegalArgumentException("invalid multipart field name");
        }
        return value;
    }

    private static String multipartFilename(String value) {
        int slash = Math.max(value.lastIndexOf('/'), value.lastIndexOf('\\'));
        String name = slash >= 0 ? value.substring(slash + 1) : value;
        if (!name.matches("[A-Za-z0-9._-]{1,64}")) {
            name = "cover.bin";
        }
        return name;
    }

    private static String multipartMime(String value) {
        String mime = value.toLowerCase(Locale.ROOT);
        if (!mime.matches("^[a-z0-9!#$&^_.+-]+/[a-z0-9!#$&^_.+-]+$") || mime.length() > 64) {
            return "application/octet-stream";
        }
        return mime;
    }

    /**
     * The outgoing request body: {@code body} for text, {@code bodyBase64} for
     * bytes, at most one of them.
     *
     * <p>The base64 form exists because a plugin otherwise cannot send a binary
     * payload at all. Text goes out as UTF-8, and encoding arbitrary bytes that way
     * replaces every malformed sequence with U+FFFD — a JPEG pushed through
     * {@code body} arrives corrupt rather than merely re-encoded. The response side
     * has always offered a {@code bodyBase64} view; this is its counterpart.
     */
    static byte[] requestBody(Map<String, Object> args) throws IOException {
        boolean text = args.containsKey("body");
        boolean binary = args.containsKey("bodyBase64");
        if (text && binary) {
            throw new IllegalArgumentException("pass either body or bodyBase64, not both");
        }
        byte[] body;
        if (binary) {
            try {
                body = Base64.getDecoder().decode(string(args, "bodyBase64"));
            } catch (IllegalArgumentException malformed) {
                throw new IllegalArgumentException("bodyBase64 is not valid base64", malformed);
            }
        } else if (text) {
            body = string(args, "body").getBytes(StandardCharsets.UTF_8);
        } else {
            return null;
        }
        if (body.length > MAX_HTTP_BYTES) {
            throw new IOException("plugin HTTP request body is too large");
        }
        return body;
    }

    private static String string(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (!(value instanceof String) || ((String) value).isEmpty()) {
            throw new IllegalArgumentException("missing string argument " + key);
        }
        return (String) value;
    }

    private static int number(Object value, int fallback) {
        return value instanceof Number ? ((Number) value).intValue() : fallback;
    }

    private static Map<String, String> stringMap(Object value) {
        if (!(value instanceof Map)) return new LinkedHashMap<>();
        if (((Map<?, ?>) value).size() > MAX_HEADER_COUNT) {
            throw new IllegalArgumentException("too many plugin HTTP headers");
        }
        Map<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> item : ((Map<?, ?>) value).entrySet()) {
            String name = String.valueOf(item.getKey());
            String headerValue = String.valueOf(item.getValue());
            if (!name.matches("[!#$%&'*+.^_`|~0-9A-Za-z-]{1,128}")
                    || headerValue.length() > MAX_HEADER_VALUE_CHARS
                    || headerValue.indexOf('\r') >= 0 || headerValue.indexOf('\n') >= 0) {
                throw new IllegalArgumentException("invalid plugin HTTP header");
            }
            if ("Host".equalsIgnoreCase(name) || "Content-Length".equalsIgnoreCase(name)
                    || "Connection".equalsIgnoreCase(name)) continue;
            result.put(name, headerValue);
        }
        return result;
    }

    

    

    private static <T> CompletableFuture<T> completed(T value) {
        return CompletableFuture.completedFuture(value);
    }

    private static <T> CompletableFuture<T> failed(Throwable error) {
        CompletableFuture<T> future = new CompletableFuture<>();
        future.completeExceptionally(error);
        return future;
    }

    /**
     * Permanently stops network admission and cancels queued/in-flight work.
     * The barrier completes only after real producers close their streams and
     * clean pending files; callers may then release cache-path leases.
     */
    public CompletableFuture<Void> cancelPendingOperations() {
        return network.cancelPendingOperations();
    }

    @Override public void close() {
        cancelPendingOperations();
        policies.clear();
    }

    private static final class StoredValue {
        String key;
        Object value;
    }
}
