package org.jellyfin.mobile.player.ui

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Suppress("MagicNumber")
object SpeedSwipeHelper {
    const val MIN_SPEED_INT = 25
    const val MAX_SPEED_INT = 400
    const val MIN_SPEED = 0.25f
    const val MAX_SPEED = 4.0f
    const val PROGRESS_MAX = MAX_SPEED_INT - MIN_SPEED_INT
    const val TOP_ZONE_HEIGHT_RATIO = 0.30f
    const val STEP_005 = 5
    const val STEP_010 = 10
    const val STEP_025 = 25

    fun isInTopSpeedZone(
        startY: Float,
        viewHeight: Int,
        topExclusionPx: Float,
        bottomExclusionPx: Float,
    ): Boolean {
        if (viewHeight <= 0) return false
        if (startY < topExclusionPx || startY > viewHeight - bottomExclusionPx) return false
        val effectiveHeight = (viewHeight - topExclusionPx - bottomExclusionPx).coerceAtLeast(0f)
        return startY <= topExclusionPx + effectiveHeight * TOP_ZONE_HEIGHT_RATIO
    }

    fun stepSpeed(currentSpeed: Float, steps: Int, stepInt: Int): Float {
        val safeStep = stepInt.coerceAtLeast(1)
        var speedInt = (currentSpeed * 100f).roundToInt().coerceIn(MIN_SPEED_INT, MAX_SPEED_INT)
        if (steps == 0) return speedInt / 100f

        val count = abs(steps)
        val positive = steps > 0
        repeat(count) {
            speedInt = if (positive) {
                ((speedInt / safeStep) + 1) * safeStep
            } else {
                ((speedInt - 1) / safeStep) * safeStep
            }.coerceIn(MIN_SPEED_INT, MAX_SPEED_INT)
        }
        return speedInt / 100f
    }

    fun speedToProgress(speed: Float): Int {
        return ((speed * 100f).roundToInt() - MIN_SPEED_INT).coerceIn(0, PROGRESS_MAX)
    }

    fun formatSpeed(speed: Float): String {
        val speedInt = (speed * 100f).roundToInt()
        return if (speedInt % 10 == 0) {
            String.format(Locale.US, "%.1fx", speedInt / 100f)
        } else {
            String.format(Locale.US, "%.2fx", speedInt / 100f)
        }
    }
}

class SpeedScrollAccumulator(private val unitDistancePx: Float) {
    private var accumulated = 0f

    fun add(deltaPx: Float): Int {
        if (unitDistancePx <= 0f) return 0
        accumulated += deltaPx
        var steps = 0
        while (abs(accumulated) >= unitDistancePx) {
            // Capture direction before subtracting so exact multiples never yield signum(0) == 0.
            val dir = if (accumulated > 0f) 1 else -1
            accumulated -= unitDistancePx * dir
            steps += dir
        }
        return steps
    }

    fun reset() {
        accumulated = 0f
    }
}
