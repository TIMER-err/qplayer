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
  <a href="https://ifdian.net/a/TIMER_err"><img src="https://raw.githubusercontent.com/TIMER-err/qplayer/out/sponsor/afdian-sponsor.svg" width="540" alt="Afdian sponsors"></a>
</p>

## Features

- Local music library, playback queue, repeat, shuffle, and sleep timer.
- Immersive lyrics with syllable highlighting, translations, romanization, and fluid backgrounds. Android supports [Lyricon](https://github.com/tomakino/lyricon).
- Light and dark themes, dynamic colors, interface scaling, and an optional liquid glass effect.
- Desktop tray and system media controls. Android supports lock screen, notification, and Bluetooth controls.
- Plugins for online music sources, search, playlists, and accounts.

QPlayer does not include online music sources. The app asks you to approve plugin permissions during installation.

## Download

Get the package for your platform from [GitHub Releases](https://github.com/TIMER-err/qplayer/releases).

| Platform | Package |
|---|---|
| Android 8.0 or later | Universal APK |
| Windows x64 | `.exe` installer or portable `.zip` |
| Mac with Apple silicon | `.dmg` |
| Linux x64 | `.AppImage` or `.deb` |

## Development

[Build and run](kmp/README.md) · [Plugin development](docs/plugins.md) · [Plugin template](https://github.com/TIMER-err/qplayer-plugin-template) · [Plugin permissions and security](docs/plugin-security.md)

## Credits

- [Compose Multiplatform](https://github.com/JetBrains/compose-multiplatform), [Skiko](https://github.com/JetBrains/skiko), and [Miuix](https://github.com/compose-miuix-ui/miuix): interface and graphics.
- [Nucleus](https://github.com/NucleusFramework/Nucleus): desktop windows, tray, and packaging.
- [webview/webview](https://github.com/webview/webview): desktop web sign-in and plugin web sessions.
- [miniaudio](https://github.com/mackron/miniaudio): desktop audio output.
- [FFmpeg](https://ffmpeg.org/): desktop local audio decoding, under the [LGPL 2.1 or later](https://ffmpeg.org/legal.html). The release provides the corresponding source.
- [SPlayer](https://github.com/imsyy/SPlayer) and [AMLL](https://github.com/amll-dev/amll-player): references for lyrics and fluid backgrounds.
- [Material Symbols Rounded](https://fonts.google.com/icons): interface icons.

## License

[Apache License 2.0](LICENSE.md).
