# Build and maintain QPlayer

This Gradle build contains the Android and desktop apps. See the
[UI guide](../docs/miuix-ui.md) for layout and interaction conventions.

| Module | Content |
| --- | --- |
| `core` | Platform-neutral Java player logic (controller, sources, Rhino plugins, library, storage, i18n). No UI or Skia dependency; hosts install `CoverScaler`, `LyricFontHost`, credential, audio and metadata implementations. |
| `lyrics` | Desktop Skiko renderers for the floating lyrics window and Tempera. |
| `tempera` | Shared Java engine for the Tempera scene, timing and layout; each host supplies its canvas, fonts and images. |
| `shared` | `commonMain`: Compose UI and the `PlayerBridge` contract. `jvmShared`: the controller bridge and one lyric scene for the Android and desktop apps. |
| `desktopApp` | Desktop host, native packaging, system media controls, credential stores and updates. |
| `desktopAudio` | FFmpeg for local files, progressive decoders for HTTP, and miniaudio for output. |
| `androidApp` | Android host, Media3 playback, and Android Keystore. Release builds use `dev.t1m3.qplayer`; debug builds use `dev.t1m3.qplayer.kmp`. |

Versions are pinned in `gradle/libs.versions.toml`.

## Prerequisites

Use JDK 21 and set `ANDROID_HOME` for the Android build. The desktop build needs
CMake and C/C++ compilers for the audio and WebView libraries. See the
[WebView build requirements](desktopApp/native/webview/NOTICE).
FFmpeg needs Bash, GNU make and NASM on x86-64. On Windows, start from a Visual
Studio x64 developer shell with MSYS2 installed. FFmpeg uses MSVC to build the
DLLs; MSYS2 supplies Bash and GNU make, not the MinGW toolchain. Set
`QPLAYER_MSYS2_ROOT` if MSYS2 is not at `C:\msys64`. CMake downloads the pinned
FFmpeg source archive and checks its SHA-256 checksum before building.

macOS native releases use Xcode 26. The native linker writes the runpath and
omits local symbols before Nucleus sets the SDK version and signs the bundle.

Initialize the desktop WebView and miniaudio submodules from the repository root:

```sh
git submodule update --init
```

## Build and run

Run from `kmp/`:

```sh
# Tests
./gradlew :core:test :lyrics:test :desktopAudio:test
# Desktop on the JVM; -Pqplayer.dataDir uses an isolated profile instead of ~/.qplayer
./gradlew :desktopApp:run -Pqplayer.dataDir=/tmp/qplayer-kmp
# Desktop native image (set GRAALVM_HOME, otherwise Nucleus downloads GraalVM CE);
# output: desktopApp/build/compose/binaries/main/graalvm-app/QPlayer/qplayer
./gradlew :desktopApp:createGraalvmNativeDistributable
./gradlew :desktopApp:packageGraalvmNativeDistributionForCurrentOS
# Android
./gradlew :androidApp:assembleDebug
```

To package Windows, build the native app folder first. Compile
[`qplayer.iss`](desktopApp/windows/qplayer.iss) with Inno Setup 6 and
`/DAppVersion=<version>`. Linux and macOS use the Gradle packaging tasks.

Song rows can supply only the primary artist. The artist action uses the
provider's `songDetails` capability to fill missing credits before opening the
same picker used by the lyric page.

Android starts automatic update and catalog checks after the first app frame
and waits for window focus before requesting startup permissions. While offline,
the home page can still show cached recommendations if optional lists are absent.

The plugin update dialog lists every available update together. Update All
queues them in order and asks for permission confirmation for each plugin.
Skipping one plugin does not stop the other updates.

The local library queues the displayed rows in their current order. An active
folder or artist filter also limits Play All and Shuffle.
The playlist card's press animation does not move its context menu anchor.

Desktop local files use FFmpeg. HTTP sources and their in-progress caches keep
the existing progressive decoders. The release includes the matching FFmpeg
source and build recipe; see [FFmpeg-NOTICE](desktopAudio/src/main/native/FFmpeg-NOTICE.txt).

## Release

[Release](../.github/workflows/release.yml) runs on a version tag push or when
started manually. For a manual run, choose `all` or one platform. Manual runs
upload Actions artifacts without publishing. A tag push creates a release draft.
The workflow publishes it only after all platform builds pass and all packages
are available. Prerelease tags, such as `v3.0.0-rc1`, do not become Latest.

For release notes, use `### 新功能`, `### 优化`, and `### 修复`, followed by the
`Full Changelog` compare link.

| Platform | Release assets for `v3.0.0` |
|---|---|
| Android | `QPlayer-3.0.0-android-universal.apk` |
| Linux x64 | `QPlayer-3.0.0-linux-x64.AppImage`, `QPlayer-3.0.0-linux-x64.deb` |
| Windows x64 | `QPlayer-3.0.0-windows-x64-portable.zip`, `QPlayer-3.0.0-windows-x64-setup.exe` |
| macOS arm64 | `QPlayer-3.0.0-macos-arm64.dmg` |

Untagged builds use `dev-<short commit SHA>` in place of the version. Keep
`setup.exe`, `.AppImage`, `.dmg`, and `.apk` as suffixes: released clients use
them to find update files. Publish only one asset matching each updater.

The universal APK contains `arm64-v8a`, `armeabi-v7a`, `x86`, and `x86_64`.
The workflow checks the APK contents against that list before signing.
The updater checks the versioned filename for the release version, platform,
architecture, and package format. It also recognizes the published legacy
names. When no compatible asset exists, it opens the release page instead.

Windows Setup keeps the `v2.x` Inno Setup application ID. It reuses the last
installation directory, including custom paths, and keeps the application data.
A separate RC1 NSIS installation is not removed by Setup.

The Android build uses the `QPLAYER_KEYSTORE_BASE64`, `QPLAYER_STORE_PASSWORD`,
`QPLAYER_KEY_ALIAS`, and `QPLAYER_KEY_PASSWORD` Actions secrets for signing.
The workflow rejects any signed APK that does not use the certificate from
the published `v2.3.1` APK.

## Runtime notes

The desktop app runs AWT headless. Compose uses AWT's event queue, but the app
runs on Wayland without XWayland. The tray icon is an existing PNG/ICO under
`desktopApp/src/main/resources/tray`.

Linux packages use the [QPlayer logo](../docs/icon.png). Windows Setup and its
shortcuts use the multi-size ICO from the tray resources.

Linux native packages resolve Skiko from the executable's `lib/` directory
before loading fonts. To verify a package, launch the installed DEB command
and the original AppImage from a directory outside the installation.

Keep the Linux native-image `libjava.so` and `libjvm.so` link shims unchanged
when packaging. Rewriting their ELF segments can prevent AWT from loading in
both AppImage and Debian packages.

Desktop web sign-in uses [webview/webview](https://github.com/webview/webview).
Plugin scripts run in a separate private session. The app can run without the
WebView runtime, but web sign-in and scripts require it. On Linux, install the
WebKitGTK ABI used at build time and a GIO TLS backend.

The Android lyric overlay and Miuix must use the same MaterialKolor version.
Update both together. Release builds verify that the APK includes the
Material Symbols font.
The overlay samples playback off the UI thread and draws at display vsync.
It falls back to a timer if the OS stops delivering vsync in the background.

### NixOS

On NixOS, run the desktop app, JVM or native, inside `nix-shell shell.nix`. Tao
loads `libEGL`, `libwayland-egl` and GTK with `dlopen`, and NixOS has no global
library directory. Without that shell the window fails with `Failed to create EGL
context`. The native build there needs a linker path for zlib, `patchelf` and CMake:

```sh
nix-shell -p gcc zlib pkg-config patchelf cmake --run \
  './gradlew :desktopApp:createGraalvmNativeDistributable -Pqplayer.nativeLibraryPath=$(pkg-config --variable=libdir zlib)'
```
