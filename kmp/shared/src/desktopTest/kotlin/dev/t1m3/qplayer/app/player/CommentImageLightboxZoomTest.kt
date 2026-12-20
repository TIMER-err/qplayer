package dev.t1m3.qplayer.app.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class CommentImageLightboxZoomTest {

    @Test
    fun narrowPortraitImageCannotPanHorizontallyOutOfViewport() {
        val container = IntSize(1000, 1000)
        val narrow = Size(200f, 1000f)

        // At 2.5x: fitted image is 200x1000 -> scaled is 500x2500.
        // Horizontal size (500) <= viewport (1000), so horizontal pan must clamp to 0.
        // Vertical overflow is (2500 - 1000) / 2 = 750.
        val clamped = clampLightboxOffset(Offset(400f, 1200f), 2.5f, container, narrow)
        assertEquals(0f, clamped.x, 0.01f)
        assertEquals(750f, clamped.y, 0.01f)

        val clampedNeg = clampLightboxOffset(Offset(-300f, -900f), 2.5f, container, narrow)
        assertEquals(0f, clampedNeg.x, 0.01f)
        assertEquals(-750f, clampedNeg.y, 0.01f)
    }

    @Test
    fun wideLandscapeImageClampsVerticalPanUntilScaledHeightExceedsViewport() {
        val container = IntSize(800, 800)
        val wide = Size(1600f, 400f)

        // Fitted size is 800x200. At 2x -> 1600x400: maxX = 400, maxY = 0.
        val at2x = clampLightboxOffset(Offset(600f, 250f), 2f, container, wide)
        assertEquals(400f, at2x.x, 0.01f)
        assertEquals(0f, at2x.y, 0.01f)

        // At 5x -> 4000x1000: maxX = 1600, maxY = 100.
        val at5x = clampLightboxOffset(Offset(-2000f, -500f), 5f, container, wide)
        assertEquals(-1600f, at5x.x, 0.01f)
        assertEquals(-100f, at5x.y, 0.01f)
    }

    @Test
    fun unspecifiedIntrinsicSizeBlocksPanning() {
        val clamped = clampLightboxOffset(Offset(100f, 100f), 3f, IntSize(800, 800), Size.Unspecified)
        assertEquals(Offset.Zero, clamped)
    }

    @Test
    fun doubleTapTargetTogglesZoomAndRespectsFittedBounds() {
        val container = IntSize(1000, 1000)
        val narrow = Size(200f, 1000f)

        // Double-tapping near the top-left margin keeps horizontal offset at 0 and focuses near top.
        val (zoomScale, zoomOffset) = computeLightboxDoubleTapTarget(
            currentScale = 1f,
            tapOffset = Offset(100f, 100f),
            containerSize = container,
            intrinsicSize = narrow,
        )
        assertEquals(2.5f, zoomScale, 0.001f)
        assertEquals(0f, zoomOffset.x, 0.01f)
        assertEquals(600f, zoomOffset.y, 0.01f)

        // Double-tapping again resets cleanly back to 1x at origin.
        val (resetScale, resetOffset) = computeLightboxDoubleTapTarget(
            currentScale = zoomScale,
            tapOffset = Offset(500f, 500f),
            containerSize = container,
            intrinsicSize = narrow,
        )
        assertEquals(1f, resetScale, 0.001f)
        assertEquals(Offset.Zero, resetOffset)
    }
}
