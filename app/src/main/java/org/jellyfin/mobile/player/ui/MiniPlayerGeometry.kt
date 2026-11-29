package org.jellyfin.mobile.player.ui

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class VerticalAction {
    DISMISS,
    EXPAND,
    SNAP_BACK,
}

data class VerticalDragVisuals(
    val translationYOffset: Float,
    val scale: Float,
    val alpha: Float,
    val crossedThreshold: Boolean,
)

@Suppress("MagicNumber")
object MiniPlayerGeometry {
    const val MIN_WIDTH_DP = 200f
    const val MAX_WIDTH_DP = 320f
    const val WIDTH_RATIO = 0.30f
    const val MAX_PORTRAIT_WIDTH_RATIO = 0.55f
    const val MAX_HEIGHT_RATIO = 0.35f
    const val MIN_ASPECT = 0.6f
    const val MAX_ASPECT = 2.4f
    const val DEFAULT_ASPECT = 16f / 9f

    const val MIN_USER_SCALE = 0.75f
    const val MAX_USER_SCALE = 1.45f

    const val VELOCITY_LOOKAHEAD_SEC = 0.08f
    const val DISMISS_EDGE_OVERFLOW_RATIO = 0.35f
    const val FLING_DISMISS_VELOCITY_DP = 900f
    const val MIN_DRAG_ALPHA = 0.25f

    const val VERTICAL_DISMISS_FRACTION = 0.35f
    const val VERTICAL_DISMISS_MIN_DP = 64f
    const val VERTICAL_EXPAND_FRACTION = 0.40f
    const val VERTICAL_EXPAND_MIN_DP = 72f
    const val FLING_VERTICAL_DISMISS_VELOCITY_DP = 750f
    const val FLING_VERTICAL_EXPAND_VELOCITY_DP = 800f
    const val VERTICAL_FLING_MIN_DRAG_DP = 12f
    const val MIN_VERTICAL_DISMISS_ALPHA = 0.20f
    const val MIN_VERTICAL_DISMISS_SCALE = 0.88f
    const val MAX_VERTICAL_EXPAND_SCALE = 1.20f
    const val UPWARD_DRAG_DAMPING = 0.65f

    fun computeMiniSize(
        parentWidth: Int,
        parentHeight: Int,
        density: Float,
        aspectRatio: Float,
        widthScale: Float = 1f,
    ): Pair<Int, Int> {
        if (parentWidth <= 0 || parentHeight <= 0 || density <= 0f) return 1 to 1

        val safeAspect = aspectRatio.takeIf { it.isFinite() && it > 0f }
            ?.coerceIn(MIN_ASPECT, MAX_ASPECT)
            ?: DEFAULT_ASPECT
        val clampedScale = widthScale.takeIf { it.isFinite() && it > 0f }
            ?.coerceIn(MIN_USER_SCALE, MAX_USER_SCALE)
            ?: 1f

        val minBaseWidth = (MIN_WIDTH_DP * density).coerceAtMost(parentWidth * MAX_PORTRAIT_WIDTH_RATIO)
        val maxBaseWidth = max(minBaseWidth, min(MAX_WIDTH_DP * density, parentWidth * MAX_PORTRAIT_WIDTH_RATIO))
        val baseWidth = (parentWidth * WIDTH_RATIO).coerceIn(minBaseWidth, maxBaseWidth)

        val maxPinchWidth = max(baseWidth, parentWidth * 0.75f)
        val minPinchWidth = (MIN_WIDTH_DP * density * MIN_USER_SCALE).coerceAtMost(maxPinchWidth)
        var width = (baseWidth * clampedScale).coerceIn(minPinchWidth, maxPinchWidth)

        val maxHeightRatio = if (clampedScale > 1f) {
            (MAX_HEIGHT_RATIO * clampedScale).coerceAtMost(0.60f)
        } else {
            MAX_HEIGHT_RATIO
        }
        val maxHeight = parentHeight * maxHeightRatio
        var height = width / safeAspect
        if (height > maxHeight && maxHeight > 0f) {
            height = maxHeight
            width = height * safeAspect
        }
        return width.roundToInt().coerceAtLeast(1) to height.roundToInt().coerceAtLeast(1)
    }

    fun snapBottomCornerX(
        x: Float,
        width: Int,
        safeLeft: Int,
        safeRight: Int,
        velocityX: Float = 0f,
    ): Float {
        val maxX = max(safeLeft.toFloat(), (safeRight - width).toFloat())
        val predictedCenterX = x + velocityX * VELOCITY_LOOKAHEAD_SEC + width / 2f
        val midX = (safeLeft + safeRight) / 2f
        return if (predictedCenterX < midX) safeLeft.toFloat() else maxX
    }

    fun bottomAlignedY(
        miniHeight: Int,
        safeTop: Int,
        safeBottom: Int,
    ): Float = max(safeTop.toFloat(), (safeBottom - miniHeight).toFloat())

    @Suppress("ReturnCount")
    fun evaluateVerticalRelease(
        dy: Float,
        velocityY: Float,
        miniHeight: Int,
        density: Float,
    ): VerticalAction {
        val minFlingDrag = VERTICAL_FLING_MIN_DRAG_DP * density
        if (dy > 0f) {
            val dismissThreshold = max(miniHeight * VERTICAL_DISMISS_FRACTION, VERTICAL_DISMISS_MIN_DP * density)
            val flingVel = FLING_VERTICAL_DISMISS_VELOCITY_DP * density
            if (dy >= dismissThreshold || (velocityY >= flingVel && dy >= minFlingDrag)) {
                return VerticalAction.DISMISS
            }
        } else if (dy < 0f) {
            val upDrag = -dy
            val expandThreshold = max(miniHeight * VERTICAL_EXPAND_FRACTION, VERTICAL_EXPAND_MIN_DP * density)
            val flingVel = FLING_VERTICAL_EXPAND_VELOCITY_DP * density
            if (upDrag >= expandThreshold || (velocityY <= -flingVel && upDrag >= minFlingDrag)) {
                return VerticalAction.EXPAND
            }
        }
        return VerticalAction.SNAP_BACK
    }

    fun verticalDragVisuals(
        dy: Float,
        miniHeight: Int,
        density: Float,
    ): VerticalDragVisuals {
        if (dy >= 0f) {
            val dismissThreshold = max(miniHeight * VERTICAL_DISMISS_FRACTION, VERTICAL_DISMISS_MIN_DP * density)
            val progress = (dy / dismissThreshold).coerceIn(0f, 1f)
            return VerticalDragVisuals(
                translationYOffset = dy,
                scale = 1f - (1f - MIN_VERTICAL_DISMISS_SCALE) * progress,
                alpha = 1f - (1f - MIN_VERTICAL_DISMISS_ALPHA) * progress,
                crossedThreshold = dy >= dismissThreshold,
            )
        }
        val expandThreshold = max(miniHeight * VERTICAL_EXPAND_FRACTION, VERTICAL_EXPAND_MIN_DP * density)
        val upDrag = -dy
        val progress = (upDrag / expandThreshold).coerceIn(0f, 1f)
        return VerticalDragVisuals(
            translationYOffset = dy * UPWARD_DRAG_DAMPING,
            scale = 1f + (MAX_VERTICAL_EXPAND_SCALE - 1f) * progress,
            alpha = 1f,
            crossedThreshold = upDrag >= expandThreshold,
        )
    }

    @Suppress("LongParameterList")
    fun shouldDismiss(
        x: Float,
        width: Int,
        safeLeft: Int,
        safeRight: Int,
        velocityX: Float,
        density: Float,
    ): Boolean {
        val leftOverflow = (safeLeft - x).coerceAtLeast(0f)
        val rightOverflow = (x + width - safeRight).coerceAtLeast(0f)
        val overflowRatio = max(leftOverflow, rightOverflow) / max(1, width)
        val flingThreshold = FLING_DISMISS_VELOCITY_DP * density
        val flungLeft = velocityX <= -flingThreshold && leftOverflow > 0f
        val flungRight = velocityX >= flingThreshold && rightOverflow > 0f
        return overflowRatio >= DISMISS_EDGE_OVERFLOW_RATIO || flungLeft || flungRight
    }

    fun dismissAlpha(
        x: Float,
        width: Int,
        safeLeft: Int,
        safeRight: Int,
    ): Float {
        val overflow = max(
            (safeLeft - x).coerceAtLeast(0f),
            (x + width - safeRight).coerceAtLeast(0f),
        )
        val ratio = (overflow / max(1, width)) / DISMISS_EDGE_OVERFLOW_RATIO
        return (1f - ratio.coerceIn(0f, 1f) * (1f - MIN_DRAG_ALPHA))
            .coerceIn(MIN_DRAG_ALPHA, 1f)
            .takeIf { abs(overflow) > 0f } ?: 1f
    }
}
