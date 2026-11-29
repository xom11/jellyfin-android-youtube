package org.jellyfin.mobile.player.ui

import android.annotation.SuppressLint
import android.graphics.Outline
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.core.graphics.Insets
import androidx.core.view.doOnLayout
import kotlin.math.hypot
import kotlin.math.roundToInt

@Suppress("MagicNumber")
object MiniPlayerGeometry {
    private const val MIN_WIDTH_DP = 200f
    private const val MAX_WIDTH_DP = 320f
    private const val WIDTH_RATIO = 0.30f
    private const val MAX_PORTRAIT_WIDTH_RATIO = 0.55f
    private const val MAX_HEIGHT_RATIO = 0.35f
    private const val MIN_ASPECT = 0.6f
    private const val MAX_ASPECT = 2.4f
    private const val DEFAULT_ASPECT = 16f / 9f
    private const val VELOCITY_LOOKAHEAD_SEC = 0.08f
    private const val DISMISS_EDGE_OVERFLOW_RATIO = 0.35f
    private const val FLING_DISMISS_VELOCITY_DP = 900f
    private const val MIN_DRAG_ALPHA = 0.25f

    fun computeMiniSize(
        parentWidth: Int,
        parentHeight: Int,
        aspectRatio: Float,
        density: Float,
    ): Pair<Int, Int> {
        if (parentWidth <= 0 || parentHeight <= 0) return 0 to 0
        val minWidth = (MIN_WIDTH_DP * density).roundToInt()
        val maxWidth = minOf((MAX_WIDTH_DP * density).roundToInt(), (parentWidth * MAX_PORTRAIT_WIDTH_RATIO).roundToInt())
            .coerceAtLeast(1)
        val rawWidth = (parentWidth * WIDTH_RATIO).roundToInt()
        val width = rawWidth.coerceIn(minOf(minWidth, maxWidth), maxWidth)

        val safeAspect = aspectRatio.takeIf { it.isFinite() && it > 0f }?.coerceIn(MIN_ASPECT, MAX_ASPECT) ?: DEFAULT_ASPECT
        val maxHeight = (parentHeight * MAX_HEIGHT_RATIO).roundToInt().coerceAtLeast(1)
        val height = (width / safeAspect).roundToInt().coerceIn(1, maxHeight)
        return width to height
    }

    @Suppress("LongParameterList")
    fun snapToNearestCorner(
        x: Float,
        y: Float,
        width: Int,
        height: Int,
        safeLeft: Int,
        safeTop: Int,
        safeRight: Int,
        safeBottom: Int,
        velocityX: Float = 0f,
        velocityY: Float = 0f,
    ): Pair<Float, Float> {
        val minLeft = safeLeft.toFloat()
        val minTop = safeTop.toFloat()
        val maxLeft = maxOf(safeLeft, safeRight - width).toFloat()
        val maxTop = maxOf(safeTop, safeBottom - height).toFloat()

        val projectedX = x + velocityX * VELOCITY_LOOKAHEAD_SEC
        val projectedY = y + velocityY * VELOCITY_LOOKAHEAD_SEC

        val corners = arrayOf(
            minLeft to minTop,
            maxLeft to minTop,
            minLeft to maxTop,
            maxLeft to maxTop,
        )

        var best = corners[0]
        var bestDist = Float.MAX_VALUE
        for (corner in corners) {
            val dx = projectedX - corner.first
            val dy = projectedY - corner.second
            val dist = dx * dx + dy * dy
            if (dist < bestDist) {
                bestDist = dist
                best = corner
            }
        }
        return best
    }

    fun shouldDismiss(
        x: Float,
        width: Int,
        parentWidth: Int,
        velocityX: Float,
        density: Float,
    ): Boolean {
        if (width <= 0 || parentWidth <= 0) return false
        val flingThreshold = FLING_DISMISS_VELOCITY_DP * density
        val pastLeft = x < -width * DISMISS_EDGE_OVERFLOW_RATIO || (x < 0f && velocityX < -flingThreshold)
        val pastRight = x + width > parentWidth + width * DISMISS_EDGE_OVERFLOW_RATIO ||
            (x + width > parentWidth && velocityX > flingThreshold)
        return pastLeft || pastRight
    }

    fun dismissAlpha(x: Float, width: Int, parentWidth: Int): Float {
        if (width <= 0) return 1f
        val overflow = when {
            x < 0f -> -x
            x + width > parentWidth -> (x + width) - parentWidth
            else -> 0f
        }
        val fraction = (overflow / width.toFloat()).coerceIn(0f, 1f)
        return (1f - fraction * (1f - MIN_DRAG_ALPHA)).coerceIn(MIN_DRAG_ALPHA, 1f)
    }
}

@Suppress("MagicNumber", "ClickableViewAccessibility")
class MiniPlayerHelper(
    private val playerContainer: View,
    private val miniOverlay: View,
    private val onExpand: () -> Unit,
    private val onDismiss: () -> Unit,
) {
    private val resources = playerContainer.resources
    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(playerContainer.context).scaledTouchSlop
    private val marginPx = (16f * density).roundToInt()
    private val cornerRadiusPx = 12f * density
    private val elevationPx = 12f * density

    private var active = false
    private var cornerSnapRight = true
    private var cornerSnapBottom = true
    private var miniWidth = 0
    private var miniHeight = 0
    private var lastParentWidth = 0
    private var lastParentHeight = 0
    private var lastSafeLeft = 0
    private var lastSafeTop = 0
    private var lastSafeRight = 0
    private var lastSafeBottom = 0

    private var downRawX = 0f
    private var downRawY = 0f
    private var startTransX = 0f
    private var startTransY = 0f
    private var isDragging = false
    private var velocityTracker: VelocityTracker? = null

    init {
        miniOverlay.setOnTouchListener { _, event ->
            handleTouch(event)
        }
    }

    fun enterMiniMode(aspectRatio: Float, safeInsets: Insets) {
        active = true
        cornerSnapRight = true
        cornerSnapBottom = true
        val parent = playerContainer.parent as? View ?: return
        if (parent.width > 0 && parent.height > 0) {
            applyLayoutAndSnap(parent.width, parent.height, aspectRatio, safeInsets, animateEnter = true)
        } else {
            parent.doOnLayout { laidOut ->
                if (active) {
                    applyLayoutAndSnap(laidOut.width, laidOut.height, aspectRatio, safeInsets, animateEnter = true)
                }
            }
        }
    }

    fun reclamp(aspectRatio: Float, safeInsets: Insets) {
        if (!active) return
        val parent = playerContainer.parent as? View ?: return
        if (parent.width > 0 && parent.height > 0) {
            applyLayoutAndSnap(parent.width, parent.height, aspectRatio, safeInsets, animateEnter = false)
        }
    }

    fun exitMiniMode() {
        active = false
        recycleTracker()
        playerContainer.animate().cancel()
        playerContainer.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        playerContainer.translationX = 0f
        playerContainer.translationY = 0f
        playerContainer.scaleX = 1f
        playerContainer.scaleY = 1f
        playerContainer.alpha = 1f
        playerContainer.clipToOutline = false
        playerContainer.outlineProvider = null
        playerContainer.elevation = 0f
    }

    private fun applyLayoutAndSnap(
        parentWidth: Int,
        parentHeight: Int,
        aspectRatio: Float,
        safeInsets: Insets,
        animateEnter: Boolean,
    ) {
        val (w, h) = MiniPlayerGeometry.computeMiniSize(parentWidth, parentHeight, aspectRatio, density)
        if (w <= 0 || h <= 0) return

        miniWidth = w
        miniHeight = h
        lastParentWidth = parentWidth
        lastParentHeight = parentHeight
        lastSafeLeft = safeInsets.left + marginPx
        lastSafeTop = safeInsets.top + marginPx
        lastSafeRight = (parentWidth - safeInsets.right - marginPx).coerceAtLeast(lastSafeLeft)
        lastSafeBottom = (parentHeight - safeInsets.bottom - marginPx).coerceAtLeast(lastSafeTop)

        playerContainer.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.TOP or Gravity.START)
        playerContainer.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
            }
        }
        playerContainer.clipToOutline = true
        playerContainer.elevation = elevationPx

        val targetX = if (cornerSnapRight) maxOf(lastSafeLeft, lastSafeRight - w).toFloat() else lastSafeLeft.toFloat()
        val targetY = if (cornerSnapBottom) maxOf(lastSafeTop, lastSafeBottom - h).toFloat() else lastSafeTop.toFloat()

        playerContainer.animate().cancel()
        playerContainer.translationX = targetX
        playerContainer.translationY = targetY
        if (animateEnter) {
            playerContainer.scaleX = 1.08f
            playerContainer.scaleY = 1.08f
            playerContainer.alpha = 0.85f
            playerContainer.animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(160L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        } else {
            playerContainer.scaleX = 1f
            playerContainer.scaleY = 1f
            playerContainer.alpha = 1f
        }
    }

    private fun handleTouch(event: MotionEvent): Boolean {
        if (!active) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                playerContainer.animate().cancel()
                recycleTracker()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                downRawX = event.rawX
                downRawY = event.rawY
                startTransX = playerContainer.translationX
                startTransY = playerContainer.translationY
                isDragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!isDragging && hypot(dx, dy) >= touchSlop) {
                    isDragging = true
                }
                if (isDragging) {
                    val maxTop = maxOf(lastSafeTop, lastSafeBottom - miniHeight).toFloat()
                    val newX = startTransX + dx
                    val newY = (startTransY + dy).coerceIn(lastSafeTop.toFloat(), maxTop)
                    playerContainer.translationX = newX
                    playerContainer.translationY = newY
                    playerContainer.alpha = MiniPlayerGeometry.dismissAlpha(newX, miniWidth, lastParentWidth)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val tracker = velocityTracker
                tracker?.addMovement(event)
                tracker?.computeCurrentVelocity(1000)
                val vx = tracker?.xVelocity ?: 0f
                val vy = tracker?.yVelocity ?: 0f
                recycleTracker()

                if (!isDragging) {
                    onExpand()
                } else if (MiniPlayerGeometry.shouldDismiss(playerContainer.translationX, miniWidth, lastParentWidth, vx, density)) {
                    animateDismiss(vx)
                } else {
                    snapBack(vx, vy)
                }
                isDragging = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                recycleTracker()
                isDragging = false
                snapBack(0f, 0f)
                return true
            }
        }
        return false
    }

    private fun animateDismiss(velocityX: Float) {
        val currentX = playerContainer.translationX
        val slideLeft = currentX + miniWidth / 2f < lastParentWidth / 2f || velocityX < 0f
        val offscreenX = if (slideLeft) -miniWidth * 1.25f else lastParentWidth + miniWidth * 0.25f
        playerContainer.animate()
            .translationX(offscreenX)
            .alpha(0f)
            .setDuration(160L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction { onDismiss() }
            .start()
    }

    private fun snapBack(velocityX: Float, velocityY: Float) {
        val (targetX, targetY) = MiniPlayerGeometry.snapToNearestCorner(
            x = playerContainer.translationX,
            y = playerContainer.translationY,
            width = miniWidth,
            height = miniHeight,
            safeLeft = lastSafeLeft,
            safeTop = lastSafeTop,
            safeRight = lastSafeRight,
            safeBottom = lastSafeBottom,
            velocityX = velocityX,
            velocityY = velocityY,
        )
        val midX = (lastSafeLeft + maxOf(lastSafeLeft, lastSafeRight - miniWidth)) / 2f
        val midY = (lastSafeTop + maxOf(lastSafeTop, lastSafeBottom - miniHeight)) / 2f
        cornerSnapRight = targetX > midX
        cornerSnapBottom = targetY > midY

        playerContainer.animate()
            .translationX(targetX)
            .translationY(targetY)
            .alpha(1f)
            .setDuration(200L)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun recycleTracker() {
        velocityTracker?.recycle()
        velocityTracker = null
    }
}
