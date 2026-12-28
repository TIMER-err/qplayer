package dev.t1m3.qplayer.app.player.lyrics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import dev.t1m3.qplayer.app.player.LyricCredit
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class LyricCreditTest {
    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun opensFromTheFullTouchTargetOnlyWhileInteractive() {
        val enabled = mutableStateOf(true)
        var opens = 0
        val touch = Offset(180f, 52f)
        val scene = ImageComposeScene(360, 96, Density(1f)) {
            MiuixTheme(controller = remember { ThemeController(colorSchemeMode = ColorSchemeMode.Dark) }) {
                Box(Modifier.fillMaxSize().background(Color(0xFF282324))) {
                    LyricCredit("Lastwave Lyrics", Color(0xFFDFD6D4), enabled.value,
                        modifier = Modifier.align(Alignment.BottomCenter), onClick = { opens++ })
                }
            }
        }
        try {
            scene.render().use { image ->
                val preview = File("build/lyric-render/source-credit.png")
                preview.parentFile.mkdirs()
                image.encodeToData()!!.use { preview.writeBytes(it.bytes) }
            }
            scene.sendPointerEvent(PointerEventType.Press, touch, type = PointerType.Touch)
            scene.sendPointerEvent(PointerEventType.Release, touch, type = PointerType.Touch)
            assertEquals(1, opens)

            enabled.value = false
            scene.render().close()
            scene.sendPointerEvent(PointerEventType.Press, touch, type = PointerType.Touch)
            scene.sendPointerEvent(PointerEventType.Release, touch, type = PointerType.Touch)
            assertEquals(1, opens)
        } finally {
            scene.close()
        }
    }
}
