package dev.t1m3.qplayer.bridge;

import java.util.Locale;

/** The release package format and architecture this installation can use. */
public final class UpdateTarget {
    private static final String PREFIX = "QPlayer-";
    private static final UpdateTarget UNSUPPORTED = new UpdateTarget("", null);

    private final String suffix;
    private final String legacyAsset;

    private UpdateTarget(String suffix, String legacyAsset) {
        this.suffix = suffix;
        this.legacyAsset = legacyAsset;
    }

    public static UpdateTarget desktop(String osName, String osArch, boolean appImage) {
        String arch = switch (osArch.toLowerCase(Locale.ROOT)) {
            case "amd64", "x86_64", "x64" -> "x64";
            case "aarch64", "arm64" -> "arm64";
            default -> "";
        };
        if (arch.isEmpty()) return UNSUPPORTED;
        String os = osName.toLowerCase(Locale.ROOT);
        String suffix;
        if (os.startsWith("windows")) {
            suffix = "-windows-" + arch + "-setup.exe";
        } else if (os.startsWith("mac") || os.equals("darwin")) {
            suffix = "-macos-" + arch + ".dmg";
        } else if (os.startsWith("linux")) {
            suffix = "-linux-" + arch + (appImage ? ".AppImage" : ".deb");
        } else {
            return UNSUPPORTED;
        }
        String legacyAsset = switch (suffix) {
            case "-windows-x64-setup.exe" -> "QPlayer-windows-x64-setup.exe";
            case "-macos-arm64.dmg" -> "QPlayer-macos-arm64.dmg";
            case "-linux-x64.AppImage" -> "QPlayer-linux-x64.AppImage";
            default -> null;
        };
        return new UpdateTarget(suffix, legacyAsset);
    }

    public static UpdateTarget android(String[] supportedAbis) {
        boolean universal = false;
        boolean arm64 = false;
        for (String abi : supportedAbis) {
            // The release workflow verifies that its universal APK contains these four ABIs.
            switch (abi) {
                case "arm64-v8a" -> { universal = true; arm64 = true; }
                case "armeabi-v7a", "x86", "x86_64" -> universal = true;
                default -> { }
            }
        }
        // Older QPlayer-android.apk releases only packaged arm64-v8a.
        return universal ? new UpdateTarget("-android-universal.apk", arm64 ? "QPlayer-android.apk" : null)
                : UNSUPPORTED;
    }

    boolean matches(String version, String assetName) {
        return !suffix.isEmpty()
                && (assetName.equals(legacyAsset)
                        || (assetName.length() == PREFIX.length() + version.length() + suffix.length()
                                && assetName.startsWith(PREFIX)
                                && assetName.startsWith(version, PREFIX.length())
                                && assetName.endsWith(suffix)));
    }
}
