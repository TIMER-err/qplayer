package dev.t1m3.qplayer.bridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ReleaseUpdateCheckerTest {
    private static final String RELEASE_API =
            "https://api.github.com/repos/TIMER-err/qplayer/releases/latest";
    private static final String MIRRORED_API = "https://gh-proxy.com/" + RELEASE_API;
    private static final String RELEASE_PAGE =
            "https://github.com/TIMER-err/qplayer/releases/tag/v1.9.3";

    @Test
    public void aHigherPatchReleaseIsNewer() {
        assertTrue(ReleaseUpdateChecker.isNewer("1.8.1", "1.8.0"));
        assertTrue(ReleaseUpdateChecker.isNewer("1.9.0", "1.8.22"));
        assertFalse(ReleaseUpdateChecker.isNewer("1.8.1", "1.8.1"));
        assertFalse(ReleaseUpdateChecker.isNewer("1.8.0", "1.8.1"));
    }

    @Test
    public void debugAndPerfSuffixesAreBuildVariantsNotPrereleases() {
        for (String suffix : new String[]{"-debug", "-perf"}) {
            assertTrue(ReleaseUpdateChecker.isNewer("1.8.1", "1.8.0" + suffix));
            assertFalse(ReleaseUpdateChecker.isNewer("1.8.0", "1.8.0" + suffix));
            assertFalse(ReleaseUpdateChecker.isNewer("1.8.0" + suffix, "1.8.0"));
            assertFalse(ReleaseUpdateChecker.isNewer("1.8.0-rc.2", "1.8.0" + suffix));
            assertTrue(ReleaseUpdateChecker.isNewer("1.8.0", "1.8.0-rc.2" + suffix));
            assertFalse(ReleaseUpdateChecker.isNewer("1.8.0-rc.2", "1.8.0-rc.2" + suffix));
        }
    }

    @Test
    public void stableReleaseIsNewerThanTheSameNumberRc() {
        assertTrue(ReleaseUpdateChecker.isNewer("1.9.3", "1.9.3-rc.2"));
        assertFalse(ReleaseUpdateChecker.isNewer("1.9.3-rc.2", "1.9.3"));
        assertTrue(ReleaseUpdateChecker.isNewer("1.9.4", "1.9.3-rc.2"));
        assertFalse(ReleaseUpdateChecker.isNewer("1.9.2", "1.9.3-rc.2"));
    }

    @Test
    public void prereleaseIdentifiersUseSemverPrecedence() {
        String[] versions = {"1.0.0-alpha", "1.0.0-alpha.1", "1.0.0-alpha.beta",
                "1.0.0-beta", "1.0.0-beta.2", "1.0.0-beta.11", "1.0.0-rc.1", "1.0.0"};
        for (int i = 1; i < versions.length; i++) {
            assertTrue(ReleaseUpdateChecker.isNewer(versions[i], versions[i - 1]));
            assertFalse(ReleaseUpdateChecker.isNewer(versions[i - 1], versions[i]));
            assertFalse(ReleaseUpdateChecker.isNewer(versions[i], versions[i]));
        }
        assertTrue(ReleaseUpdateChecker.isNewer("1.9.3-rc.10", "1.9.3-rc.2"));
        assertTrue(ReleaseUpdateChecker.isNewer(
                "1.9.3-rc.100000000000000000000", "1.9.3-rc.99999999999999999999"));
        assertTrue(ReleaseUpdateChecker.isNewer("1.9.4-alpha", "1.9.3"));
    }

    @Test
    public void buildMetadataDoesNotAffectPrecedence() {
        assertFalse(ReleaseUpdateChecker.isNewer("1.9.3+release.1", "1.9.3+local.2"));
        assertFalse(ReleaseUpdateChecker.isNewer("1.9.3-rc.2+release", "1.9.3-rc.2+local"));
        assertFalse(ReleaseUpdateChecker.isNewer("1.9.3", "1.9.3-debug+local"));
        assertTrue(ReleaseUpdateChecker.isNewer("1.9.3+release", "1.9.3-rc.2-perf+local"));
    }

    @Test
    public void emptyVersionsAreNeverNewer() {
        assertFalse(ReleaseUpdateChecker.isNewer("", "1.8.0"));
        assertFalse(ReleaseUpdateChecker.isNewer("1.8.1", ""));
        assertFalse(ReleaseUpdateChecker.isNewer(null, "1.8.0"));
        assertFalse(ReleaseUpdateChecker.isNewer("1.8.1", null));
    }

    @Test
    public void aReleaseObjectNeedsATag() throws Exception {
        JsonObject obj = ReleaseUpdateChecker.parseReleaseObject(
                "{\"tag_name\":\"v1.8.1\",\"body\":\"notes\"}");
        assertEquals("v1.8.1", obj.get("tag_name").getAsString());
    }

    @Test
    public void proxyHtmlOrEmptyJsonIsNotARelease() {
        assertInvalid("{");
        assertInvalid("[]");
        assertInvalid("{}");
        assertInvalid("{\"tag_name\":\"\"}");
        assertInvalid("{\"tag_name\":null}");
        assertInvalid("{\"tag_name\":{}}");
        assertInvalid("<html>not json</html>");
    }

    @Test
    public void stableUpdateFromRcContainsNotesAndTheCompatibleApk() throws Exception {
        String name = "QPlayer-1.9.3-android-universal.apk";
        String url = assetUrl(name);
        ReleaseUpdateChecker checker = new ReleaseUpdateChecker(ignored -> release(assets(
                "QPlayer-1.9.3-android-arm64-v8a.apk", "misc.apk", name)));

        ReleaseUpdateChecker.Update update = checker.check("1.9.3-rc.2", true,
                UpdateTarget.android(new String[]{"x86_64"}))
                .orElseThrow(() -> new AssertionError("expected update"));

        assertEquals("1.9.3", update.version());
        assertEquals("release notes", update.notes());
        assertEquals(url, update.assetUrl());
        assertEquals(url, update.browserUrl());
    }

    @Test
    public void windowsSilentInstallAuthenticatesExactAssetUsingDirectGitHubMetadata() throws Exception {
        String name = "QPlayer-3.1.1-windows-x64-setup.exe";
        String url = "https://github.com/TIMER-err/qplayer/releases/download/v3.1.1/" + name;
        String sha256 = "a1".repeat(32);
        var asset = windowsAsset(name, url);
        asset.addProperty("digest", "sha256:" + sha256);
        ReleaseUpdateChecker checker = new ReleaseUpdateChecker(requestUrl -> {
            assertEquals(RELEASE_API, requestUrl);
            return windowsRelease("v3.1.1", asset);
        });

        assertEquals(new ReleaseUpdateChecker.VerifiedWindowsInstaller(url, sha256),
                checker.verifyWindowsInstaller("3.1.1", url).orElseThrow());
        assertFalse(checker.verifyWindowsInstaller("3.1.0", url).isPresent());
        assertFalse(checker.verifyWindowsInstaller("3.1.1", url.replace("setup.exe", "portable.zip")).isPresent());
        assertFalse(checker.verifyWindowsInstaller("3.1.1", url.replace("x64", "arm64")).isPresent());
        assertFalse(checker.verifyWindowsInstaller("3.1.1", url.replace("github.com", "example.invalid")).isPresent());
        assertFalse(ReleaseUpdateChecker.offersWindowsSilentInstall("3.0.0", url.replace("3.1.1", "3.0.0")));
    }

    @Test
    public void absentOrUntrustedWindowsDigestLeavesTheManualInstallerAvailable() throws Exception {
        String name = "QPlayer-3.1.1-windows-x64-setup.exe";
        String url = "https://github.com/TIMER-err/qplayer/releases/download/v3.1.1/" + name;
        var asset = windowsAsset(name, url);
        ReleaseUpdateChecker checker = new ReleaseUpdateChecker(requestUrl -> windowsRelease("v3.1.1", asset));
        var target = UpdateTarget.desktop("Windows 11", "amd64", false);

        assertFalse(checker.verifyWindowsInstaller("3.1.1", url).isPresent());
        assertEquals(url, checker.check("3.1.0", true, target).orElseThrow().assetUrl());
        asset.addProperty("digest", "md5:" + "a1".repeat(32));
        assertFalse(checker.verifyWindowsInstaller("3.1.1", url).isPresent());
        asset.addProperty("digest", "sha256:" + "a1".repeat(32));
        asset.addProperty("browser_download_url", url + "?changed");
        assertFalse(checker.verifyWindowsInstaller("3.1.1", url).isPresent());

        asset.addProperty("browser_download_url", url);
        ReleaseUpdateChecker changed = new ReleaseUpdateChecker(
                requestUrl -> windowsRelease("v3.1.2", asset));
        assertFalse(changed.verifyWindowsInstaller("3.1.1", url).isPresent());
    }

    private static JsonObject windowsAsset(String name, String url) {
        var asset = new JsonObject();
        asset.addProperty("name", name);
        asset.addProperty("browser_download_url", url);
        asset.addProperty("state", "uploaded");
        return asset;
    }

    private static String windowsRelease(String tag, JsonObject asset) {
        return "{\"tag_name\":\"" + tag + "\",\"assets\":[" + asset + "]}";
    }

    @Test
    public void desktopUsesTheReleaseVersionAndExactPlatformArchitectureAndFormat() throws Exception {
        ReleaseUpdateChecker checker = new ReleaseUpdateChecker(url -> release(assets(
                "QPlayer-1.9.2-linux-x64.AppImage",
                "QPlayer-1.9.3-rc.1-linux-arm64.AppImage",
                "QPlayer-1.9.3-rc.1-linux-x64.deb",
                "QPlayer-1.9.3-rc.1-linux-x64.AppImage",
                "QPlayer-1.9.3-rc.1-windows-x64-portable.zip",
                "QPlayer-1.9.3-rc.1-windows-arm64-setup.exe",
                "QPlayer-1.9.3-rc.1-windows-x64.exe",
                "QPlayer-1.9.3-rc.1-windows-x64-setup.exe",
                "QPlayer-1.9.3-rc.1-macos-x64.dmg",
                "QPlayer-1.9.3-rc.1-macos-arm64.dmg")).replace("v1.9.3", "v1.9.3-rc.1"));

        assertAsset(checker, UpdateTarget.desktop("Linux", "amd64", true), "QPlayer-1.9.3-rc.1-linux-x64.AppImage");
        assertAsset(checker, UpdateTarget.desktop("Linux", "x86_64", false), "QPlayer-1.9.3-rc.1-linux-x64.deb");
        assertAsset(checker, UpdateTarget.desktop("Windows 11", "amd64", false), "QPlayer-1.9.3-rc.1-windows-x64-setup.exe");
        assertAsset(checker, UpdateTarget.desktop("Mac OS X", "aarch64", false), "QPlayer-1.9.3-rc.1-macos-arm64.dmg");
    }

    @Test
    public void historicalAssetsStillMatchTheirOriginalPlatformAndArchitecture() throws Exception {
        ReleaseUpdateChecker checker = new ReleaseUpdateChecker(url -> release(assets(
                "QPlayer-android.apk", "QPlayer-linux-x64.AppImage",
                "QPlayer-windows-x64-setup.exe", "QPlayer-macos-arm64.dmg")));

        assertAsset(checker, UpdateTarget.android(new String[]{"arm64-v8a", "armeabi-v7a"}), "QPlayer-android.apk");
        assertAsset(checker, UpdateTarget.desktop("Linux", "amd64", true), "QPlayer-linux-x64.AppImage");
        assertAsset(checker, UpdateTarget.desktop("Windows 10", "amd64", false), "QPlayer-windows-x64-setup.exe");
        assertAsset(checker, UpdateTarget.desktop("Mac OS X", "arm64", false), "QPlayer-macos-arm64.dmg");

        for (UpdateTarget target : new UpdateTarget[]{
                UpdateTarget.android(new String[]{"x86_64"}),
                UpdateTarget.desktop("Linux", "aarch64", true),
                UpdateTarget.desktop("Mac OS X", "x86_64", false)}) {
            assertBrowserFallback(checker, target);
        }
    }

    @Test
    public void releasePageIsBrowserFallbackWhenHostAssetIsMissing() throws Exception {
        ReleaseUpdateChecker checker = new ReleaseUpdateChecker(url -> release(assets(
                "QPlayer-1.9.3-android-universal.apk", "QPlayer-1.9.3-linux-x64.deb", "unrelated.exe")));

        assertBrowserFallback(checker, UpdateTarget.android(new String[]{"riscv64"}));
        assertBrowserFallback(checker, UpdateTarget.desktop("Linux", "x86_64", true));
        assertBrowserFallback(checker, UpdateTarget.desktop("Linux", "riscv64", false));
        assertBrowserFallback(checker, null);
    }

    @Test
    public void missingPackageUrlDoesNotSelectAnIncompatibleAsset() throws Exception {
        ReleaseUpdateChecker checker = new ReleaseUpdateChecker(url -> release(
                "[{\"name\":\"QPlayer-1.9.3-android-universal.apk\"},"
                        + "{\"name\":\"other.apk\",\"browser_download_url\":\"other\"}]"));

        assertBrowserFallback(checker, UpdateTarget.android(new String[]{"arm64-v8a"}));
    }

    @Test
    public void optionalNotesAndAssetsMayBeMissing() throws Exception {
        ReleaseUpdateChecker checker = new ReleaseUpdateChecker(url ->
                "{\"tag_name\":\"v1.9.3\",\"html_url\":\"" + RELEASE_PAGE + "\"}");

        ReleaseUpdateChecker.Update update = checker.check("1.9.2", false, null)
                .orElseThrow(() -> new AssertionError("expected update"));

        assertEquals("", update.notes());
        assertEquals("", update.assetUrl());
        assertEquals(RELEASE_PAGE, update.browserUrl());
    }

    @Test
    public void alreadyCurrentDoesNotRetryAValidRelease() throws Exception {
        List<String> requested = new ArrayList<>();
        ReleaseUpdateChecker checker = new ReleaseUpdateChecker(url -> {
            requested.add(url);
            return release("[]");
        });

        Optional<ReleaseUpdateChecker.Update> update = checker.check("1.9.3-debug", false,
                UpdateTarget.android(new String[]{"arm64-v8a"}));

        assertFalse(update.isPresent());
        assertEquals(Arrays.asList(RELEASE_API), requested);
    }

    @Test
    public void mirrorFirstFallsBackToDirectForInvalidSuccessfulResponse() throws Exception {
        List<String> requested = new ArrayList<>();
        ReleaseUpdateChecker checker = new ReleaseUpdateChecker(url -> {
            requested.add(url);
            return requested.size() == 1 ? "<html>proxy error</html>" : release("[]");
        });

        assertTrue(checker.check("1.9.2", true, null).isPresent());
        assertEquals(Arrays.asList(MIRRORED_API, RELEASE_API), requested);
    }

    @Test
    public void directFirstFallsBackToMirrorForNetworkFailure() throws Exception {
        List<String> requested = new ArrayList<>();
        ReleaseUpdateChecker checker = new ReleaseUpdateChecker(url -> {
            requested.add(url);
            if (requested.size() == 1) throw new IOException("offline");
            return release("[]");
        });

        assertTrue(checker.check("1.9.2", false, null).isPresent());
        assertEquals(Arrays.asList(RELEASE_API, MIRRORED_API), requested);
    }

    @Test
    public void successfulFirstResponseDoesNotContactFallback() throws Exception {
        List<String> requested = new ArrayList<>();
        ReleaseUpdateChecker checker = new ReleaseUpdateChecker(url -> {
            requested.add(url);
            return release("[]");
        });

        assertTrue(checker.check("1.9.2", true, null).isPresent());
        assertEquals(Arrays.asList(MIRRORED_API), requested);
    }

    @Test
    public void allCandidateFailuresPropagateTheLastFailure() {
        List<String> requested = new ArrayList<>();
        IOException lastFailure = new IOException("mirror unavailable");
        ReleaseUpdateChecker checker = new ReleaseUpdateChecker(url -> {
            requested.add(url);
            if (requested.size() == 1) return "{}";
            throw lastFailure;
        });
        try {
            checker.check("1.9.2", false, null);
            fail("expected failed release lookup");
        } catch (IOException expected) {
            assertTrue(expected == lastFailure);
            assertEquals(Arrays.asList(RELEASE_API, MIRRORED_API), requested);
        }
    }

    @Test
    public void unsetCurrentVersionFailsWithoutNetworkRequest() throws Exception {
        ReleaseUpdateChecker checker = new ReleaseUpdateChecker(url -> {
            fail("must not contact GitHub without the running version");
            return "";
        });
        for (String current : new String[]{null, ""}) {
            try {
                checker.check(current, false, null);
                fail("expected unset current version");
            } catch (IllegalStateException expected) {
                assertEquals("current version is unset", expected.getMessage());
            }
        }
    }

    private static void assertAsset(ReleaseUpdateChecker checker, UpdateTarget target, String name) throws IOException {
        ReleaseUpdateChecker.Update update = checker.check("1.9.2", false, target).orElseThrow();
        assertEquals(assetUrl(name), update.assetUrl());
        assertEquals(assetUrl(name), update.browserUrl());
    }

    private static void assertBrowserFallback(ReleaseUpdateChecker checker, UpdateTarget target) throws IOException {
        ReleaseUpdateChecker.Update update = checker.check("1.9.2", false, target).orElseThrow();
        assertEquals("", update.assetUrl());
        assertEquals(RELEASE_PAGE, update.browserUrl());
    }

    private static String assets(String... names) {
        JsonArray assets = new JsonArray();
        for (String name : names) {
            JsonObject asset = new JsonObject();
            asset.addProperty("name", name);
            asset.addProperty("browser_download_url", assetUrl(name));
            assets.add(asset);
        }
        return assets.toString();
    }

    private static String assetUrl(String name) {
        return "https://downloads.example.invalid/" + name;
    }

    private static String release(String assets) {
        return "{\"tag_name\":\"v1.9.3\",\"body\":\"release notes\",\"html_url\":\""
                + RELEASE_PAGE + "\",\"assets\":" + assets + "}";
    }

    private static void assertInvalid(String json) {
        try {
            ReleaseUpdateChecker.parseReleaseObject(json);
            fail("expected invalid release JSON: " + json);
        } catch (IOException expected) {
            assertFalse(expected.getMessage().isEmpty());
        }
    }
}
