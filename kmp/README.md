# QPlayer KMP

QPlayer's Kotlin Multiplatform build: Compose Multiplatform with miuix on Android and
desktop, iOS targets declared. The player core, lyric renderers and both apps are
modules of this one Gradle build.

| Module | Content |
| --- | --- |
| `core` | Platform-neutral Java player logic (controller, sources, Rhino plugins, library, storage, i18n). No UI or Skia dependency; hosts install `CoverScaler`, `LyricFontHost`, credential, audio and metadata implementations. |
| `lyrics` | Lyric page renderers on Skiko's `org.jetbrains.skia`: row renderer, fluid backdrop, liquid glass, Tempera. Desktop JVM only, not yet wired into a screen. |
| `shared` | `commonMain`: miuix UI (queue page, MiniPlayer) and the `PlayerBridge` contract. `jvmShared`: `ControllerBridge`, which exposes `PlayerController` as a `StateFlow`. Android and desktop depend on `jvmShared`; the iOS targets do not. |
| `desktopApp` | Nucleus Tao window, ComposeNativeTray menu, jaudiotagger metadata reader, OS credential stores (Secret Service, Keychain, DPAPI), Skiko cover scaler and cover colour extractor, local library scan and folder watch, OS media controls (MPRIS, SMTC, MediaPlayer), single-instance guard, rolling log file, in-app updates. Ships as a GraalVM native image. |
| `desktopAudio` | Desktop playback: the Java MP3/AAC/FLAC/WAV decoders, Vorbis through stb_vorbis, and a miniaudio output (`src/main/native`, vendored miniaudio 0.11.26) behind a small JNI library. CMake builds it for the host OS during the Gradle build. |
| `androidApp` | Media3 ExoPlayer backend, `MediaMetadataRetriever` tags, Android Keystore credential protection, Bitmap cover scaler. Installs as `dev.t1m3.qplayer.kmp`. |

Versions are pinned in `gradle/libs.versions.toml`.

## Prerequisites

Use JDK 21 and set `ANDROID_HOME` for the Android build. The desktop build needs
CMake and a C compiler for the native audio library.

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

The desktop app runs AWT headless. Compose 1.12 still posts work to AWT's event
queue even under Tao, but headless AWT needs no X server: the app runs on pure
Wayland, and Linux native images ship only `libawt`, `libawt_headless`, `libjava`
and `libjvm` from the AWT set. The tray icon is a prebuilt PNG/ICO under
`desktopApp/src/main/resources/tray`.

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
