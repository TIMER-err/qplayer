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

- 本地音乐库、播放队列、循环与随机播放、睡眠定时。
- 逐字歌词、翻译与罗马音、流体背景；Android 支持[词幕](https://github.com/tomakino/lyricon)。
- 以封面为主的沉浸式界面，自适应手机、平板与桌面；支持界面缩放、深浅主题、动态配色和可选的液态玻璃。
- 桌面托盘、系统媒体控制；Android 锁屏、通知栏与蓝牙控制。
- 通过插件扩展在线音源、搜索、歌单与账号功能。

QPlayer 不内置在线音源。未安装音源插件时，它是本地播放器；插件权限在安装时由用户确认。

## 下载

从 [Releases](https://github.com/TIMER-err/qplayer/releases) 下载 Android APK 或对应平台的桌面包。桌面版无需安装 Java。

## 开发

全部模块位于 `kmp/` 下的同一个 Gradle 构建：

| 模块 | 用途 |
|---|---|
| `core/` | 平台无关的播放逻辑、插件系统、曲库与存储 |
| `lyrics/` | 歌词页渲染器（逐字歌词、流体背景、液态玻璃、Tempera） |
| `shared/` | Compose 共享界面 |
| `desktopApp/` | 桌面应用与原生打包 |
| `desktopAudio/` | 桌面解码与 miniaudio 音频输出 |
| `androidApp/` | Android 应用 |

### 构建与运行

需要 JDK 21、CMake 与 C 编译器；Android 构建还需 Android SDK。在 `kmp/` 下执行：

```sh
./gradlew :androidApp:assembleDebug                    # Android APK
./gradlew :desktopApp:run                              # 桌面（JVM）
./gradlew :desktopApp:createGraalvmNativeDistributable # 桌面原生镜像
```

更多说明（NixOS、原生镜像链接参数）见 [kmp/README.md](kmp/README.md)。

### 文档

- [插件开发](docs/plugins.md) · [插件模板](https://github.com/TIMER-err/qplayer-plugin-template)
- [插件权限与安全模型](docs/plugin-security.md)
- [界面设计](docs/miuix-ui.md)

登录凭据加密存储，优先使用系统密码库；不可用时可明确选择本地密钥回退。这只提供静态文件保护，不防同用户恶意程序、root/管理员权限或运行时内存读取，详见安全模型。

### 发版

普通分支推送不构建。推送 `v3.0.0` 或 `v3.0.0-rc.1` 这类标签后，[Release](.github/workflows/release.yml) 会构建 Android、Linux x64、Windows x64 和 macOS arm64。所有产物齐备后才发布；带预发布后缀的标签不会设为 Latest。

在 Actions → Release → Run workflow 中选择 `all` 或单个平台。手动运行只上传 Actions 产物，不创建标签或发布。请在默认分支包含新版工作流后使用此入口。

正式发版可用附注标签填写中文更新说明，按 `### 新功能`、`### 优化`、`### 修复` 分节。工作流会自动加上 `Full Changelog` 链接。


## 致谢

- [Compose Multiplatform](https://github.com/JetBrains/compose-multiplatform) 与 [Skiko](https://github.com/JetBrains/skiko) —— 界面框架与 Skia 绑定；歌词页渲染器直接使用 Skiko 绘制。
- [Miuix](https://github.com/compose-miuix-ui/miuix) —— Compose 版 Miuix 组件库。
- [Nucleus](https://github.com/NucleusFramework/Nucleus) —— 桌面窗口、托盘与 GraalVM 原生打包。
- [miniaudio](https://github.com/mackron/miniaudio) —— 桌面音频输出。
- [SPlayer](https://github.com/imsyy/SPlayer) —— 流体歌词背景的视觉与实现参考。
- [AMLL](https://github.com/amll-dev/amll-player) —— Apple Music 风格歌词与流体背景的设计参考。
- 图标使用 Material Symbols Rounded。

> QPlayer 不提供在线音源，也不分发受版权保护的媒体。插件作者与用户需自行遵守服务条款
> 及当地法律。

## 许可证

[Apache License 2.0](LICENSE.md)。
