# QPlayer

Reply to the user in Chinese.

QPlayer is a cross-platform music player built with Kotlin Multiplatform and Compose
Multiplatform (miuix components). Everything lives in the Gradle build under `kmp/`:

| Module | Content |
| --- | --- |
| `core` | Platform-neutral Java player logic: `PlayerController`, sources and plugins (Rhino), library, storage, i18n. No UI, rendering or Skia dependency; dexed into Android. |
| `lyrics` | Lyric page renderers (row renderer, fluid backdrop, liquid glass, Tempera) on Skiko's `org.jetbrains.skia`. Desktop JVM only. |
| `shared` | Compose UI. `commonMain` holds the screens and the `PlayerBridge` contract. `jvmShared` holds `ControllerBridge`, which exposes `PlayerController` as a `StateFlow`. |
| `desktopApp` | Nucleus Tao window, tray, metadata reader and OS credential stores; ships as a GraalVM native image. |
| `desktopAudio` | Java decoders feeding a miniaudio output through a JNI library built by CMake. |
| `androidApp` | Media3 backend, Android metadata and keystore integration. |

The QML engine (qml4j) and the legacy QML hosts are gone. `docs/miuix-ui.md` still
describes the QML version's design; reimplement that design in Compose, not its
QML mechanics.

## Repository

- `upstream` (`TIMER-err/qplayer`) is authoritative; `origin` is a personal fork.
- Fetch `upstream` before pushing. A force push requires fresh explicit approval.
- Never print or persist remote URLs containing credentials; redact them first.

## Build

Use JDK 21, CMake and a C compiler; set `ANDROID_HOME` for Android. Do not commit
machine-specific paths. Run from `kmp/`:

```sh
./gradlew :core:test :lyrics:test :desktopAudio:test
./gradlew :desktopApp:run -Pqplayer.dataDir=/tmp/qplayer-dev   # isolated profile
./gradlew :desktopApp:createGraalvmNativeDistributable          # native image
./gradlew :androidApp:assembleDebug -Dorg.gradle.jvmargs=-Xmx768m
```

On NixOS run desktop builds and the app inside `nix-shell shell.nix`; see
`kmp/README.md` for the native-image linker flags.

## Conventions

- `PlayerController` state is `dev.t1m3.qplayer.reactive.Property`. Mutate and read it
  under `ControllerLock.MONITOR` from the controller's owner thread; UI code reads
  snapshots published by `ControllerBridge`, never the controller directly.
- `commonMain` stays free of JVM APIs. Only `jvmShared` and the app modules may touch
  `core`.
- The core reaches platform services through installable seams (`CoverScaler`,
  `LyricFontHost`, `CredentialKeyProtection`, `AudioBackend`, `MetadataReader`). Hosts
  install them at startup; don't add platform dependencies to `core`.
- Desktop AWT runs headless (Compose still uses its event queue). Don't introduce
  APIs that need an X display, such as AWT windows, the AWT clipboard, or rasterized
  composable tray icons.

## 本地化文本

适用于 `.lang` 文件和 `kmp/core/src/main/resources/lang/*.properties` 中的界面文本。

- 使用简洁、正式、完整的表达，不用缩写、简称或省字来压缩文案。同一功能在标签、设置和提示中使用同一个名称。
- 设置说明优先写清开启或关闭后的实际效果。仅在影响使用时补充前置权限、平台限制、重启要求或其他适用条件。不要重复标题，也不要说明内部实现。
- 短提示直接写明结果或下一步，如「已关闭屏幕常亮」。避免括注，不加句末句号，不用分号。必要的并列使用自然的逗号或换行。
- 只修改不符合规范或与实际行为不符的文本，不批量改写其余内容。同步相关语言版本，保留资源键、`{0}` 等格式参数和必要的转义。

## Native desktop and verification

The desktop distribution is a native executable, not a bundled JVM. Nucleus
generates reachability metadata; extend the module `reachability-metadata.json`
files for new JNI or resource entry points instead of editing generated files under
`build`. Exercise changed behavior in the running app (JVM and native image);
compilation and tests alone are not runtime proof. State hardware verification limits.

## Releases

`.github/workflows/release.yml` still builds the retired Maven/QML artifacts and must
be rewritten for the KMP modules before the first KMP release. Release notes are
Chinese, with `### 新功能`, `### 优化` and `### 修复` sections followed by a
`Full Changelog` compare link; update release text through the GitHub API.
