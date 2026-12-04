package org.jellyfin.mobile.player.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ShortsPlayerHelperTest {
    @Test
    fun `detects portrait short up to 185 seconds and rejects long or landscape videos`() {
        assertTrue(ShortsDetector.isShort(1080, 1920, 45L))
        assertTrue(ShortsDetector.isShort(1080, 1920, 185L))
        assertTrue(ShortsDetector.isShort(720, 1280, null))
        assertTrue(ShortsDetector.isShort(720, 1280, 0L))

        assertFalse(ShortsDetector.isShort(1080, 1920, 186L))
        assertFalse(ShortsDetector.isShort(1920, 1080, 30L))
        assertFalse(ShortsDetector.isShort(1080, 1080, 30L))
        assertFalse(ShortsDetector.isShort(null, 1920, 30L))
        assertFalse(ShortsDetector.isShort(1080, 0, 30L))
    }

    @Test
    fun `splits vertical gestures into left brightness, center shorts, and right volume`() {
        val width = 1000
        assertEquals(
            VerticalSwipeZone.LEFT_BRIGHTNESS,
            ShortsGestureGeometry.resolveVerticalZone(100f, width, shortsSwipeEnabled = true),
        )
        assertEquals(
            VerticalSwipeZone.LEFT_BRIGHTNESS,
            ShortsGestureGeometry.resolveVerticalZone(249f, width, shortsSwipeEnabled = true),
        )
        assertEquals(
            VerticalSwipeZone.CENTER_SHORTS,
            ShortsGestureGeometry.resolveVerticalZone(250f, width, shortsSwipeEnabled = true),
        )
        assertEquals(
            VerticalSwipeZone.CENTER_SHORTS,
            ShortsGestureGeometry.resolveVerticalZone(750f, width, shortsSwipeEnabled = true),
        )
        assertEquals(
            VerticalSwipeZone.RIGHT_VOLUME,
            ShortsGestureGeometry.resolveVerticalZone(751f, width, shortsSwipeEnabled = true),
        )
        assertEquals(
            VerticalSwipeZone.RIGHT_VOLUME,
            ShortsGestureGeometry.resolveVerticalZone(950f, width, shortsSwipeEnabled = true),
        )
    }

    @Test
    fun `falls back to 50 50 left-right zones when shorts swipe is disabled`() {
        val width = 1000
        assertEquals(
            VerticalSwipeZone.LEFT_BRIGHTNESS,
            ShortsGestureGeometry.resolveVerticalZone(400f, width, shortsSwipeEnabled = false),
        )
        assertEquals(
            VerticalSwipeZone.RIGHT_VOLUME,
            ShortsGestureGeometry.resolveVerticalZone(600f, width, shortsSwipeEnabled = false),
        )
    }

    @Test
    fun `applies boundary damping when swiping past ends`() {
        val height = 2000
        assertEquals(
            -300f,
            ShortsGestureGeometry.computeDragTranslation(-300f, height, hasPrevious = true, hasNext = true),
            0.01f,
        )
        assertEquals(
            -300f * ShortsGestureGeometry.BOUNDARY_DAMPING,
            ShortsGestureGeometry.computeDragTranslation(-300f, height, hasPrevious = true, hasNext = false),
            0.01f,
        )
        assertEquals(
            300f * ShortsGestureGeometry.BOUNDARY_DAMPING,
            ShortsGestureGeometry.computeDragTranslation(300f, height, hasPrevious = false, hasNext = true),
            0.01f,
        )
    }

    @Test
    fun `resolves swipe outcome by distance, velocity fling, and boundary limits`() {
        val height = 1000
        assertEquals(
            ShortsSwipeOutcome.NEXT,
            ShortsGestureGeometry.resolveSwipeOutcome(-170f, 0f, height, hasPrevious = true, hasNext = true),
        )
        assertEquals(
            ShortsSwipeOutcome.NEXT,
            ShortsGestureGeometry.resolveSwipeOutcome(-70f, -1300f, height, hasPrevious = true, hasNext = true),
        )
        assertEquals(
            ShortsSwipeOutcome.PREVIOUS,
            ShortsGestureGeometry.resolveSwipeOutcome(170f, 0f, height, hasPrevious = true, hasNext = true),
        )
        assertEquals(
            ShortsSwipeOutcome.PREVIOUS,
            ShortsGestureGeometry.resolveSwipeOutcome(70f, 1300f, height, hasPrevious = true, hasNext = true),
        )
        assertEquals(
            ShortsSwipeOutcome.CANCEL,
            ShortsGestureGeometry.resolveSwipeOutcome(-40f, 0f, height, hasPrevious = true, hasNext = true),
        )
        assertEquals(
            ShortsSwipeOutcome.CANCEL,
            ShortsGestureGeometry.resolveSwipeOutcome(-300f, -1800f, height, hasPrevious = true, hasNext = false),
        )
        assertEquals(
            ShortsSwipeOutcome.CANCEL,
            ShortsGestureGeometry.resolveSwipeOutcome(300f, 1800f, height, hasPrevious = false, hasNext = true),
        )
    }

    @Test
    fun `steps and formats brightness cleanly within bounds`() {
        assertEquals(0.6f, ShortsGestureGeometry.stepBrightness(0.5f, 1), 0.001f)
        assertEquals(0.4f, ShortsGestureGeometry.stepBrightness(0.5f, -1), 0.001f)
        assertEquals(0.01f, ShortsGestureGeometry.stepBrightness(0.05f, -2), 0.001f)
        assertEquals(1.0f, ShortsGestureGeometry.stepBrightness(0.95f, 2), 0.001f)

        assertEquals("Auto", ShortsGestureGeometry.formatBrightnessPercent(0.5f, isAuto = true))
        assertEquals("60%", ShortsGestureGeometry.formatBrightnessPercent(0.6f, isAuto = false))
    }
}
