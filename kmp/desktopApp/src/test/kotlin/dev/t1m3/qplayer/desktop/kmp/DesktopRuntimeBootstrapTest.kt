package dev.t1m3.qplayer.desktop.kmp

import org.junit.Assert.assertEquals
import org.junit.Test

class DesktopRuntimeBootstrapTest {
    @Test
    fun `headless AWT is configured before native image bootstrap`() {
        System.clearProperty("java.awt.headless")

        initializeDesktopRuntime()

        assertEquals("true", System.getProperty("java.awt.headless"))
    }
}
