package org.jellyfin.mobile.player.ui

import android.graphics.Outline
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.core.graphics.Insets
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

@Suppress("MagicNumber", "LongParameterList")
class MiniPlayerHelper(
    private val playerContainer: View,
    private val miniOverlay: MiniPlayerTouchLayout,
    private val onTap: () -> Unit,
    private val onExpand: () -> Unit,
    private val onDismiss: () -> Unit,
    private val onInteractionChanged: (Boolean) -> Unit,
) {
    private enum class DragAxis {
        NONE,
        VERTICAL,
        HORIZONTAL,
    }

    private val density = playerContainer.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(playerContainer.context).scaledTouchSlop.toFloat()
    private val marginPx = (16f * density).roundToInt()
    private val cornerRadiusPx = 12f * density
    private val elevationPx = 12f * density

    private val scaleDetector = ScaleGestureDetector(playerContainer.context, PinchListener())
    private var velocityTracker: VelocityTracker? = null

    private var lastParentWidth = 0
    private var lastParentHeight = 0
    private var lastSafeLeft = marginPx
    private var lastSafeTop = marginPx
    private var lastSafeRight = marginPx
    private var lastSafeBottom = marginPx
    private var lastAspectRatio = MiniPlayerGeometry.DEFAULT_ASPECT

    private var userWidthScale = 1f
    private var anchoredLeft = false
    private var cornerX = 0f
    private var cornerY = 0f

    private var downRawX = 0f
    private var downRawY = 0f
    private var downTranslationX = 0f
    private var downTranslationY = 0f
    private var dragging = false
    private var pinching = false
    private var gestureAxis = DragAxis.NONE
    private var hapticFiredForDrag = false
    private var interacting = false

    private val roundedOutlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
        }
    }

    init {
        miniOverlay.touchHandler = ::handleTouch
    }

    fun enterMiniMode(aspectRatio: Float, safeInsets: Insets) {
        lastAspectRatio = aspectRatio
        userWidthScale = 1f
        anchoredLeft = false
        val parent = playerContainer.parent as? View ?: return
        if (parent.width == 0 || parent.height == 0) {
            parent.post { applyMiniLayout(aspectRatio, safeInsets, animateEnter = true) }
        } else {
            applyMiniLayout(aspectRatio, safeInsets, animateEnter = true)
        }
    }

    fun reclamp(aspectRatio: Float, safeInsets: Insets) {
        lastAspectRatio = aspectRatio
        applyMiniLayout(aspectRatio, safeInsets, animateEnter = false)
    }

    fun exitMiniMode(animate: Boolean = true) {
        notifyInteraction(false)
        recycleTracker()
        playerContainer.animate().cancel()
        val parent = playerContainer.parent as? View
        val parentW = (parent?.width ?: lastParentWidth).toFloat()
        val parentH = (parent?.height ?: lastParentHeight).toFloat()
        val currentW = playerContainer.width * playerContainer.scaleX
        val currentH = playerContainer.height * playerContainer.scaleY
        val currentCenterX = playerContainer.translationX + playerContainer.width / 2f
        val currentCenterY = playerContainer.translationY + playerContainer.height / 2f

        playerContainer.outlineProvider = ViewOutlineProvider.BACKGROUND
        playerContainer.clipToOutline = false
        playerContainer.elevation = 0f
        playerContainer.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )

        if (animate && currentW > 0f && parentW > 0f && parentH > 0f) {
            playerContainer.pivotX = parentW / 2f
            playerContainer.pivotY = parentH / 2f
            playerContainer.scaleX = (currentW / parentW).coerceIn(0.15f, 1f)
            playerContainer.scaleY = (currentH / parentH).coerceIn(0.15f, 1f)
            playerContainer.translationX = currentCenterX - parentW / 2f
            playerContainer.translationY = currentCenterY - parentH / 2f
            playerContainer.alpha = 1f
            playerContainer.animate()
                .translationX(0f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(220L)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction(::resetVisualTransform)
                .start()
        } else {
            resetVisualTransform()
        }
    }

    private fun applyMiniLayout(aspectRatio: Float, safeInsets: Insets, animateEnter: Boolean) {
        val parent = playerContainer.parent as? View ?: return
        val parentWidth = parent.width
        val parentHeight = parent.height
        if (parentWidth <= 0 || parentHeight <= 0) return

        lastParentWidth = parentWidth
        lastParentHeight = parentHeight
        lastSafeLeft = safeInsets.left + marginPx
        lastSafeTop = safeInsets.top + marginPx
        lastSafeRight = (parentWidth - safeInsets.right - marginPx).coerceAtLeast(lastSafeLeft + 1)
        lastSafeBottom = (parentHeight - safeInsets.bottom - marginPx).coerceAtLeast(lastSafeTop + 1)

        val (miniWidth, miniHeight) = MiniPlayerGeometry.computeMiniSize(
            parentWidth = parentWidth,
            parentHeight = parentHeight,
            density = density,
            aspectRatio = aspectRatio,
            widthScale = userWidthScale,
        )

        playerContainer.animate().cancel()
        playerContainer.layoutParams = FrameLayout.LayoutParams(miniWidth, miniHeight, Gravity.TOP or Gravity.START)
        playerContainer.outlineProvider = roundedOutlineProvider
        playerContainer.clipToOutline = true
        playerContainer.elevation = elevationPx

        val maxX = (lastSafeRight - miniWidth).toFloat().coerceAtLeast(lastSafeLeft.toFloat())
        cornerX = if (anchoredLeft) lastSafeLeft.toFloat() else maxX
        cornerY = MiniPlayerGeometry.bottomAlignedY(miniHeight, lastSafeTop, lastSafeBottom)

        playerContainer.pivotX = miniWidth / 2f
        playerContainer.pivotY = miniHeight / 2f

        if (animateEnter) {
            playerContainer.translationX = cornerX
            playerContainer.translationY = cornerY
            playerContainer.scaleX = 1.40f
            playerContainer.scaleY = 1.40f
            playerContainer.alpha = 0.6f
            playerContainer.animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(200L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        } else {
            playerContainer.translationX = cornerX
            playerContainer.translationY = cornerY
            playerContainer.scaleX = 1f
            playerContainer.scaleY = 1f
            playerContainer.alpha = 1f
        }
    }

    @Suppress("ReturnCount")
    private fun handleTouch(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        if (scaleDetector.isInProgress || event.pointerCount >= 2) {
            pinching = true
            dragging = false
            gestureAxis = DragAxis.NONE
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                playerContainer.animate().cancel()
                downRawX = event.rawX
                downRawY = event.rawY
                downTranslationX = playerContainer.translationX
                downTranslationY = playerContainer.translationY
                dragging = false
                pinching = false
                gestureAxis = DragAxis.NONE
                hapticFiredForDrag = false
                recycleTracker()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                notifyInteraction(true)
            }
            MotionEvent.ACTION_MOVE -> if (!pinching) {
                handleMove(event)
            }
            MotionEvent.ACTION_UP -> handleUp(event)
            MotionEvent.ACTION_CANCEL -> {
                val hadGesture = dragging || pinching
                dragging = false
                pinching = false
                gestureAxis = DragAxis.NONE
                recycleTracker()
                notifyInteraction(false)
                if (hadGesture) snapBack()
            }
        }
        return true
    }

    private fun handleMove(event: MotionEvent) {
        velocityTracker?.addMovement(event)
        val dx = event.rawX - downRawX
        val dy = event.rawY - downRawY
        if (!dragging) {
            if (hypot(dx, dy) < touchSlop) return
            dragging = true
            gestureAxis = if (abs(dy) >= abs(dx)) DragAxis.VERTICAL else DragAxis.HORIZONTAL
        }

        val width = playerContainer.width.coerceAtLeast(1)
        val height = playerContainer.height.coerceAtLeast(1)
        if (gestureAxis == DragAxis.VERTICAL) {
            val visuals = MiniPlayerGeometry.verticalDragVisuals(dy, height, density)
            playerContainer.pivotX = width / 2f
            playerContainer.pivotY = height / 2f
            playerContainer.translationX = cornerX
            playerContainer.translationY = cornerY + visuals.translationYOffset
            playerContainer.scaleX = visuals.scale
            playerContainer.scaleY = visuals.scale
            playerContainer.alpha = visuals.alpha
            if (visuals.crossedThreshold && !hapticFiredForDrag) {
                miniOverlay.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            hapticFiredForDrag = visuals.crossedThreshold
        } else if (gestureAxis == DragAxis.HORIZONTAL) {
            val targetX = downTranslationX + dx
            playerContainer.translationX = targetX
            playerContainer.translationY = cornerY
            playerContainer.alpha = MiniPlayerGeometry.dismissAlpha(targetX, width, lastSafeLeft, lastSafeRight)
        }
    }

    private fun handleUp(event: MotionEvent) {
        notifyInteraction(false)
        if (pinching) {
            pinching = false
            dragging = false
            gestureAxis = DragAxis.NONE
            recycleTracker()
            snapBack()
            return
        }
        if (!dragging) {
            recycleTracker()
            gestureAxis = DragAxis.NONE
            onTap()
            return
        }

        val tracker = velocityTracker
        tracker?.addMovement(event)
        tracker?.computeCurrentVelocity(1000)
        val vx = tracker?.xVelocity ?: 0f
        val vy = tracker?.yVelocity ?: 0f
        recycleTracker()

        val dy = event.rawY - downRawY
        val activeAxis = gestureAxis
        dragging = false
        gestureAxis = DragAxis.NONE

        when (activeAxis) {
            DragAxis.VERTICAL -> when (
                MiniPlayerGeometry.evaluateVerticalRelease(dy, vy, playerContainer.height, density)
            ) {
                VerticalAction.DISMISS -> animateVerticalDismiss()
                VerticalAction.EXPAND -> onExpand()
                VerticalAction.SNAP_BACK -> snapBack()
            }
            DragAxis.HORIZONTAL -> {
                val curX = playerContainer.translationX
                val width = playerContainer.width
                if (MiniPlayerGeometry.shouldDismiss(curX, width, lastSafeLeft, lastSafeRight, vx, density)) {
                    animateHorizontalDismiss(vx)
                } else {
                    val snappedX = MiniPlayerGeometry.snapBottomCornerX(
                        x = curX,
                        width = width,
                        safeLeft = lastSafeLeft,
                        safeRight = lastSafeRight,
                        velocityX = vx,
                    )
                    anchoredLeft = snappedX <= lastSafeLeft + 1f
                    cornerX = snappedX
                    snapBack()
                }
            }
            DragAxis.NONE -> snapBack()
        }
    }

    private fun animateVerticalDismiss() {
        playerContainer.animate().cancel()
        val offscreenY = (lastParentHeight + playerContainer.height * 0.25f)
            .coerceAtLeast(playerContainer.translationY + playerContainer.height)
        playerContainer.animate()
            .translationY(offscreenY)
            .scaleX(0.82f)
            .scaleY(0.82f)
            .alpha(0f)
            .setDuration(160L)
            .setInterpolator(AccelerateInterpolator())
            .withEndAction {
                resetVisualTransform()
                onDismiss()
            }
            .start()
    }

    private fun animateHorizontalDismiss(velocityX: Float) {
        playerContainer.animate().cancel()
        val width = playerContainer.width
        val currentCenter = playerContainer.translationX + width / 2f
        val mid = (lastSafeLeft + lastSafeRight) / 2f
        val dismissLeft = velocityX < -100f || (velocityX <= 100f && currentCenter < mid)
        val offscreenX = if (dismissLeft) -(width + marginPx).toFloat() else (lastParentWidth + marginPx).toFloat()
        playerContainer.animate()
            .translationX(offscreenX)
            .alpha(0f)
            .setDuration(160L)
            .setInterpolator(AccelerateInterpolator())
            .withEndAction {
                resetVisualTransform()
                onDismiss()
            }
            .start()
    }

    private fun snapBack() {
        playerContainer.animate().cancel()
        playerContainer.animate()
            .translationX(cornerX)
            .translationY(cornerY)
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(200L)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun notifyInteraction(active: Boolean) {
        if (interacting != active) {
            interacting = active
            onInteractionChanged(active)
        }
    }

    private fun recycleTracker() {
        velocityTracker?.recycle()
        velocityTracker = null
    }

    private fun resetVisualTransform() {
        playerContainer.translationX = 0f
        playerContainer.translationY = 0f
        playerContainer.scaleX = 1f
        playerContainer.scaleY = 1f
        playerContainer.alpha = 1f
    }

    private inner class PinchListener : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            userWidthScale = (userWidthScale * detector.scaleFactor).coerceIn(
                MiniPlayerGeometry.MIN_USER_SCALE,
                MiniPlayerGeometry.MAX_USER_SCALE,
            )
            applyMiniLayout(
                aspectRatio = lastAspectRatio,
                safeInsets = Insets.of(
                    lastSafeLeft - marginPx,
                    lastSafeTop - marginPx,
                    lastParentWidth - lastSafeRight - marginPx,
                    lastParentHeight - lastSafeBottom - marginPx,
                ),
                animateEnter = false,
            )
            return true
        }
    }
}
