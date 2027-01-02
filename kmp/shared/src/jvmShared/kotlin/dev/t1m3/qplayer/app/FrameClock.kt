package dev.t1m3.qplayer.app

/**
 * Monotonic time for the lyric render path. Defaults to [System.nanoTime]; an
 * offscreen renderer replaces [source] so every frame lands on an exact timestamp.
 */
object FrameClock {
    @Volatile
    var source: () -> Long = System::nanoTime

    fun nanoTime(): Long = source()
}
