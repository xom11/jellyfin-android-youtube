package org.jellyfin.mobile.player.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MiniPlayerHelperTest {
    @Test
    fun `computeMiniSize scales with pinch and clamps bounds`() {
        val (baseW, baseH) = MiniPlayerGeometry.computeMiniSize(
            parentWidth = 1280,
            parentHeight = 800,
            density = 1f,
            aspectRatio = 16f / 9f,
        )
        assertEquals(320, baseW)
        assertEquals(180, baseH)

        val (largeW, largeH) = MiniPlayerGeometry.computeMiniSize(
            parentWidth = 1280,
            parentHeight = 800,
            density = 1f,
            aspectRatio = 16f / 9f,
            widthScale = 1.4f,
        )
        assertTrue(largeW > baseW)
        assertTrue(largeH > baseH)

        val (smallW, _) = MiniPlayerGeometry.computeMiniSize(
            parentWidth = 1280,
            parentHeight = 800,
            density = 1f,
            aspectRatio = 16f / 9f,
            widthScale = 0.5f,
        )
        assertEquals(240, smallW)

        val (clampedMaxW, _) = MiniPlayerGeometry.computeMiniSize(
            parentWidth = 1280,
            parentHeight = 800,
            density = 1f,
            aspectRatio = 16f / 9f,
            widthScale = 3.0f,
        )
        assertEquals(464, clampedMaxW)
    }

    @Test
    fun `evaluateVerticalRelease dismisses on down drag or down fling`() {
        val dismissByDistance = MiniPlayerGeometry.evaluateVerticalRelease(
            dy = 90f,
            velocityY = 100f,
            miniHeight = 180,
            density = 1f,
        )
        assertEquals(VerticalAction.DISMISS, dismissByDistance)

        val dismissByFling = MiniPlayerGeometry.evaluateVerticalRelease(
            dy = 25f,
            velocityY = 900f,
            miniHeight = 180,
            density = 1f,
        )
        assertEquals(VerticalAction.DISMISS, dismissByFling)

        val snapSmallDown = MiniPlayerGeometry.evaluateVerticalRelease(
            dy = 20f,
            velocityY = 100f,
            miniHeight = 180,
            density = 1f,
        )
        assertEquals(VerticalAction.SNAP_BACK, snapSmallDown)
    }

    @Test
    fun `evaluateVerticalRelease expands on up drag or up fling`() {
        val expandByDistance = MiniPlayerGeometry.evaluateVerticalRelease(
            dy = -90f,
            velocityY = -100f,
            miniHeight = 180,
            density = 1f,
        )
        assertEquals(VerticalAction.EXPAND, expandByDistance)

        val expandByFling = MiniPlayerGeometry.evaluateVerticalRelease(
            dy = -25f,
            velocityY = -950f,
            miniHeight = 180,
            density = 1f,
        )
        assertEquals(VerticalAction.EXPAND, expandByFling)

        val snapSmallUp = MiniPlayerGeometry.evaluateVerticalRelease(
            dy = -20f,
            velocityY = -100f,
            miniHeight = 180,
            density = 1f,
        )
        assertEquals(VerticalAction.SNAP_BACK, snapSmallUp)
    }

    @Test
    fun `verticalDragVisuals shrinks fades down and zooms damped up`() {
        val downMid = MiniPlayerGeometry.verticalDragVisuals(
            dy = 36f,
            miniHeight = 200,
            density = 1f,
        )
        assertEquals(36f, downMid.translationYOffset, 0.01f)
        assertTrue(downMid.scale < 1f && downMid.scale > MiniPlayerGeometry.MIN_VERTICAL_DISMISS_SCALE)
        assertTrue(downMid.alpha < 1f && downMid.alpha > MiniPlayerGeometry.MIN_VERTICAL_DISMISS_ALPHA)
        assertFalse(downMid.crossedThreshold)

        val downOver = MiniPlayerGeometry.verticalDragVisuals(
            dy = 120f,
            miniHeight = 200,
            density = 1f,
        )
        assertEquals(MiniPlayerGeometry.MIN_VERTICAL_DISMISS_SCALE, downOver.scale, 0.001f)
        assertEquals(MiniPlayerGeometry.MIN_VERTICAL_DISMISS_ALPHA, downOver.alpha, 0.001f)
        assertTrue(downOver.crossedThreshold)

        val upOver = MiniPlayerGeometry.verticalDragVisuals(
            dy = -100f,
            miniHeight = 200,
            density = 1f,
        )
        assertEquals(-65f, upOver.translationYOffset, 0.01f)
        assertEquals(MiniPlayerGeometry.MAX_VERTICAL_EXPAND_SCALE, upOver.scale, 0.001f)
        assertEquals(1f, upOver.alpha, 0.001f)
        assertTrue(upOver.crossedThreshold)
    }

    @Test
    fun `snapBottomCornerX chooses left or right bottom edge`() {
        val leftSnap = MiniPlayerGeometry.snapBottomCornerX(
            x = 200f,
            width = 300,
            safeLeft = 16,
            safeRight = 1064,
        )
        assertEquals(16f, leftSnap, 0.01f)

        val rightSnap = MiniPlayerGeometry.snapBottomCornerX(
            x = 700f,
            width = 300,
            safeLeft = 16,
            safeRight = 1064,
        )
        assertEquals(764f, rightSnap, 0.01f)

        val rightFlingFromLeft = MiniPlayerGeometry.snapBottomCornerX(
            x = 300f,
            width = 300,
            safeLeft = 16,
            safeRight = 1064,
            velocityX = 2000f,
        )
        assertEquals(764f, rightFlingFromLeft, 0.01f)
    }

    @Test
    fun `shouldDismiss and dismissAlpha detect sideways edge drags`() {
        assertFalse(
            MiniPlayerGeometry.shouldDismiss(
                x = 700f,
                width = 300,
                safeLeft = 16,
                safeRight = 1064,
                velocityX = 0f,
                density = 1f,
            ),
        )
        assertTrue(
            MiniPlayerGeometry.shouldDismiss(
                x = -120f,
                width = 300,
                safeLeft = 16,
                safeRight = 1064,
                velocityX = 0f,
                density = 1f,
            ),
        )
        assertTrue(
            MiniPlayerGeometry.shouldDismiss(
                x = 800f,
                width = 300,
                safeLeft = 16,
                safeRight = 1064,
                velocityX = 1100f,
                density = 1f,
            ),
        )

        val alphaMid = MiniPlayerGeometry.dismissAlpha(
            x = 820f,
            width = 300,
            safeLeft = 16,
            safeRight = 1064,
        )
        assertTrue(alphaMid < 1f && alphaMid > MiniPlayerGeometry.MIN_DRAG_ALPHA)
    }
}
