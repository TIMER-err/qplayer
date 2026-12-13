package dev.t1m3.qplayer.app.design

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 平台原生文本剪贴板接口：桌面端在 headless AWT 下无法调用 AWT Clipboard，
 * 由宿主注入原生剪贴板实现，为所有输入框提供可靠的 Ctrl+C/V/X 复制粘贴。
 */
interface NativeTextClipboard {
    fun getText(): String?
    fun setText(text: String)
}

val LocalNativeTextClipboard = staticCompositionLocalOf<NativeTextClipboard?> { null }
