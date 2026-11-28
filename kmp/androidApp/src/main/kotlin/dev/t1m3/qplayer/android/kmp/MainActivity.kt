package dev.t1m3.qplayer.android.kmp

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.unit.LayoutDirection
import dev.t1m3.qplayer.android.kmp.files.AndroidFilePickers
import dev.t1m3.qplayer.app.QPlayerApp
import dev.t1m3.qplayer.app.QPlayerTheme
import dev.t1m3.qplayer.app.bridge.Insets
import dev.t1m3.qplayer.app.rememberUiFontFamily
import dev.t1m3.qplayer.app.shell.ShellInsets

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as QPlayerKmpApplication
        val bridge = app.bridge
        app.hostServices.attach(this)
        // Activity-result launchers must be registered before the activity starts.
        AndroidFilePickers.register(this)
        setContent {
            val fontFamily = rememberUiFontFamily { file, weight -> Font(file, weight) }
            QPlayerTheme(bridge, fontFamily) {
                // System bar icons follow the app's resolved theme, not the OS one.
                val settings by bridge.settings.state.collectAsState()
                val dark = settings.resolvedDark
                LaunchedEffect(dark) {
                    val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                }
                // Every system back press goes through the shell's back order; with
                // nothing left to close it asks the host to move the task back.
                BackHandler { bridge.navigation.pressBack() }

                val density = LocalDensity.current
                val safe = WindowInsets.systemBars.union(WindowInsets.displayCutout)
                val insets = with(density) {
                    ShellInsets(
                        left = safe.getLeft(this, LayoutDirection.Ltr).toDp(),
                        top = safe.getTop(this).toDp(),
                        right = safe.getRight(this, LayoutDirection.Ltr).toDp(),
                        bottom = safe.getBottom(this).toDp(),
                    )
                }
                LaunchedEffect(insets) {
                    bridge.system.setInsets(
                        Insets(insets.left.value, insets.top.value, insets.right.value, insets.bottom.value),
                    )
                }
                QPlayerApp(bridge = bridge, insets = insets)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        (application as QPlayerKmpApplication).hostServices.attach(this)
    }

    override fun onDestroy() {
        (application as QPlayerKmpApplication).hostServices.detach(this)
        super.onDestroy()
    }
}
