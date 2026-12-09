package org.jellyfin.mobile.player.ui

import android.content.res.Configuration
import android.media.AudioManager
import android.provider.Settings
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.VelocityTracker
import android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
import android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.getSystemService
import androidx.core.view.isVisible
import androidx.core.view.postDelayed
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import org.jellyfin.mobile.R
import org.jellyfin.mobile.app.AppPreferences
import org.jellyfin.mobile.databinding.FragmentPlayerBinding
import org.jellyfin.mobile.utils.Constants
import org.jellyfin.mobile.utils.brightness
import org.jellyfin.mobile.utils.dip
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

class PlayerGestureHelper(
    private val fragment: PlayerFragment,
    private val playerBinding: FragmentPlayerBinding,
    private val playerLockScreenHelper: PlayerLockScreenHelper,
) : KoinComponent {
    private val appPreferences: AppPreferences by inject()
    private val audioManager: AudioManager by lazy { fragment.requireActivity().getSystemService()!! }
    private val playerView: PlayerView by playerBinding::playerView
    private val gestureIndicatorOverlayLayout: LinearLayout by playerBinding::gestureOverlayLayout
    private val gestureIndicatorOverlayImage: ImageView by playerBinding::gestureOverlayImage
    private val gestureIndicatorOverlayText: TextView by playerBinding::gestureOverlayText
    private val gestureIndicatorOverlayProgress: ProgressBar by playerBinding::gestureOverlayProgress
    private val seekOverlayLayout: LinearLayout by playerBinding::seekOverlayLayout
    private val seekOverlayImage: ImageView by playerBinding::seekOverlayImage
    private val seekOverlayText: TextView by playerBinding::seekOverlayText
    private val seekPositionText: TextView by playerBinding::seekPositionText
    private val seekOverlayProgress: ProgressBar by playerBinding::seekOverlayProgress
    private var isOnPressingSpeedUp = false

    init {
        if (appPreferences.exoPlayerRememberBrightness) {
            fragment.requireActivity().window.brightness = appPreferences.exoPlayerBrightness
        }
    }

    /**
     * Tracks whether video content should fill the screen, cutting off unwanted content on the sides.
     * Useful on wide-screen phones to remove black bars from some movies.
     */
    private var isZoomEnabled = false
    private var activeVerticalZone: VerticalSwipeZone? = null
    private var shortsDragRawDeltaY = 0f
    private var velocityTracker: VelocityTracker? = null
    private var multiTouchCancelled = false

    /**
     * Tracks a value during a swipe gesture (between multiple onScroll calls).
     * When the gesture starts it's reset to an initial value and gets increased or decreased
     * (depending on the direction) as the gesture progresses.
     */
    private var swipeGestureValueTracker = -1f

    private enum class GestureDirection {
        NONE,
        HORIZONTAL,
        VERTICAL,
    }

    /**
     * Tracks the current active swipe gesture.
     */
    private var currentGesture = GestureDirection.NONE

    /**
     * Tracks whether a horizontal swipe seek gesture is in progress.
     */
    private var isHorizontalSeeking = false

    /**
     * Tracks whether a top-zone horizontal swipe speed gesture is in progress.
     */
    private var isHorizontalSpeedAdjusting = false

    private var speedScrollAccumulator: SpeedScrollAccumulator? = null

    /**
     * Tracks accumulated seek time during horizontal swipe (in milliseconds).
     */
    private var seekTimeAccumulator = 0L

    /**
     * Tracks the initial playback position when seek gesture started.
     */
    private var seekStartPosition = 0L

    /**
     * Tracks total duration of current media.
     */
    private var mediaDuration = 0L

    /**
     * Runnable that hides [playerView] controller
     */
    private val hidePlayerViewControllerAction = Runnable {
        playerView.hideController()
    }

    /**
     * Runnable that hides [gestureIndicatorOverlayLayout]
     */
    private val hideGestureIndicatorOverlayAction = Runnable {
        gestureIndicatorOverlayLayout.isVisible = false
    }

    /**
     * Runnable that hides [seekOverlayLayout]
     */
    private val hideSeekOverlayAction = Runnable {
        seekOverlayLayout.isVisible = false
    }

    /**
     * Handles taps when controls are locked
     */
    private val unlockDetector = GestureDetector(
        playerView.context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                playerLockScreenHelper.peekUnlockButton()
                return true
            }
        },
    )

    /**
     * Handles double tap to seek and brightness/volume gestures
     */
    private val gestureDetector = GestureDetector(
        playerView.context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                val viewWidth = playerView.measuredWidth
                val viewHeight = playerView.measuredHeight
                val viewCenterX = viewWidth / 2
                val viewCenterY = viewHeight / 2
                val isFastForward = e.x.toInt() > viewCenterX

                // Show ripple effect
                playerBinding.seekRippleOverlay.foreground?.apply {
                    val left = if (isFastForward) viewCenterX else 0
                    val right = if (isFastForward) viewWidth else viewCenterX
                    setBounds(left, viewCenterY - viewCenterX / 2, right, viewCenterY + viewCenterX / 2)
                    setHotspot(e.x, e.y)
                    state = intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed)
                    playerView.postDelayed(Constants.DOUBLE_TAP_RIPPLE_DURATION_MS) {
                        state = IntArray(0)
                    }
                }

                // Fast-forward/rewind
                with(fragment) { if (isFastForward) onFastForward() else onRewind() }

                // Cancel previous runnable to not hide controller while seeking
                playerView.removeCallbacks(hidePlayerViewControllerAction)

                // Ensure controller gets hidden after seeking
                playerView.postDelayed(hidePlayerViewControllerAction, Constants.DEFAULT_CONTROLS_TIMEOUT_MS.toLong())
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                playerView.apply {
                    if (!isControllerFullyVisible) showController() else hideController()
                }
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                if (!appPreferences.exoPlayerAllowPressSpeedUp) {
                    return
                }

                with(fragment) {
                    isOnPressingSpeedUp = true
                    onPressSpeedUp(true)
                }
                playerView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                showSpeedOverlay(Constants.HOLD_SPEEDUP_MULTIPLIER)
            }

            override fun onScroll(
                firstEvent: MotionEvent?,
                currentEvent: MotionEvent,
                distanceX: Float,
                distanceY: Float,
            ): Boolean {
                if (firstEvent == null) return false

                // Check whether swipe was started in excluded regions (top/bottom edges)
                val exclusionTop = playerView.resources.dip(Constants.SWIPE_GESTURE_EXCLUSION_SIZE_TOP)
                val exclusionBottom = playerView.resources.dip(Constants.SWIPE_GESTURE_EXCLUSION_SIZE_VERTICAL)
                if (
                    firstEvent.y < exclusionTop ||
                    firstEvent.y > playerView.height - exclusionBottom
                ) {
                    return false
                }

                // Determine/lock gesture direction
                if (currentGesture == GestureDirection.NONE) {
                    val deltaX = currentEvent.x - firstEvent.x
                    val deltaY = currentEvent.y - firstEvent.y
                    currentGesture = when (ShortsGestureGeometry.resolveSwipeAxis(deltaX, deltaY)) {
                        SwipeAxis.HORIZONTAL -> GestureDirection.HORIZONTAL
                        SwipeAxis.VERTICAL -> GestureDirection.VERTICAL
                        SwipeAxis.NONE -> return false
                    }
                }

                return when (currentGesture) {
                    GestureDirection.HORIZONTAL -> handleHorizontalSwipe(
                        firstEvent = firstEvent,
                        distanceX = distanceX,
                        exclusionTop = exclusionTop,
                        exclusionBottom = exclusionBottom,
                    )
                    GestureDirection.VERTICAL -> handleVerticalSwipe(firstEvent, currentEvent, distanceY)
                    GestureDirection.NONE -> false
                }
            }
        },
    )

    /**
     * Handles scale/zoom gesture
     */
    private val zoomGestureDetector = ScaleGestureDetector(
        playerView.context,
        object : ScaleGestureDetector.OnScaleGestureListener {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean = fragment.isLandscape()

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val scaleFactor = detector.scaleFactor
                if (abs(scaleFactor - Constants.ZOOM_SCALE_BASE) > Constants.ZOOM_SCALE_THRESHOLD) {
                    isZoomEnabled = scaleFactor > 1
                    updateZoomMode(isZoomEnabled)
                }
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) = Unit
        },
    ).apply { isQuickScaleEnabled = false }

    init {
        @Suppress("ClickableViewAccessibility")
        playerView.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                multiTouchCancelled = false
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain()?.apply { addMovement(event) }
            } else if (event.pointerCount > 1 && !multiTouchCancelled) {
                multiTouchCancelled = true
                cancelActiveCenterSwipe()
            } else if (
                event.actionMasked == MotionEvent.ACTION_MOVE &&
                event.pointerCount == 1 &&
                !multiTouchCancelled
            ) {
                velocityTracker?.addMovement(event)
            }

            if (playerView.useController) {
                when {
                    event.pointerCount == 1 && !multiTouchCancelled -> gestureDetector.onTouchEvent(event)
                    event.pointerCount == 2 -> zoomGestureDetector.onTouchEvent(event)
                }
            } else {
                unlockDetector.onTouchEvent(event)
            }
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                if (isOnPressingSpeedUp) {
                    isOnPressingSpeedUp = false
                    with(fragment) {
                        onPressSpeedUp(false)
                    }
                    showSpeedOverlay(fragment.currentPlaybackSpeed)
                }

                if (
                    !multiTouchCancelled &&
                    currentGesture == GestureDirection.VERTICAL &&
                    activeVerticalZone == VerticalSwipeZone.CENTER_SWITCH
                ) {
                    val velocityY = velocityTracker?.let { tracker ->
                        tracker.computeCurrentVelocity(VELOCITY_UNITS_PER_SEC)
                        tracker.yVelocity
                    } ?: 0f
                    val outcome = if (event.actionMasked == MotionEvent.ACTION_UP) {
                        ShortsGestureGeometry.resolveSwipeOutcome(
                            rawDeltaY = shortsDragRawDeltaY,
                            velocityYPxPerSec = velocityY,
                            viewHeight = playerView.height,
                            hasPrevious = fragment.hasPreviousInQueue,
                            hasNext = fragment.hasNextInQueue,
                        )
                    } else {
                        ShortsSwipeOutcome.CANCEL
                    }
                    fragment.onCenterVerticalSwipeFinish(outcome)
                }

                // Handle horizontal seek gesture completion
                val isSeekCommitUp = !multiTouchCancelled &&
                    event.action == MotionEvent.ACTION_UP &&
                    currentGesture == GestureDirection.HORIZONTAL
                if (isSeekCommitUp && isHorizontalSeeking && seekTimeAccumulator != 0L) {
                    fragment.onSeekByOffset(seekTimeAccumulator)
                    seekOverlayLayout.apply {
                        removeCallbacks(hideSeekOverlayAction)
                        postDelayed(
                            hideSeekOverlayAction,
                            Constants.DEFAULT_CENTER_OVERLAY_TIMEOUT_MS.toLong(),
                        )
                    }
                }
                multiTouchCancelled = false
                currentGesture = GestureDirection.NONE
                activeVerticalZone = null
                shortsDragRawDeltaY = 0f
                velocityTracker?.recycle()
                velocityTracker = null
                isHorizontalSeeking = false
                isHorizontalSpeedAdjusting = false
                speedScrollAccumulator?.reset()
                speedScrollAccumulator = null
                seekTimeAccumulator = 0L
                seekStartPosition = 0L
                mediaDuration = 0L

                // Hide gesture indicator after timeout, if shown
                gestureIndicatorOverlayLayout.apply {
                    if (isVisible) {
                        removeCallbacks(hideGestureIndicatorOverlayAction)
                        postDelayed(
                            hideGestureIndicatorOverlayAction,
                            Constants.DEFAULT_CENTER_OVERLAY_TIMEOUT_MS.toLong(),
                        )
                    }
                }
                swipeGestureValueTracker = -1f
            }
            true
        }
    }

    private fun cancelActiveCenterSwipe() {
        if (currentGesture == GestureDirection.VERTICAL && activeVerticalZone == VerticalSwipeZone.CENTER_SWITCH) {
            fragment.onCenterVerticalSwipeFinish(ShortsSwipeOutcome.CANCEL)
        }
        currentGesture = GestureDirection.NONE
        activeVerticalZone = null
        shortsDragRawDeltaY = 0f
        velocityTracker?.recycle()
        velocityTracker = null
    }

    private fun handleHorizontalSwipe(
        firstEvent: MotionEvent,
        distanceX: Float,
        exclusionTop: Int,
        exclusionBottom: Int,
    ): Boolean {
        val exclusionSizeHorizontal = playerView.resources.dip(Constants.SWIPE_GESTURE_EXCLUSION_SIZE_HORIZONTAL)
        if (
            firstEvent.x < exclusionSizeHorizontal ||
            firstEvent.x > playerView.width - exclusionSizeHorizontal
        ) {
            return false
        }

        val inTopZone = appPreferences.exoPlayerAllowSpeedGesture && SpeedSwipeHelper.isInTopSpeedZone(
            startY = firstEvent.y,
            viewHeight = playerView.height,
            topExclusionPx = exclusionTop.toFloat(),
            bottomExclusionPx = exclusionBottom.toFloat(),
        )

        if (isHorizontalSpeedAdjusting || (!isHorizontalSeeking && inTopZone)) {
            return handleSpeedSwipe(distanceX)
        }

        if (appPreferences.exoPlayerAllowHorizontalGesture) {
            return handleSeekSwipe(distanceX)
        }

        resetHorizontalGestureState()
        return false
    }

    private fun handleSpeedSwipe(distanceX: Float): Boolean {
        seekOverlayLayout.isVisible = false
        seekOverlayLayout.removeCallbacks(hideSeekOverlayAction)

        val accumulator = speedScrollAccumulator ?: SpeedScrollAccumulator(
            playerView.resources.dip(appPreferences.exoPlayerSpeedSwipeSensitivityDp).toFloat().coerceAtLeast(1f),
        ).also { speedScrollAccumulator = it }

        isHorizontalSpeedAdjusting = true
        val steps = accumulator.add(-distanceX)
        if (steps != 0) {
            val newSpeed = SpeedSwipeHelper.stepSpeed(
                currentSpeed = fragment.currentPlaybackSpeed,
                steps = steps,
                stepInt = appPreferences.exoPlayerSpeedSwipeStep,
            )
            fragment.onSpeedSelected(newSpeed)
            playerView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        showSpeedOverlay(fragment.currentPlaybackSpeed)
        return true
    }

    private fun handleSeekSwipe(distanceX: Float): Boolean {
        // Hide vertical overlay
        gestureIndicatorOverlayLayout.isVisible = false
        gestureIndicatorOverlayLayout.removeCallbacks(hideGestureIndicatorOverlayAction)

        // Initialize seek start position on first swipe
        if (!isHorizontalSeeking) {
            val player = playerView.player
            if (player != null) {
                seekStartPosition = player.currentPosition
                mediaDuration = player.duration.coerceAtLeast(0)
            }
        }

        isHorizontalSeeking = true

        // Calculate seek time with non-linear acceleration
        // The further you swipe, the faster the seek time increases
        val baseSeekDeltaMs = (-distanceX * 1000 / Constants.HORIZONTAL_SWIPE_DISTANCE_PER_SECOND).toLong()

        // Apply acceleration based on accumulated distance
        // Use portrait acceleration (2x) for portrait mode, default for landscape
        val accelerationFactor = if (fragment.isLandscape()) {
            Constants.SEEK_ACCELERATION_FACTOR
        } else {
            Constants.SEEK_ACCELERATION_FACTOR_PORTRAIT
        }
        val currentSeekSeconds = abs(seekTimeAccumulator / 1000f)
        val accelerationMultiplier = 1f + (currentSeekSeconds / 30f) * (accelerationFactor - 1f)
        val acceleratedSeekDelta = (baseSeekDeltaMs * accelerationMultiplier).toLong()

        seekTimeAccumulator += acceleratedSeekDelta

        // Clamp the accumulated seek time to valid range
        val minSeek = -seekStartPosition
        val maxSeek = if (mediaDuration > 0) mediaDuration - seekStartPosition else Long.MAX_VALUE
        // Allow seeking up to media duration (if known). Do not enforce an artificial MAX_SEEK_TIME_MS limit.
        seekTimeAccumulator = seekTimeAccumulator.coerceIn(minSeek, maxSeek)

        // Update the seek overlay with mm:ss format
        val totalSeconds = abs(seekTimeAccumulator / 1000)
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        val timeFormatted = String.format(Locale.US, "%02d:%02d", minutes, seconds)
        val seekText = if (seekTimeAccumulator >= 0) "+$timeFormatted" else "-$timeFormatted"
        seekOverlayText.text = seekText

        // Update position text (current position / duration)
        val targetPosition = (seekStartPosition + seekTimeAccumulator).coerceIn(0, mediaDuration)
        seekPositionText.text = "${formatTime(targetPosition)} / ${formatTime(mediaDuration)}"

        // Update progress bar
        if (mediaDuration > 0) {
            seekOverlayProgress.max = 1000
            seekOverlayProgress.progress = (targetPosition * 1000 / mediaDuration).toInt()
        }

        // Set appropriate icon based on direction
        val iconRes = if (seekTimeAccumulator >= 0) {
            R.drawable.ic_fast_forward_black_32dp
        } else {
            R.drawable.ic_rewind_black_32dp
        }
        seekOverlayImage.setImageResource(iconRes)

        seekOverlayLayout.isVisible = true
        return true
    }

    private fun handleVerticalSwipe(
        firstEvent: MotionEvent,
        currentEvent: MotionEvent,
        distanceY: Float,
    ): Boolean {
        val zone = activeVerticalZone ?: ShortsGestureGeometry.resolveVerticalZone(
            startX = firstEvent.x,
            viewWidth = playerView.measuredWidth,
            centerSwitchEnabled = fragment.isCenterSwipeSwitchActive,
        ).also { activeVerticalZone = it }

        if (zone == VerticalSwipeZone.CENTER_SWITCH) {
            shortsDragRawDeltaY = currentEvent.y - firstEvent.y
            if (playerView.isControllerFullyVisible) {
                playerView.hideController()
            }
            seekOverlayLayout.isVisible = false
            seekOverlayLayout.removeCallbacks(hideSeekOverlayAction)
            gestureIndicatorOverlayLayout.isVisible = false
            gestureIndicatorOverlayLayout.removeCallbacks(hideGestureIndicatorOverlayAction)
            fragment.onCenterVerticalSwipeDrag(shortsDragRawDeltaY)
            return true
        }

        if (!appPreferences.exoPlayerAllowSwipeGestures) {
            return false
        }

        // Hide horizontal overlay
        seekOverlayLayout.isVisible = false
        seekOverlayLayout.removeCallbacks(hideSeekOverlayAction)
        gestureIndicatorOverlayLayout.removeCallbacks(hideGestureIndicatorOverlayAction)

        // Distance to swipe to go from min to max
        val distanceFull = playerView.measuredHeight * Constants.FULL_SWIPE_RANGE_SCREEN_RATIO
        val ratioChange = distanceY / distanceFull

        if (zone == VerticalSwipeZone.RIGHT_VOLUME) {
            handleVolumeSwipe(ratioChange)
        } else {
            handleBrightnessSwipe(ratioChange)
        }

        gestureIndicatorOverlayLayout.isVisible = true
        return true
    }

    private fun handleVolumeSwipe(ratioChange: Float) {
        val currentVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (swipeGestureValueTracker == -1f) swipeGestureValueTracker = currentVolume.toFloat()

        val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val change = ratioChange * maxVolume
        swipeGestureValueTracker = (swipeGestureValueTracker + change).coerceIn(0f, maxVolume.toFloat())

        val toSet = swipeGestureValueTracker.roundToInt().coerceIn(0, maxVolume)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, toSet, 0)

        val volumePercent = (toSet * Constants.PERCENT_MAX) / maxVolume.coerceAtLeast(1)
        gestureIndicatorOverlayImage.setImageResource(R.drawable.ic_volume_white_24dp)
        gestureIndicatorOverlayText.text = String.format(Locale.US, "%d%%", volumePercent)
        gestureIndicatorOverlayText.isVisible = true
        gestureIndicatorOverlayProgress.max = maxVolume
        gestureIndicatorOverlayProgress.progress = toSet
    }

    private fun handleBrightnessSwipe(ratioChange: Float) {
        val window = fragment.requireActivity().window
        val brightnessRange = BRIGHTNESS_OVERRIDE_OFF..BRIGHTNESS_OVERRIDE_FULL

        // Initialize on first swipe
        if (swipeGestureValueTracker == -1f) {
            val brightness = window.brightness
            swipeGestureValueTracker = when (brightness) {
                in brightnessRange -> brightness
                else -> {
                    Settings.System.getFloat(
                        fragment.requireActivity().contentResolver,
                        Settings.System.SCREEN_BRIGHTNESS,
                    ) / Constants.SCREEN_BRIGHTNESS_MAX
                }
            }
        }

        swipeGestureValueTracker = (swipeGestureValueTracker + ratioChange).coerceIn(brightnessRange)
        window.brightness = swipeGestureValueTracker
        if (appPreferences.exoPlayerRememberBrightness) {
            appPreferences.exoPlayerBrightness = swipeGestureValueTracker
        }
        fragment.onBrightnessChanged()

        val brightnessPercent = (swipeGestureValueTracker * Constants.PERCENT_MAX).roundToInt()
        gestureIndicatorOverlayImage.setImageResource(R.drawable.ic_brightness_white_24dp)
        gestureIndicatorOverlayText.text = String.format(Locale.US, "%d%%", brightnessPercent)
        gestureIndicatorOverlayText.isVisible = true
        gestureIndicatorOverlayProgress.max = Constants.PERCENT_MAX
        gestureIndicatorOverlayProgress.progress = (swipeGestureValueTracker * Constants.PERCENT_MAX).toInt()
    }

    private fun resetHorizontalGestureState() {
        currentGesture = GestureDirection.NONE
        isHorizontalSeeking = false
        isHorizontalSpeedAdjusting = false
        speedScrollAccumulator?.reset()
        speedScrollAccumulator = null
        seekTimeAccumulator = 0L
        seekStartPosition = 0L
        mediaDuration = 0L
        seekOverlayLayout.isVisible = false
    }

    private fun showSpeedOverlay(speed: Float) {
        gestureIndicatorOverlayLayout.removeCallbacks(hideGestureIndicatorOverlayAction)
        gestureIndicatorOverlayImage.setImageResource(R.drawable.ic_slow_motion_video_white_24dp)
        gestureIndicatorOverlayText.text = SpeedSwipeHelper.formatSpeed(speed)
        gestureIndicatorOverlayText.isVisible = true
        gestureIndicatorOverlayProgress.max = SpeedSwipeHelper.PROGRESS_MAX
        gestureIndicatorOverlayProgress.progress = SpeedSwipeHelper.speedToProgress(speed)
        gestureIndicatorOverlayLayout.isVisible = true
    }

    fun handleConfiguration(newConfig: Configuration) {
        updateZoomMode(fragment.isLandscape(newConfig) && isZoomEnabled)
    }

    private fun updateZoomMode(enabled: Boolean) {
        playerView.resizeMode = if (enabled) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
    }

    /**
     * Format time in milliseconds to mm:ss or h:mm:ss format
     */
    private fun formatTime(timeMs: Long): String {
        val totalSeconds = timeMs / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    companion object {
        private const val VELOCITY_UNITS_PER_SEC = 1000
    }
}
