package dev.t1m3.qplayer.android.kmp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.t1m3.qplayer.app.QPlayerApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val bridge = (application as QPlayerKmpApplication).bridge
        setContent { QPlayerApp(bridge) }
    }
}
