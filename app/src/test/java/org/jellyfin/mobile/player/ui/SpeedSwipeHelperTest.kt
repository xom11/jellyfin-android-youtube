package org.jellyfin.mobile.player.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SpeedSwipeHelperTest {
    @Test
    fun `stepSpeed steps cleanly without float drift for 0_1x`() {
        var speed = 1.0f
        repeat(30) {
            speed = SpeedSwipeHelper.stepSpeed(speed, 1, SpeedSwipeHelper.STEP_010)
        }
        assertEquals(4.0f, speed)
        assertEquals("4.0x", SpeedSwipeHelper.formatSpeed(speed))

        repeat(30) {
            speed = SpeedSwipeHelper.stepSpeed(speed, -1, SpeedSwipeHelper.STEP_010)
        }
        assertEquals(1.0f, speed)
    }

    @Test
    fun `stepSpeed supports 0_05x and 0_25x steps and snaps off-grid values`() {
        assertEquals(1.05f, SpeedSwipeHelper.stepSpeed(1.0f, 1, SpeedSwipeHelper.STEP_005))
        assertEquals(1.25f, SpeedSwipeHelper.stepSpeed(1.0f, 1, SpeedSwipeHelper.STEP_025))
        assertEquals(0.3f, SpeedSwipeHelper.stepSpeed(0.25f, 1, SpeedSwipeHelper.STEP_010))
        assertEquals(1.2f, SpeedSwipeHelper.stepSpeed(1.25f, -1, SpeedSwipeHelper.STEP_010))
        assertEquals(1.3f, SpeedSwipeHelper.stepSpeed(1.25f, 1, SpeedSwipeHelper.STEP_010))
    }

    @Test
    fun `stepSpeed clamps to min and max bounds`() {
        assertEquals(SpeedSwipeHelper.MIN_SPEED, SpeedSwipeHelper.stepSpeed(0.25f, -5, SpeedSwipeHelper.STEP_010))
        assertEquals(SpeedSwipeHelper.MAX_SPEED, SpeedSwipeHelper.stepSpeed(3.9f, 5, SpeedSwipeHelper.STEP_010))
    }

    @Test
    fun `SpeedScrollAccumulator handles exact unit multiples, reversals, and reset`() {
        val acc = SpeedScrollAccumulator(10f)
        assertEquals(0, acc.add(5f))
        assertEquals(1, acc.add(5f)) // exact 10f multiple must still emit +1
        assertEquals(-2, acc.add(-20f)) // exact -20f multiple must emit -2
        assertEquals(0, acc.add(9f))
        acc.reset()
        assertEquals(0, acc.add(9f))
    }

    @Test
    fun `isInTopSpeedZone respects dead zones and top 30 percent boundary`() {
        val height = 1000
        val topExcl = 40f
        val bottomExcl = 60f
        // effective height = 900 -> top zone ends at 40 + 270 = 310
        assertFalse(SpeedSwipeHelper.isInTopSpeedZone(39f, height, topExcl, bottomExcl))
        assertTrue(SpeedSwipeHelper.isInTopSpeedZone(40f, height, topExcl, bottomExcl))
        assertTrue(SpeedSwipeHelper.isInTopSpeedZone(310f, height, topExcl, bottomExcl))
        assertFalse(SpeedSwipeHelper.isInTopSpeedZone(311f, height, topExcl, bottomExcl))
        assertFalse(SpeedSwipeHelper.isInTopSpeedZone(950f, height, topExcl, bottomExcl))
    }

    @Test
    fun `formatSpeed formats tenths with one decimal and hundredths with two`() {
        assertEquals("1.0x", SpeedSwipeHelper.formatSpeed(1.0f))
        assertEquals("1.1x", SpeedSwipeHelper.formatSpeed(1.1f))
        assertEquals("1.25x", SpeedSwipeHelper.formatSpeed(1.25f))
        assertEquals("0.25x", SpeedSwipeHelper.formatSpeed(0.25f))
    }
}
