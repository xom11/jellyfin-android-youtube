package org.jellyfin.mobile.player.ui

import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.ViewGroup.MarginLayoutParams
import android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
import android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
import android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF
import androidx.core.graphics.Insets
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import org.jellyfin.mobile.R
import org.jellyfin.mobile.app.AppPreferences
import org.jellyfin.mobile.databinding.FragmentPlayerBinding
import org.jellyfin.mobile.player.queue.QueuePosition
import org.jellyfin.mobile.utils.Constants
import org.jellyfin.mobile.utils.brightness
import org.jellyfin.mobile.utils.dip
import org.jellyfin.mobile.utils.toast
import java.util.UUID
import kotlin.math.abs

@Suppress("TooManyFunctions", "MagicNumber")
class ShortsHudHelper(
    private val fragment: PlayerFragment,
    private val binding: FragmentPlayerBinding,
    private val appPreferences: AppPreferences,
    private val onSwitchPrevious: () -> Boolean,
    private val onSwitchNext: () -> Boolean,
    private val onShowFullControls: () -> Unit,
    private val currentProgressPromille: () -> Int,
) {
    enum class QuickAdjustMode {
        NONE,
        SPEED,
        BRIGHTNESS,
    }

    private val handler = Handler(Looper.getMainLooper())
    private var isShortsMode = false
    private var isControllerVisible = false
    private var isLocked = false
    private var isMinimized = false
    private var isInPiP = false
    private var isPlaying = false
    private var hasPrevious = false
    private var hasNext = false
    private var quickAdjustMode = QuickAdjustMode.NONE
    private var transitionToken = 0
    private var crossedCommitThreshold = false
    private var isTransitionAnimating = false
    private var currentItemId: UUID? = null
    private var transitionFromItemId: UUID? = null
    private var pendingEnterDirection = 0

    private val transitionFallbackRunnable = Runnable {
        completePendingEnter(animate = true)
    }

    private val hideQuickAdjustRunnable = Runnable {
        quickAdjustMode = QuickAdjustMode.NONE
        binding.shortsQuickAdjustBar.isVisible = false
    }

    private val updateProgressRunnable = object : Runnable {
        override fun run() {
            if (!binding.shortsHudOverlay.isVisible) return
            binding.shortsProgressBar.progress = currentProgressPromille()
            if (isPlaying) {
                handler.postDelayed(this, PROGRESS_UPDATE_MS)
            }
        }
    }

    init {
        binding.shortsPrevButton.setOnClickListener {
            if (hasPrevious) {
                animateCommitAndSwitch(isNext = false)
            }
        }
        binding.shortsNextButton.setOnClickListener {
            if (hasNext) {
                animateCommitAndSwitch(isNext = true)
            }
        }
        binding.shortsSpeedButton.setOnClickListener {
            toggleQuickAdjust(QuickAdjustMode.SPEED)
        }
        binding.shortsSpeedChip.setOnClickListener {
            toggleQuickAdjust(QuickAdjustMode.SPEED)
        }
        binding.shortsBrightnessButton.setOnClickListener {
            toggleQuickAdjust(QuickAdjustMode.BRIGHTNESS)
        }
        binding.shortsLoopButton.setOnClickListener {
            val state = fragment.onToggleEndBehavior()
            hideQuickAdjust()
            val toastRes = when (state) {
                EndBehaviorDisplayState.AUTO_NEXT -> R.string.player_auto_next_on
                EndBehaviorDisplayState.LOOP -> R.string.player_auto_next_loop
                EndBehaviorDisplayState.STOP -> R.string.player_auto_next_off
            }
            binding.root.context.toast(toastRes)
        }
        binding.shortsControlsButton.setOnClickListener {
            hideQuickAdjust()
            onShowFullControls()
        }
        binding.shortsAdjustMinus.setOnClickListener {
            stepActiveAdjust(-1)
        }
        binding.shortsAdjustPlus.setOnClickListener {
            stepActiveAdjust(1)
        }
        binding.shortsAdjustValue.setOnClickListener {
            resetActiveAdjust()
        }
        refreshAutoPlayNext()
        refreshBrightness()
    }

    fun applyInsets(insets: Insets) {
        binding.shortsHudOverlay.updatePadding(
            left = insets.left,
            top = insets.top,
            right = insets.right,
            bottom = insets.bottom,
        )
        val extraCutoutTop = (insets.top - binding.playerOverlay.paddingTop).coerceAtLeast(0)
        val swipeHintTopMargin = binding.shortsSwipeHint.resources.dip(SWIPE_HINT_TOP_MARGIN_DP) + extraCutoutTop
        binding.shortsSwipeHint.updateLayoutParams<MarginLayoutParams> {
            topMargin = swipeHintTopMargin
        }
    }

    fun bindMedia(itemId: UUID, title: String, isShort: Boolean) {
        val isItemChanged = currentItemId != itemId
        currentItemId = itemId
        isShortsMode = isShort
        binding.shortsTitleText.text = title
        binding.shortsSwipeHint.isVisible = false
        binding.shortsProgressBar.progress = currentProgressPromille()
        if (pendingEnterDirection != 0 && isItemChanged && itemId != transitionFromItemId) {
            handler.removeCallbacks(transitionFallbackRunnable)
            handler.postDelayed(transitionFallbackRunnable, MEDIA_READY_ENTER_FALLBACK_MS)
        }
        if (!isShort) {
            hideQuickAdjust()
            if (!isTransitionAnimating && pendingEnterDirection == 0) {
                binding.playerView.animate().cancel()
                binding.playerView.translationY = 0f
                binding.playerView.alpha = 1f
            }
        } else {
            refreshSpeed(fragment.currentPlaybackSpeed)
            refreshBrightness()
            refreshAutoPlayNext()
        }
        updateVisibility()
    }

    fun onFirstFrameRendered(itemId: UUID) {
        if (pendingEnterDirection != 0 && itemId != transitionFromItemId) {
            completePendingEnter(animate = true)
        }
    }

    fun onSwitchFailed() {
        handler.removeCallbacks(transitionFallbackRunnable)
        pendingEnterDirection = 0
        transitionFromItemId = null
        animateResetTranslation()
    }

    fun bindQueuePosition(position: QueuePosition) {
        hasPrevious = position.hasPrevious
        hasNext = position.hasNext
        binding.shortsCounterText.apply {
            isVisible = position.total > 1
            if (position.total > 1) {
                text = fragment.getString(R.string.shorts_queue_counter, position.index + 1, position.total)
            }
        }
        binding.shortsPrevButton.isEnabled = hasPrevious
        binding.shortsPrevButton.alpha = if (hasPrevious) 1f else DISABLED_ALPHA
        binding.shortsNextButton.isEnabled = hasNext
        binding.shortsNextButton.alpha = if (hasNext) 1f else DISABLED_ALPHA
    }

    fun setControllerVisible(visible: Boolean) {
        isControllerVisible = visible
        if (visible) hideQuickAdjust()
        updateVisibility()
    }

    fun setLocked(locked: Boolean) {
        isLocked = locked
        if (locked) hideQuickAdjust()
        updateVisibility()
    }

    fun setMinimized(minimized: Boolean) {
        isMinimized = minimized
        if (minimized) {
            transitionToken++
            isTransitionAnimating = false
            crossedCommitThreshold = false
            pendingEnterDirection = 0
            transitionFromItemId = null
            handler.removeCallbacks(transitionFallbackRunnable)
            hideQuickAdjust()
            binding.playerView.animate().cancel()
            binding.playerView.translationY = 0f
            binding.playerView.alpha = 1f
            binding.shortsSwipeHint.isVisible = false
        }
        updateVisibility()
    }

    fun setInPiP(inPiP: Boolean) {
        isInPiP = inPiP
        if (inPiP) hideQuickAdjust()
        updateVisibility()
    }

    fun setPlaying(playing: Boolean) {
        isPlaying = playing
        syncProgressPolling()
    }

    fun refreshSpeed(speed: Float = fragment.currentPlaybackSpeed) {
        val label = SpeedSwipeHelper.formatSpeed(speed)
        binding.shortsSpeedValue.text = label
        val showChip = abs(speed - 1f) >= SPEED_BADGE_EPSILON
        binding.shortsSpeedChip.isVisible = showChip
        binding.shortsSpeedChip.text = label
        if (quickAdjustMode == QuickAdjustMode.SPEED) {
            binding.shortsAdjustValue.text = label
        }
    }

    fun refreshBrightness() {
        val activity = fragment.activity ?: return
        val current = activity.window.brightness
        val isAuto = current !in BRIGHTNESS_OVERRIDE_OFF..BRIGHTNESS_OVERRIDE_FULL
        val label = if (isAuto) {
            fragment.getString(R.string.shorts_brightness_auto)
        } else {
            ShortsGestureGeometry.formatBrightnessPercent(current, isAuto = false)
        }
        binding.shortsBrightnessValue.text = label
        if (quickAdjustMode == QuickAdjustMode.BRIGHTNESS) {
            binding.shortsAdjustValue.text = label
        }
    }

    fun onVerticalDrag(rawDeltaY: Float) {
        transitionToken++
        isTransitionAnimating = false
        pendingEnterDirection = 0
        transitionFromItemId = null
        handler.removeCallbacks(transitionFallbackRunnable)
        binding.playerView.animate().cancel()
        binding.playerView.alpha = 1f
        hideQuickAdjust()
        val height = binding.playerView.height
        val translation = ShortsGestureGeometry.computeDragTranslation(
            rawDeltaY = rawDeltaY,
            viewHeight = height,
            hasPrevious = hasPrevious,
            hasNext = hasNext,
        )
        binding.playerView.translationY = translation

        val reachedCommit = ShortsGestureGeometry.hasReachedCommitThreshold(rawDeltaY, height)
        val canCommit = (rawDeltaY < 0f && hasNext) || (rawDeltaY > 0f && hasPrevious)
        if (reachedCommit && canCommit) {
            if (!crossedCommitThreshold) {
                crossedCommitThreshold = true
                binding.playerView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        } else {
            crossedCommitThreshold = false
        }

        val hintRes = resolveSwipeHintRes(rawDeltaY, reachedCommit)
        binding.shortsSwipeHint.apply {
            if (hintRes != null) {
                setText(hintRes)
                alpha = if (reachedCommit && canCommit) 1f else DRAG_HINT_ALPHA
                isVisible = true
            } else {
                isVisible = false
            }
        }
    }

    fun onVerticalFinish(outcome: ShortsSwipeOutcome) {
        crossedCommitThreshold = false
        binding.shortsSwipeHint.isVisible = false
        when (outcome) {
            ShortsSwipeOutcome.NEXT -> animateCommitAndSwitch(isNext = true)
            ShortsSwipeOutcome.PREVIOUS -> animateCommitAndSwitch(isNext = false)
            ShortsSwipeOutcome.CANCEL -> animateResetTranslation()
        }
    }

    fun release() {
        transitionToken++
        isTransitionAnimating = false
        crossedCommitThreshold = false
        pendingEnterDirection = 0
        transitionFromItemId = null
        handler.removeCallbacksAndMessages(null)
        binding.playerView.animate().cancel()
        binding.playerView.translationY = 0f
        binding.playerView.alpha = 1f
    }

    private fun updateVisibility() {
        val showHud = isShortsMode && !isControllerVisible && !isLocked && !isMinimized && !isInPiP
        binding.shortsHudOverlay.isVisible = showHud
        if (!showHud) {
            hideQuickAdjust()
        }
        if (isControllerVisible || isLocked) {
            binding.shortsSwipeHint.isVisible = false
        } else if (isMinimized || isInPiP) {
            binding.shortsSwipeHint.isVisible = false
        }
        syncProgressPolling()
    }

    private fun resolveSwipeHintRes(rawDeltaY: Float, reachedCommit: Boolean): Int? = when {
        rawDeltaY < -MIN_HINT_DELTA_PX -> resolveDirectionalHintRes(
            hasTarget = hasNext,
            reachedCommit = reachedCommit,
            atLimitRes = if (isShortsMode) R.string.shorts_swipe_hint_last else R.string.video_swipe_hint_last,
            commitRes = if (isShortsMode) R.string.shorts_swipe_hint_next else R.string.video_swipe_hint_next,
            dragRes = if (isShortsMode) R.string.shorts_swipe_hint_drag_next else R.string.video_swipe_hint_drag_next,
        )
        rawDeltaY > MIN_HINT_DELTA_PX -> resolveDirectionalHintRes(
            hasTarget = hasPrevious,
            reachedCommit = reachedCommit,
            atLimitRes = if (isShortsMode) R.string.shorts_swipe_hint_first else R.string.video_swipe_hint_first,
            commitRes = if (isShortsMode) R.string.shorts_swipe_hint_prev else R.string.video_swipe_hint_prev,
            dragRes = if (isShortsMode) R.string.shorts_swipe_hint_drag_prev else R.string.video_swipe_hint_drag_prev,
        )
        else -> null
    }

    private fun resolveDirectionalHintRes(
        hasTarget: Boolean,
        reachedCommit: Boolean,
        atLimitRes: Int,
        commitRes: Int,
        dragRes: Int,
    ): Int = when {
        !hasTarget -> atLimitRes
        reachedCommit -> commitRes
        else -> dragRes
    }

    private fun syncProgressPolling() {
        handler.removeCallbacks(updateProgressRunnable)
        if (binding.shortsHudOverlay.isVisible) {
            binding.shortsProgressBar.progress = currentProgressPromille()
            if (isPlaying) {
                handler.postDelayed(updateProgressRunnable, PROGRESS_UPDATE_MS)
            }
        }
    }

    private fun toggleQuickAdjust(targetMode: QuickAdjustMode) {
        if (quickAdjustMode == targetMode) {
            hideQuickAdjust()
            return
        }
        quickAdjustMode = targetMode
        when (targetMode) {
            QuickAdjustMode.SPEED -> refreshSpeed()
            QuickAdjustMode.BRIGHTNESS -> refreshBrightness()
            QuickAdjustMode.NONE -> return
        }
        binding.shortsQuickAdjustBar.isVisible = true
        rescheduleQuickAdjustAutoHide()
    }

    private fun hideQuickAdjust() {
        handler.removeCallbacks(hideQuickAdjustRunnable)
        quickAdjustMode = QuickAdjustMode.NONE
        binding.shortsQuickAdjustBar.isVisible = false
    }

    private fun rescheduleQuickAdjustAutoHide() {
        handler.removeCallbacks(hideQuickAdjustRunnable)
        handler.postDelayed(hideQuickAdjustRunnable, QUICK_ADJUST_TIMEOUT_MS)
    }

    private fun stepActiveAdjust(steps: Int) {
        when (quickAdjustMode) {
            QuickAdjustMode.SPEED -> {
                val nextSpeed = SpeedSwipeHelper.stepSpeed(
                    fragment.currentPlaybackSpeed,
                    steps,
                    appPreferences.exoPlayerSpeedSwipeStep,
                )
                fragment.onSpeedSelected(nextSpeed)
                rescheduleQuickAdjustAutoHide()
            }
            QuickAdjustMode.BRIGHTNESS -> {
                val current = resolveCurrentOrSystemBrightness()
                val nextBrightness = ShortsGestureGeometry.stepBrightness(current, steps)
                applyBrightness(nextBrightness)
                rescheduleQuickAdjustAutoHide()
            }
            QuickAdjustMode.NONE -> Unit
        }
    }

    private fun resetActiveAdjust() {
        when (quickAdjustMode) {
            QuickAdjustMode.SPEED -> {
                fragment.onSpeedSelected(1.0f)
                rescheduleQuickAdjustAutoHide()
            }
            QuickAdjustMode.BRIGHTNESS -> {
                applyBrightness(BRIGHTNESS_OVERRIDE_NONE)
                rescheduleQuickAdjustAutoHide()
            }
            QuickAdjustMode.NONE -> Unit
        }
    }

    private fun resolveCurrentOrSystemBrightness(): Float {
        val activity = fragment.activity ?: return DEFAULT_BRIGHTNESS
        val windowValue = activity.window.brightness
        if (windowValue in BRIGHTNESS_OVERRIDE_OFF..BRIGHTNESS_OVERRIDE_FULL) {
            return windowValue.coerceAtLeast(MIN_MANUAL_BRIGHTNESS)
        }
        return runCatching {
            Settings.System.getFloat(
                activity.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
            ) / Constants.SCREEN_BRIGHTNESS_MAX
        }.getOrDefault(DEFAULT_BRIGHTNESS).coerceIn(MIN_MANUAL_BRIGHTNESS, BRIGHTNESS_OVERRIDE_FULL)
    }

    private fun applyBrightness(value: Float) {
        val activity = fragment.activity ?: return
        activity.window.brightness = value
        if (appPreferences.exoPlayerRememberBrightness) {
            appPreferences.exoPlayerBrightness = value
        }
        refreshBrightness()
    }

    fun refreshAutoPlayNext() {
        val state = PlaybackEndPolicy.resolveDisplayState(
            isShort = true,
            autoPlayNextEnabled = appPreferences.exoPlayerAutoPlayNext,
            shortsLoopEnabled = appPreferences.exoPlayerShortsLoop,
        )
        val (iconRes, labelRes, alpha) = when (state) {
            EndBehaviorDisplayState.AUTO_NEXT -> Triple(
                R.drawable.ic_autonext_white_24dp,
                R.string.shorts_loop_off,
                1f,
            )
            EndBehaviorDisplayState.LOOP -> Triple(
                R.drawable.ic_repeat_white_24dp,
                R.string.shorts_loop_on,
                1f,
            )
            EndBehaviorDisplayState.STOP -> Triple(
                R.drawable.ic_autonext_white_24dp,
                R.string.shorts_end_stop,
                DISABLED_ALPHA,
            )
        }
        binding.shortsLoopButton.setImageResource(iconRes)
        binding.shortsLoopButton.alpha = alpha
        binding.shortsLoopButton.contentDescription = fragment.getString(labelRes)
        binding.shortsLoopLabel.setText(labelRes)
        binding.shortsLoopLabel.alpha = alpha
    }

    private fun animateResetTranslation() {
        val token = ++transitionToken
        isTransitionAnimating = false
        pendingEnterDirection = 0
        transitionFromItemId = null
        handler.removeCallbacks(transitionFallbackRunnable)
        binding.playerView.animate().cancel()
        binding.playerView.animate()
            .translationY(0f)
            .alpha(1f)
            .setDuration(CANCEL_ANIM_MS)
            .withEndAction {
                if (token == transitionToken) {
                    isTransitionAnimating = false
                }
            }
            .start()
    }

    private fun animateCommitAndSwitch(isNext: Boolean) {
        val token = ++transitionToken
        isTransitionAnimating = true
        pendingEnterDirection = 0
        transitionFromItemId = currentItemId
        handler.removeCallbacks(transitionFallbackRunnable)
        hideQuickAdjust()
        binding.shortsSwipeHint.isVisible = false
        val height = binding.playerView.height.coerceAtLeast(DEFAULT_TRANSITION_HEIGHT)
        val exitOffset = if (isNext) -height * SWIPE_EXIT_RATIO else height * SWIPE_EXIT_RATIO

        binding.playerView.animate().cancel()
        binding.playerView.animate()
            .translationY(exitOffset)
            .alpha(SWIPE_EXIT_ALPHA)
            .setDuration(EXIT_ANIM_MS)
            .withEndAction {
                if (token != transitionToken || !fragment.isAdded) return@withEndAction
                val switched = if (isNext) onSwitchNext() else onSwitchPrevious()
                if (switched) {
                    pendingEnterDirection = if (isNext) 1 else -1
                    handler.removeCallbacks(transitionFallbackRunnable)
                    handler.postDelayed(transitionFallbackRunnable, PENDING_ENTER_TIMEOUT_MS)
                } else {
                    transitionFromItemId = null
                    isTransitionAnimating = false
                    animateResetTranslation()
                }
            }
            .start()
    }

    private fun completePendingEnter(animate: Boolean) {
        handler.removeCallbacks(transitionFallbackRunnable)
        val direction = pendingEnterDirection
        pendingEnterDirection = 0
        transitionFromItemId = null
        if (direction == 0) {
            if (binding.playerView.alpha < 1f || binding.playerView.translationY != 0f) {
                animateResetTranslation()
            }
            return
        }
        val token = ++transitionToken
        val height = binding.playerView.height.coerceAtLeast(DEFAULT_TRANSITION_HEIGHT)
        val enterOffset = if (direction > 0) height * SWIPE_ENTER_RATIO else -height * SWIPE_ENTER_RATIO
        binding.playerView.animate().cancel()
        if (!animate) {
            binding.playerView.translationY = 0f
            binding.playerView.alpha = 1f
            isTransitionAnimating = false
            return
        }
        binding.playerView.translationY = enterOffset
        binding.playerView.alpha = SWIPE_ENTER_START_ALPHA
        binding.playerView.animate()
            .translationY(0f)
            .alpha(1f)
            .setDuration(ENTER_ANIM_MS)
            .withEndAction {
                if (token == transitionToken) {
                    isTransitionAnimating = false
                }
            }
            .start()
    }

    companion object {
        private const val PROGRESS_UPDATE_MS = 250L
        private const val QUICK_ADJUST_TIMEOUT_MS = 4000L
        private const val CANCEL_ANIM_MS = 180L
        private const val EXIT_ANIM_MS = 110L
        private const val ENTER_ANIM_MS = 160L
        private const val PENDING_ENTER_TIMEOUT_MS = 700L
        private const val MEDIA_READY_ENTER_FALLBACK_MS = 220L
        private const val DEFAULT_TRANSITION_HEIGHT = 1000
        private const val SWIPE_EXIT_RATIO = 0.18f
        private const val SWIPE_ENTER_RATIO = 0.12f
        private const val SWIPE_EXIT_ALPHA = 0.35f
        private const val SWIPE_ENTER_START_ALPHA = 0.65f
        private const val DISABLED_ALPHA = 0.35f
        private const val DRAG_HINT_ALPHA = 0.82f
        private const val SWIPE_HINT_TOP_MARGIN_DP = 56
        private const val MIN_HINT_DELTA_PX = 18f
        private const val SPEED_BADGE_EPSILON = 0.01f
        private const val DEFAULT_BRIGHTNESS = 0.5f
        private const val MIN_MANUAL_BRIGHTNESS = 0.01f
    }
}
