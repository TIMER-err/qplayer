package dev.t1m3.qplayer.plugin;

import org.junit.Test;

import java.lang.reflect.Method;
import java.net.URL;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

/**
 * Cached-audio / explicit song downloads follow playback: the first URL must sit
 * inside {@code networkDomains}, later CDN hops do not. Loopback and LAN are
 * still blocked on every hop.
 */
public class CorePluginHostApiPlaybackRedirectTest {

    @Test
    public void undeclaredHopIsRejectedWhenTheGrantIsEnforced() throws Exception {
        SecurityException error = assertThrows(SecurityException.class,
                () -> validate(granted("ws.stream.qqmusic.qq.com"),
                        "https://dl.stream.qqmusic.qq.com/song.mp3", true));
        assertEquals("network domain is not declared: dl.stream.qqmusic.qq.com",
                error.getMessage());
    }

    @Test
    public void undeclaredPublicHopIsAllowedWhenFollowingPlayback() throws Exception {
        URL url = validate(granted("ws.stream.qqmusic.qq.com"),
                "https://8.8.8.8/song.mp3", false);
        assertEquals("8.8.8.8", url.getHost());
    }

    @Test
    public void loopbackStaysBlockedOnAPlaybackHop() throws Exception {
        PluginManifest manifest = granted("ws.stream.qqmusic.qq.com");
        manifest.permissions = Arrays.asList("network", "clearTextNetwork");
        SecurityException error = assertThrows(SecurityException.class,
                () -> validate(manifest, "http://127.0.0.1/song.mp3", false));
        assertEquals("private and local network addresses are blocked", error.getMessage());
    }

    private static URL validate(PluginManifest manifest, String raw, boolean enforce)
            throws Exception {
        Method method = CorePluginHostApi.class.getDeclaredMethod(
                "validateNetworkUrl", PluginManifest.class, String.class, boolean.class);
        method.setAccessible(true);
        try {
            return (URL) method.invoke(null, manifest, raw, enforce);
        } catch (java.lang.reflect.InvocationTargetException error) {
            if (error.getCause() instanceof Exception) throw (Exception) error.getCause();
            throw error;
        }
    }

    private static PluginManifest granted(String domain) {
        PluginManifest manifest = new PluginManifest();
        manifest.schemaVersion = 1;
        manifest.id = "fixture";
        manifest.name = "Fixture";
        manifest.version = "1.0.0";
        manifest.apiVersion = "1.0";
        manifest.entry = "main.js";
        manifest.permissions = Arrays.asList("network");
        manifest.networkDomains = Arrays.asList(domain);
        return manifest;
    }

    @Test
    public void blocksCgnatUlaAndMappedPrivateAddresses() throws Exception {
        String[] blocked = {
                "0.0.0.0", "100.64.0.1", "198.18.0.1",
                "fc00::1", "fd12:3456::1", "2001:db8::1",
                "::ffff:127.0.0.1", "64:ff9b::10.0.0.1"
        };
        for (String ip : blocked) {
            org.junit.Assert.assertTrue(ip + " must be blocked",
                    CorePluginHostApi.isPrivateOrNonGlobalAddress(java.net.InetAddress.getByName(ip)));
        }
        org.junit.Assert.assertFalse(
                CorePluginHostApi.isPrivateOrNonGlobalAddress(java.net.InetAddress.getByName("8.8.8.8")));
    }

    @Test
    public void stripsAuthAndCookieHeadersAcrossOriginsAndDowngrades() throws Exception {
        Method method = CorePluginHostApi.class.getDeclaredMethod(
                "stripRedirectHeaders", java.util.Map.class, URL.class, URL.class);
        method.setAccessible(true);
        java.util.Map<String, String> headers = new java.util.LinkedHashMap<>();
        headers.put("Authorization", "Bearer secret");
        headers.put("Proxy-Authorization", "Basic p");
        headers.put("Cookie", "sid=1");
        headers.put("User-Agent", "qplayer");

        @SuppressWarnings("unchecked")
        java.util.Map<String, String> cross = (java.util.Map<String, String>) method.invoke(
                null, headers, new URL("https://a.example/1"), new URL("https://b.example/2"));
        assertEquals(java.util.Collections.singletonMap("User-Agent", "qplayer"), cross);

        @SuppressWarnings("unchecked")
        java.util.Map<String, String> downgrade = (java.util.Map<String, String>) method.invoke(
                null, headers, new URL("https://a.example/1"), new URL("http://a.example/2"));
        assertEquals(java.util.Collections.singletonMap("User-Agent", "qplayer"), downgrade);

        @SuppressWarnings("unchecked")
        java.util.Map<String, String> same = (java.util.Map<String, String>) method.invoke(
                null, headers, new URL("https://a.example/1"), new URL("https://a.example/2"));
        assertEquals(headers, same);
    }
}
