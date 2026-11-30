<p align="center">
  <img src="docs/icon.png" width="128" alt="QPlayer icon">
</p>

<h1 align="center">QPlayer</h1>

<p align="center">
  <b>简体中文</b> · <a href="README.en.md">English</a>
</p>

<p align="center">
  <b>一个基于 Compose Multiplatform 的跨平台、可扩展音乐播放器</b><br>
  界面使用 <a href="https://github.com/compose-miuix-ui/miuix">Miuix</a> 组件
</p>

<p align="center">
  <img src="https://img.shields.io/badge/platform-Android%2026%2B%20%C2%B7%20Desktop-A4C639" alt="Android 26+ · Desktop">
  <img src="https://img.shields.io/badge/UI-Compose%20Multiplatform%20%2F%20Miuix-7C6CF0" alt="Compose Multiplatform / Miuix">
  <img src="https://img.shields.io/badge/Kotlin-Multiplatform-465BA6" alt="Kotlin Multiplatform">
  <a href="https://appimage.github.io/QPlayer/"><img src="https://img.shields.io/badge/AppImage-listed-2F7ED8?logo=appimage&amp;logoColor=white" alt="已收录于 AppImage 应用目录"></a>
  <a href="LICENSE.md"><img src="https://img.shields.io/badge/license-Apache--2.0-blue" alt="Apache-2.0"></a>
</p>

---

<p align="center">
  <img src="docs/screenshots/platform-showcase.png" width="100%" alt="QPlayer 在手机、平板和电脑上的推荐、设置与歌词界面">
</p>
<p align="center">
  <sub>手机推荐 · 平板设置 · 桌面歌词</sub>
</p>
<p align="center">
  <img src="docs/screenshots/platform-showcase-2.png" width="100%" alt="QPlayer 在电脑、平板和手机上的推荐、设置与歌词界面">
</p>
<p align="center">
  <sub>桌面推荐 · 平板设置 · 手机歌词</sub>
</p>

界面由 Compose Multiplatform 与 Miuix 组件编写，安卓与桌面共享同一套界面代码和同一个
`core` 播放逻辑。歌词页正文（逐字滚动 + 流体背景）由 Skia 直接绘制。桌面版以 GraalVM
原生镜像发布，无需安装 Java。

<a href="https://www.star-history.com/?repos=TIMER-err%2Fqplayer&type=date&legend=top-left">
 <picture>
   <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/chart?repos=TIMER-err/qplayer&type=date&theme=dark&legend=top-left&sealed_token=pvVKTlOWl7Lak9qFpFBXwrZXczfPyNb2ZD6ZbfiJY2us9fPe7ck5CffvPIOKcTPhT9B6J92c16ce9UrxUIJ-hwpT4WlDEdPJJ5MFvDSvK9CTG1wry56KYPc0OyDhCujlPX35c-dFPj9xU7IqhAEkH6Xz3Q13--zsYmcC_WLSYtiPKr_Et0O9x5sj-mZr" />
   <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/chart?repos=TIMER-err/qplayer&type=date&legend=top-left&sealed_token=pvVKTlOWl7Lak9qFpFBXwrZXczfPyNb2ZD6ZbfiJY2us9fPe7ck5CffvPIOKcTPhT9B6J92c16ce9UrxUIJ-hwpT4WlDEdPJJ5MFvDSvK9CTG1wry56KYPc0OyDhCujlPX35c-dFPj9xU7IqhAEkH6Xz3Q13--zsYmcC_WLSYtiPKr_Et0O9x5sj-mZr" />
   <img alt="Star History Chart" src="https://api.star-history.com/chart?repos=TIMER-err/qplayer&type=date&legend=top-left&sealed_token=pvVKTlOWl7Lak9qFpFBXwrZXczfPyNb2ZD6ZbfiJY2us9fPe7ck5CffvPIOKcTPhT9B6J92c16ce9UrxUIJ-hwpT4WlDEdPJJ5MFvDSvK9CTG1wry56KYPc0OyDhCujlPX35c-dFPj9xU7IqhAEkH6Xz3Q13--zsYmcC_WLSYtiPKr_Et0O9x5sj-mZr" />
 </picture>
</a>

## 赞助者

<p align="center">
  感谢每一位支持 QPlayer 持续开发的赞助者。<br><br>
  <a href="https://ifdian.net/a/TIMER_err"><img src="https://img.shields.io/badge/%E7%88%B1%E5%8F%91%E7%94%B5-%E6%94%AF%E6%8C%81%20QPlayer-946CE6?style=for-the-badge&amp;logo=afdian&amp;logoColor=white" width="300" alt="在爱发电支持 QPlayer"></a><br><br>
  <a href="https://ifdian.net/a/TIMER_err"><img src="https://raw.githubusercontent.com/TIMER-err/qplayer/out/sponsor/afdian-sponsor.svg" width="180" alt="爱发电赞助者"></a>
</p>

## 功能

- 本地音乐库、播放队列、循环播放、随机播放和睡眠定时。
- 歌词支持逐字高亮、译文、罗马音和流体背景。桌面与 Android 支持独立的凝彩（Tempera）模式；Android 另支持[词幕](https://github.com/tomakino/lyricon)。
- 深浅主题、动态配色、界面缩放和可选的液态玻璃效果。
- 桌面托盘与系统媒体控制。Android 支持锁屏、通知栏和蓝牙控制。
- 通过插件添加在线音源、搜索、歌单和账号功能。

QPlayer 不内置在线音源。安装插件时会提示确认权限。

## 下载

从 [GitHub Releases](https://github.com/TIMER-err/qplayer/releases) 下载适合你的安装包。

| 平台 | 安装包 |
|---|---|
| Android 8.0 及以上 | Universal APK |
| Windows x64 | 安装版 `.exe` 或便携版 `.zip` |
| 搭载 Apple 芯片的 Mac | `.dmg` |
| Linux x64 | `.AppImage` 或 `.deb` |

## 开发

[构建与运行](kmp/README.md) · [插件开发](docs/plugins.md) · [插件模板](https://github.com/TIMER-err/qplayer-plugin-template) · [插件权限与安全](docs/plugin-security.md)

## 致谢

- [Compose Multiplatform](https://github.com/JetBrains/compose-multiplatform)、[Skiko](https://github.com/JetBrains/skiko) 和 [Miuix](https://github.com/compose-miuix-ui/miuix)：界面与图形渲染。
- [Nucleus](https://github.com/NucleusFramework/Nucleus)：桌面窗口、托盘和打包。
- [webview/webview](https://github.com/webview/webview)：桌面网页登录和插件网页会话。
- [miniaudio](https://github.com/mackron/miniaudio)：桌面音频输出。
- [FFmpeg](https://ffmpeg.org/)：桌面本地音频解码，[LGPL 2.1 或更高版本](https://ffmpeg.org/legal.html)。发布页提供对应源码。
- [SPlayer](https://github.com/imsyy/SPlayer) 和 [AMLL](https://github.com/amll-dev/amll-player)：歌词页和流体背景参考。
- [Material Symbols Rounded](https://fonts.google.com/icons)：界面图标。

## 许可证

[Apache License 2.0](LICENSE.md)。
