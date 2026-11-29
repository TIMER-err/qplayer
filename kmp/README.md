# QPlayer KMP

QPlayer's Kotlin Multiplatform build: Compose Multiplatform with miuix on Android and
desktop, iOS targets declared. The player core, lyric renderers and both apps are
modules of this one Gradle build.

| Module | Content |
| --- | --- |
| `core` | Platform-neutral Java player logic (controller, sources, Rhino plugins, library, storage, i18n). No UI or Skia dependency; hosts install `CoverScaler`, `LyricFontHost`, credential, audio and metadata implementations. |
| `lyrics` | Desktop Skiko support for the floating lyrics window and Tempera. |
| `shared` | `commonMain`: Compose UI and the `PlayerBridge` contract. `jvmShared`: the controller bridge and one lyric scene for the Android and desktop apps. |
| `desktopApp` | Nucleus Tao window, ComposeNativeTray menu, jaudiotagger metadata reader, OS credential stores (Secret Service, Keychain, DPAPI), Skiko cover scaler and cover colour extractor, local library scan and folder watch, OS media controls (MPRIS, SMTC, MediaPlayer), single-instance guard, rolling log file, in-app updates. Ships as a GraalVM native image. |
| `desktopAudio` | Desktop playback: the Java MP3/AAC/FLAC/WAV decoders, Vorbis through stb_vorbis, and a miniaudio output (`src/main/native`, vendored miniaudio 0.11.26) behind a small JNI library. CMake builds it for the host OS during the Gradle build. |
| `androidApp` | Media3 ExoPlayer backend, `MediaMetadataRetriever` tags, Android Keystore credential protection, Bitmap cover scaler. The release retains `dev.t1m3.qplayer`. Local debug builds use `dev.t1m3.qplayer.kmp`. |

Versions are pinned in `gradle/libs.versions.toml`.

## Prerequisites

Use JDK 21 and set `ANDROID_HOME` for the Android build. The desktop build needs
CMake and C/C++ compilers for the audio and WebView libraries. See the
[WebView build requirements](desktopApp/native/webview/NOTICE).

Initialize the desktop WebView dependency from the repository root:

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

[Release](../.github/workflows/release.yml) builds only on a version tag push or
when run manually. Manual runs build the selected platform and upload artifacts
without publishing a release. Tag pushes publish only after all builds pass.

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

Verify Windows installer migration from Inno Setup to NSIS before publishing
the first stable KMP release.

The Android build uses the `QPLAYER_KEYSTORE_BASE64`, `QPLAYER_STORE_PASSWORD`,
`QPLAYER_KEY_ALIAS`, and `QPLAYER_KEY_PASSWORD` Actions secrets for signing.
The workflow rejects any signed APK that does not use the certificate from
the published `v2.3.1` APK.
The Android lyric overlay uses the same MaterialKolor version as miuix.
Update the Android dependency pin when updating miuix.

The desktop app runs AWT headless. Compose 1.12 still posts work to AWT's event
queue even under Tao, but headless AWT needs no X server: the app runs on pure
Wayland, and Linux native images ship only `libawt`, `libawt_headless`, `libjava`
and `libjvm` from the AWT set. The tray icon is a prebuilt PNG/ICO under
`desktopApp/src/main/resources/tray`.

Desktop web sign-in uses [webview/webview](https://github.com/webview/webview).
Plugin web scripts run in hidden sessions and do not share sign-in cookies.
On Linux, OAuth login popups open in separate windows and share the sign-in session.
On Linux, the WebView uses Tao's GTK event loop on Wayland or X11. Wayland
does not need XWayland. The app can run without WebKitGTK, but web sign-in
and plugin web scripts need the WebKitGTK runtime and a GIO TLS backend.

The navigation and playback bars use miuix 0.9.4, matching SukiSU-Nova's
manager. `miuix-blur` renders their lightly blurred, tinted, refractive backdrop.
Pressing the bottom bar lifts its selection capsule. Drag it between tabs and
release to select the nearest tab. The capsule settles before shrinking.
Compact glass mode shows a thin progress ring. When loading ends, the rotating
arc settles into the current playback position instead of jumping.

On Android, **Appearance → Interface scale** changes the in-app density and
cover resolution on slider release. System font scaling and physical safe-area
insets remain in effect.
The Android release workflow also checks that the APK contains the shared
Material Symbols font. Without it, icon ligatures appear as text.

Android and desktop draw now-playing lyrics with one scene. The renderer shapes
complete lines, leaves room for measured translation and romaji line heights,
then applies the sweep across the entire shaped row. Playback
samples correct animation speed without moving the sweep backward. The scene
prepares cover textures before opening and caches upcoming lyric textures in
the background as the song plays.

On desktop, **X** or **Esc** closes Tempera. The artwork and its controls fade
out together, even when playback is paused.

On NixOS, run the desktop app, JVM or native, inside `nix-shell shell.nix`. Tao
loads `libEGL`, `libwayland-egl` and GTK with `dlopen`, and NixOS has no global
library directory. Without that shell the window fails with `Failed to create EGL
context`. The native build there needs a linker path for zlib, `patchelf` and CMake:

```sh
nix-shell -p gcc zlib pkg-config patchelf cmake --run \
  './gradlew :desktopApp:createGraalvmNativeDistributable -Pqplayer.nativeLibraryPath=$(pkg-config --variable=libdir zlib)'
```

iOS targets compile only on macOS. They have no player backend yet: the Java
core must first move to `commonMain`.
