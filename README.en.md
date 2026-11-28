<p align="center">
  <img src="docs/icon.png" width="128" alt="QPlayer icon">
</p>

<h1 align="center">QPlayer</h1>

<p align="center">
  <a href="README.md">简体中文</a> · <b>English</b>
</p>

<p align="center">
  <b>An extensible cross-platform music player built with Compose Multiplatform</b><br>
  UI built from <a href="https://github.com/compose-miuix-ui/miuix">Miuix</a> components
</p>

<p align="center">
  <img src="https://img.shields.io/badge/platform-Android%2026%2B%20%C2%B7%20Desktop-A4C639" alt="Android 26+ · Desktop">
  <img src="https://img.shields.io/badge/UI-Compose%20Multiplatform%20%2F%20Miuix-7C6CF0" alt="Compose Multiplatform / Miuix">
  <img src="https://img.shields.io/badge/Kotlin-Multiplatform-465BA6" alt="Kotlin Multiplatform">
  <a href="https://appimage.github.io/QPlayer/"><img src="https://img.shields.io/badge/AppImage-listed-2F7ED8?logo=appimage&amp;logoColor=white" alt="Listed in the AppImage application directory"></a>
  <a href="LICENSE.md"><img src="https://img.shields.io/badge/license-Apache--2.0-blue" alt="Apache-2.0"></a>
</p>

---

<p align="center">
  <img src="docs/screenshots/platform-showcase.png" width="100%" alt="QPlayer's recommendations, settings, and lyrics UI on phone, tablet, and desktop">
</p>
<p align="center">
  <sub>Phone recommendations · Tablet settings · Desktop lyrics</sub>
</p>
<p align="center">
  <img src="docs/screenshots/platform-showcase-2.png" width="100%" alt="QPlayer's recommendations, settings, and lyrics UI on desktop, tablet, and phone">
</p>
<p align="center">
  <sub>Desktop recommendations · Tablet settings · Phone lyrics</sub>
</p>

The UI is written with Compose Multiplatform and Miuix components; Android and desktop
share the same UI code and the same `core` playback logic. The lyric-page body
(per-syllable scrolling, fluid backdrop) is drawn directly with Skia. The desktop app
ships as a GraalVM native image and needs no Java installation.

<a href="https://www.star-history.com/?repos=TIMER-err%2Fqplayer&type=date&legend=top-left">
 <picture>
   <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/chart?repos=TIMER-err/qplayer&type=date&theme=dark&legend=top-left&sealed_token=pvVKTlOWl7Lak9qFpFBXwrZXczfPyNb2ZD6ZbfiJY2us9fPe7ck5CffvPIOKcTPhT9B6J92c16ce9UrxUIJ-hwpT4WlDEdPJJ5MFvDSvK9CTG1wry56KYPc0OyDhCujlPX35c-dFPj9xU7IqhAEkH6Xz3Q13--zsYmcC_WLSYtiPKr_Et0O9x5sj-mZr" />
   <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/chart?repos=TIMER-err/qplayer&type=date&legend=top-left&sealed_token=pvVKTlOWl7Lak9qFpFBXwrZXczfPyNb2ZD6ZbfiJY2us9fPe7ck5CffvPIOKcTPhT9B6J92c16ce9UrxUIJ-hwpT4WlDEdPJJ5MFvDSvK9CTG1wry56KYPc0OyDhCujlPX35c-dFPj9xU7IqhAEkH6Xz3Q13--zsYmcC_WLSYtiPKr_Et0O9x5sj-mZr" />
   <img alt="Star History Chart" src="https://api.star-history.com/chart?repos=TIMER-err/qplayer&type=date&legend=top-left&sealed_token=pvVKTlOWl7Lak9qFpFBXwrZXczfPyNb2ZD6ZbfiJY2us9fPe7ck5CffvPIOKcTPhT9B6J92c16ce9UrxUIJ-hwpT4WlDEdPJJ5MFvDSvK9CTG1wry56KYPc0OyDhCujlPX35c-dFPj9xU7IqhAEkH6Xz3Q13--zsYmcC_WLSYtiPKr_Et0O9x5sj-mZr" />
 </picture>
</a>

## Sponsors

<p align="center">
  Thank you to everyone supporting the continued development of QPlayer.<br><br>
  <a href="https://ifdian.net/a/TIMER_err"><img src="https://img.shields.io/badge/Afdian-Sponsor%20QPlayer-946CE6?style=for-the-badge&amp;logo=afdian&amp;logoColor=white" width="300" alt="Sponsor QPlayer on Afdian"></a><br><br>
  <a href="https://ifdian.net/a/TIMER_err"><img src="https://raw.githubusercontent.com/TIMER-err/qplayer/out/sponsor/afdian-sponsor.svg" width="180" alt="Afdian sponsors"></a>
</p>

## Features

- Local library, playback queue, repeat, shuffle and sleep timer.
- Syllable-synced lyrics, translations, romanization and fluid backgrounds; [Lyricon](https://github.com/tomakino/lyricon) support on Android.
- Immersive, artwork-first interface for phones, tablets and desktops, with interface scaling, light/dark themes, dynamic color and optional liquid glass.
- Desktop tray and system media controls; Android lockscreen, notification and Bluetooth controls.
- Plugins for online sources, search, playlists and accounts.

QPlayer includes no online music source. Without a source plugin, it is a local player. Plugin permissions require user approval at installation.

## Download

Get the Android APK or a desktop package from [Releases](https://github.com/TIMER-err/qplayer/releases). Desktop packages require no Java installation.

## Development

All modules are one Gradle build under `kmp/`:

| Module | Purpose |
|---|---|
| `core/` | Platform-neutral playback logic, plugins, library and storage |
| `lyrics/` | Lyric page renderers (per-syllable lyrics, fluid backdrop, liquid glass, Tempera) |
| `shared/` | Shared Compose UI |
| `desktopApp/` | Desktop app and native packaging |
| `desktopAudio/` | Desktop decoders and miniaudio output |
| `androidApp/` | Android app |

### Build and run

Requires JDK 21, CMake and a C compiler, plus the Android SDK for Android builds. From `kmp/`:

```sh
./gradlew :androidApp:assembleDebug                    # Android APK
./gradlew :desktopApp:run                              # desktop on the JVM
./gradlew :desktopApp:createGraalvmNativeDistributable # desktop native image
```

See [kmp/README.md](kmp/README.md) for NixOS and native-image linker details.

### Documentation

- [Plugin development](docs/plugins.md) · [Plugin template](https://github.com/TIMER-err/qplayer-plugin-template)
- [Plugin permissions and security](docs/plugin-security.md)
- [Interface design](docs/miuix-ui.md)

Login credentials are encrypted, preferably using the system credential store, with an explicit local-key fallback when unavailable. This protects files at rest, not against same-user malware, root/administrator access or live-memory reads. See the security model for details.

### Releasing

The KMP release pipeline is not done yet: `.github/workflows/release.yml` still targets the retired QML build and must be rewritten before the first KMP release.

## Credits

- [Compose Multiplatform](https://github.com/JetBrains/compose-multiplatform) and [Skiko](https://github.com/JetBrains/skiko) — the UI framework and Skia binding; the lyric renderers draw through Skiko directly.
- [Miuix](https://github.com/compose-miuix-ui/miuix) — the Compose Miuix component library.
- [Nucleus](https://github.com/NucleusFramework/Nucleus) — desktop windowing, tray and GraalVM native packaging.
- [miniaudio](https://github.com/mackron/miniaudio) — desktop audio output.
- [SPlayer](https://github.com/imsyy/SPlayer) — visual and implementation reference for the fluid lyrics backdrop.
- [AMLL](https://github.com/amll-dev/amll-player) — design reference for Apple Music-style lyrics and fluid backdrops.
- Icons are Material Symbols Rounded.

> QPlayer provides no online source and no copyrighted media. Plugin authors and
> users are responsible for service terms and local law.

## License

[Apache License 2.0](LICENSE.md).
