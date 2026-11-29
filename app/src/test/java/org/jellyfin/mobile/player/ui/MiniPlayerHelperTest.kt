package org.jellyfin.mobile.player.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MiniPlayerHelperTest {
    @Test
    fun `computeMiniSize scales cleanly for landscape tablet and portrait phone`() {
        val (tabW, tabH) = MiniPlayerGeometry.computeMiniSize(
            parentWidth = 3200,
            parentHeight = 2136,
            aspectRatio = 16f / 9f,
            density = 2.5f,
        )
        assertEquals(800, tabW)
        assertEquals(450, tabH)

        val (phoneW, phoneH) = MiniPlayerGeometry.computeMiniSize(
            parentWidth = 1080,
            parentHeight = 2400,
            aspectRatio = 16f / 9f,
            density = 2.75f,
        )
        assertEquals(550, phoneW)
        assertEquals(309, phoneH)
    }

    @Test
    fun `computeMiniSize clamps portrait video aspect ratio and caps height`() {
        val (w, h) = MiniPlayerGeometry.computeMiniSize(
            parentWidth = 1080,
            parentHeight = 800,
            aspectRatio = 0.25f, // clamped to 0.6f
            density = 2f,
        )
        assertEquals(400, w)
        assertTrue(h <= (800 * 0.35f).toInt())
    }

    @Test
    fun `snapToNearestCorner selects all four corners and honors flick velocity`() {
        val w = 600
        val h = 340
        val left = 40
        val top = 40
        val right = 1960
        val bottom = 1160

        assertEquals(40f to 40f, MiniPlayerGeometry.snapToNearestCorner(100f, 100f, w, h, left, top, right, bottom))
        assertEquals(1360f to 40f, MiniPlayerGeometry.snapToNearestCorner(1300f, 100f, w, h, left, top, right, bottom))
        assertEquals(40f to 820f, MiniPlayerGeometry.snapToNearestCorner(100f, 800f, w, h, left, top, right, bottom))
        assertEquals(1360f to 820f, MiniPlayerGeometry.snapToNearestCorner(1300f, 800f, w, h, left, top, right, bottom))

        // Starting slightly left of horizontal midpoint, fast flick right snaps to right edge
        val (flickX, _) = MiniPlayerGeometry.snapToNearestCorner(
            x = 650f,
            y = 800f,
            width = w,
            height = h,
            safeLeft = left,
            safeTop = top,
            safeRight = right,
            safeBottom = bottom,
            velocityX = 3000f,
            velocityY = 0f,
        )
        assertEquals(1360f, flickX)
    }

    @Test
    fun `shouldDismiss triggers on drag past 35 percent or fast outward fling`() {
        val width = 600
        val parentWidth = 2000
        val density = 2.5f

        assertFalse(MiniPlayerGeometry.shouldDismiss(100f, width, parentWidth, 0f, density))
        assertFalse(MiniPlayerGeometry.shouldDismiss(-100f, width, parentWidth, 0f, density))
        assertTrue(MiniPlayerGeometry.shouldDismiss(-220f, width, parentWidth, 0f, density))
        assertTrue(MiniPlayerGeometry.shouldDismiss(1620f, width, parentWidth, 0f, density))
        assertTrue(MiniPlayerGeometry.shouldDismiss(-10f, width, parentWidth, -2500f, density))
        assertTrue(MiniPlayerGeometry.shouldDismiss(1410f, width, parentWidth, 2500f, density))
    }

    @Test
    fun `dismissAlpha stays opaque inside screen and fades smoothly past edge`() {
        assertEquals(1.0f, MiniPlayerGeometry.dismissAlpha(200f, 600, 2000))
        assertEquals(0.625f, MiniPlayerGeometry.dismissAlpha(-300f, 600, 2000))
        assertEquals(0.25f, MiniPlayerGeometry.dismissAlpha(-900f, 600, 2000))
    }
}
