# QPlayer 界面设计

Android 与桌面共用 Compose 界面。通用控件采用 Miuix，页面布局和交互延续 QPlayer 的设计。旧版实现另见 [`legacy` 界面文档](https://github.com/TIMER-err/qplayer/blob/legacy/docs/miuix-ui.md)。

## 布局与导航

- 按缩放后的可用宽度选择布局：小于 600dp 使用底部导航，600dp 至不足 840dp 使用窄侧栏，840dp 及以上使用宽侧栏。
- 根页面使用大标题。详情页共用头图，优先展示封面、标题和主要操作。返回时恢复上一个页面。
- 播放条悬浮在页面上方。紧凑布局保留常用控制；宽布局展示进度和更多控制。缩放后，列表末尾仍应能滚到播放条上方。

## 歌词与播放

- 歌词页适配竖屏与横屏。没有歌词时显示封面。
- Android 与桌面共用逐字扫光。主歌词按整行塑形，译文和罗马音按各自实际行高排在主歌词下方。
- 流体背景和歌词边缘模糊录制图层时，直接使用组合提供的密度和布局方向。不把当前绘制作用域作为密度传入，否则 Compose 1.13.0-rc01 会递归读取密度。
- 液态玻璃是可选效果。紧凑模式的进度环从加载动画平滑过渡到播放进度；底栏支持点击和拖动换页。

## 实现入口

- [共享界面](../kmp/shared/src/commonMain/kotlin/dev/t1m3/qplayer/app)：`design` 定义尺寸与间距，`shell` 管理导航，`components` 和 `player` 实现共用控件和播放界面。
- [共享歌词场景](../kmp/shared/src/jvmShared/kotlin/dev/t1m3/qplayer/app/player/lyrics)：改动后在手机、平板和桌面尺寸检查裁切、焦点与手势。
