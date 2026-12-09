package org.jellyfin.mobile.player.ui

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.OrientationEventListener
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
import android.widget.FrameLayout
import android.widget.ImageButton
import androidx.annotation.RequiresApi
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.setPadding
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.commit
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jellyfin.mobile.MainActivity
import org.jellyfin.mobile.R
import org.jellyfin.mobile.app.AppPreferences
import org.jellyfin.mobile.databinding.ExoPlayerControlViewBinding
import org.jellyfin.mobile.databinding.FragmentPlayerBinding
import org.jellyfin.mobile.player.PlayerException
import org.jellyfin.mobile.player.PlayerViewModel
import org.jellyfin.mobile.player.interaction.PlayOptions
import org.jellyfin.mobile.player.interaction.PlayerWebPreferences
import org.jellyfin.mobile.player.source.JellyfinMediaSource
import org.jellyfin.mobile.player.ui.playermenuhelper.PlayerMenuHelper
import org.jellyfin.mobile.utils.AndroidVersion
import org.jellyfin.mobile.utils.BackPressInterceptor
import org.jellyfin.mobile.utils.Constants
import org.jellyfin.mobile.utils.Constants.DEFAULT_CONTROLS_TIMEOUT_MS
import org.jellyfin.mobile.utils.Constants.PIP_MAX_RATIONAL
import org.jellyfin.mobile.utils.Constants.PIP_MIN_RATIONAL
import org.jellyfin.mobile.utils.SmartOrientationListener
import org.jellyfin.mobile.utils.brightness
import org.jellyfin.mobile.utils.extensions.aspectRational
import org.jellyfin.mobile.utils.extensions.getParcelableCompat
import org.jellyfin.mobile.utils.extensions.isLandscape
import org.jellyfin.mobile.utils.extensions.keepScreenOn
import org.jellyfin.mobile.utils.extensions.requireMainActivity
import org.jellyfin.mobile.utils.toast
import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.api.MediaStream
import org.koin.android.ext.android.inject
import kotlin.math.abs
import kotlin.math.max
import androidx.media3.ui.R as Media3R

@Suppress("TooManyFunctions")
class PlayerFragment : Fragment(), BackPressInterceptor {
    private val appPreferences: AppPreferences by inject()
    private val viewModel: PlayerViewModel by viewModels()
    private var _playerBinding: FragmentPlayerBinding? = null
    private val playerBinding: FragmentPlayerBinding get() = _playerBinding!!
    private val playerView: PlayerView get() = playerBinding.playerView
    private val playerOverlay: View get() = playerBinding.playerOverlay
    private val loadingIndicator: View get() = playerBinding.loadingIndicator
    private var _playerControlsBinding: ExoPlayerControlViewBinding? = null
    private val playerControlsBinding: ExoPlayerControlViewBinding get() = _playerControlsBinding!!
    private val playerControlsView: View get() = playerControlsBinding.root
    private val toolbar: Toolbar get() = playerControlsBinding.toolbar
    private val fullscreenSwitcher: ImageButton get() = playerControlsBinding.fullscreenSwitcher
    private var playerMenus: PlayerMenus? = null

    private lateinit var playerFullscreenHelper: PlayerFullscreenHelper
    lateinit var playerLockScreenHelper: PlayerLockScreenHelper
    lateinit var playerGestureHelper: PlayerGestureHelper
    private var miniPlayerHelper: MiniPlayerHelper? = null
    private var shortsHudHelper: ShortsHudHelper? = null

    var isMinimized: Boolean = false
        private set
    private var wasInShortsOrientation: Boolean = false

    val isCenterSwipeSwitchActive: Boolean
        get() = !isMinimized && appPreferences.exoPlayerShortsSwipeMode

    val isCurrentVideoShort: Boolean
        get() = viewModel.isCurrentItemShort

    val isCurrentShortMode: Boolean
        get() = !isMinimized && appPreferences.exoPlayerShortsSwipeMode && viewModel.isCurrentItemShort

    val hasPreviousInQueue: Boolean
        get() = viewModel.queueManager.hasPrevious()

    val hasNextInQueue: Boolean
        get() = viewModel.queueManager.hasNext()
    private var wasMinimizedBeforePip: Boolean = false
    private var lastSystemInsets: Insets = Insets.NONE
    private var miniControlsVisible: Boolean = false

    private val miniProgressHandler = Handler(Looper.getMainLooper())
    private val hideMiniControlsRunnable = Runnable {
        if (!viewModel.isPlaying) return@Runnable
        hideMiniControls()
    }
    private val updateMiniProgressRunnable = object : Runnable {
        override fun run() {
            if (!isMinimized || _playerBinding == null) return
            updateMiniProgress()
            updateMiniPlayPauseIcon()
            miniProgressHandler.postDelayed(this, MINI_PROGRESS_UPDATE_MS)
        }
    }

    private val currentVideoStream: MediaStream?
        get() = viewModel.mediaSourceOrNull?.selectedVideoStream

    /**
     * Listener that watches the current device orientation.
     * It makes sure that the orientation sensor can still be used (if enabled)
     * after toggling the orientation through the fullscreen button.
     *
     * If the requestedOrientation was reset directly after setting it in the fullscreenSwitcher click handler,
     * the orientation would get reverted before the user had any chance to rotate the device to the desired position.
     */
    private val orientationListener: OrientationEventListener by lazy { SmartOrientationListener(requireActivity()) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val window = requireActivity().window
        playerFullscreenHelper = PlayerFullscreenHelper(window)

        // Observe ViewModel
        viewModel.player.observe(this) { player ->
            playerView.player = player
            // Automatically close fragment, unless we're in PiP mode
            if (player == null && !(AndroidVersion.isAtLeastN && requireActivity().isInPictureInPictureMode)) {
                closePlayer()
            }
        }
        viewModel.playerState.observe(this) { playerState ->
            val isPlaying = viewModel.playerOrNull?.isPlaying == true
            requireActivity().window.keepScreenOn = isPlaying
            loadingIndicator.isVisible = playerState == Player.STATE_BUFFERING
            shortsHudHelper?.setPlaying(isPlaying)
            if (_playerBinding != null) {
                updateMiniPlayPauseIcon()
                if (isMinimized) {
                    if (!isPlaying && playerState == Player.STATE_READY) {
                        showMiniControls(autoHide = false)
                    } else if (isPlaying && miniControlsVisible) {
                        scheduleMiniControlsAutoHide()
                    }
                }
            }
        }
        viewModel.decoderType.observe(this) { type ->
            playerMenus?.updatedSelectedDecoder(type)
        }
        viewModel.error.observe(this) { message ->
            val safeMessage = message.ifEmpty { requireContext().getString(R.string.player_error_unspecific_exception) }
            requireContext().toast(safeMessage)
        }
        viewModel.queueManager.currentMediaSource.observe(this) { mediaSource ->
            applyMediaSourceToUi(mediaSource)
        }

        // Handle fragment arguments, extract playback options and start playback
        lifecycleScope.launch {
            val context = requireContext()
            val playOptions = requireArguments().getParcelableCompat<PlayOptions>(Constants.EXTRA_MEDIA_PLAY_OPTIONS)
            val preferences = requireArguments().getParcelableCompat<PlayerWebPreferences>(Constants.EXTRA_WEB_PREFERENCES)
            if (playOptions == null) {
                context.toast(R.string.player_error_invalid_play_options)
                return@launch
            }
            when (viewModel.queueManager.initializePlaybackQueue(playOptions, preferences)) {
                is PlayerException.InvalidPlayOptions -> context.toast(R.string.player_error_invalid_play_options)
                is PlayerException.NetworkFailure -> context.toast(R.string.player_error_network_failure)
                is PlayerException.UnsupportedContent -> context.toast(R.string.player_error_unsupported_content)
                null -> Unit // success
            }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _playerBinding = FragmentPlayerBinding.inflate(layoutInflater)
        _playerControlsBinding = ExoPlayerControlViewBinding.bind(playerBinding.root.findViewById(R.id.player_controls))
        return playerBinding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Insets handling
        ViewCompat.setOnApplyWindowInsetsListener(playerBinding.root) { _, insets ->
            playerFullscreenHelper.onWindowInsetsChanged(insets)

            val systemInsets = when {
                AndroidVersion.isAtLeastR -> insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars())
                else -> insets.getInsets(WindowInsetsCompat.Type.systemBars())
            }
            lastSystemInsets = systemInsets
            if (isMinimized) {
                playerView.setPadding(0)
                playerOverlay.setPadding(0)
                miniPlayerHelper?.reclamp(currentAspectRatio(), systemInsets)
                return@setOnApplyWindowInsetsListener insets
            }
            val safeInsets = Insets.of(
                max(insets.displayCutout?.safeInsetLeft ?: 0, systemInsets.left),
                max(insets.displayCutout?.safeInsetTop ?: 0, systemInsets.top),
                max(insets.displayCutout?.safeInsetRight ?: 0, systemInsets.right),
                max(insets.displayCutout?.safeInsetBottom ?: 0, systemInsets.bottom),
            )
            if (playerFullscreenHelper.isFullscreen) {
                playerView.setPadding(0)
                playerControlsView.updatePadding(
                    left = safeInsets.left,
                    top = safeInsets.top,
                    right = safeInsets.right,
                    bottom = safeInsets.bottom,
                )
            } else {
                playerView.updatePadding(
                    left = systemInsets.left,
                    top = systemInsets.top,
                    right = systemInsets.right,
                    bottom = systemInsets.bottom,
                )
                playerControlsView.setPadding(0) // Padding is handled by PlayerView
            }
            playerOverlay.updatePadding(
                left = systemInsets.left,
                top = systemInsets.top,
                right = systemInsets.right,
                bottom = systemInsets.bottom,
            )
            shortsHudHelper?.applyInsets(safeInsets)

            // Update fullscreen switcher icon
            val fullscreenDrawable = when {
                playerFullscreenHelper.isFullscreen -> R.drawable.ic_fullscreen_exit_white_32dp
                else -> R.drawable.ic_fullscreen_enter_white_32dp
            }
            fullscreenSwitcher.setImageResource(fullscreenDrawable)

            insets
        }

        // Handle toolbar back button
        if (appPreferences.exoPlayerAllowMiniPlayer) {
            toolbar.setNavigationIcon(R.drawable.ic_expand_more_white_24dp)
        }
        toolbar.setNavigationOnClickListener { handleBackNavigation() }

        // Create playback menus
        playerMenus = PlayerMenus(this, playerBinding, playerControlsBinding)

        // Set controller timeout
        suppressControllerAutoHide(false)

        // Disable controller animations
        playerView.setControllerAnimationEnabled(false)

        playerLockScreenHelper = PlayerLockScreenHelper(
            this,
            playerBinding,
            orientationListener,
            onLockStateChanged = { locked -> shortsHudHelper?.setLocked(locked) },
        )
        playerGestureHelper = PlayerGestureHelper(this, playerBinding, playerLockScreenHelper)
        shortsHudHelper = ShortsHudHelper(
            fragment = this,
            binding = playerBinding,
            appPreferences = appPreferences,
            onSwitchPrevious = {
                viewModel.skipToPreviousImmediate(onFailed = { shortsHudHelper?.onSwitchFailed() })
            },
            onSwitchNext = {
                viewModel.skipToNextImmediate(onFailed = { shortsHudHelper?.onSwitchFailed() })
            },
            onShowFullControls = { playerView.showController() },
            currentProgressPromille = {
                val player = viewModel.playerOrNull
                val duration = player?.duration ?: 0L
                if (player != null && duration > 0L) {
                    ((player.currentPosition * MINI_PROGRESS_MAX) / duration).toInt().coerceIn(0, MINI_PROGRESS_MAX)
                } else {
                    0
                }
            },
        )
        playerView.setControllerVisibilityListener(
            PlayerView.ControllerVisibilityListener { visibility ->
                shortsHudHelper?.setControllerVisible(visibility == View.VISIBLE)
            },
        )
        viewModel.queueManager.queuePosition.observe(viewLifecycleOwner) { position ->
            shortsHudHelper?.bindQueuePosition(position)
            playerMenus?.updateQueueNavigation(position.hasNext)
        }
        viewModel.firstFrameRendered.observe(viewLifecycleOwner) { itemId ->
            shortsHudHelper?.onFirstFrameRendered(itemId)
        }
        viewModel.shortModeUpdated.observe(viewLifecycleOwner) { _ ->
            viewModel.mediaSourceOrNull?.let(::applyMediaSourceToUi)
        }
        viewModel.mediaSourceOrNull?.let(::applyMediaSourceToUi)
        miniPlayerHelper = MiniPlayerHelper(
            playerContainer = requireMainActivity().getPlayerContainer(),
            miniOverlay = playerBinding.miniPlayerOverlay,
            onTap = {
                if (miniControlsVisible) {
                    expandFromMiniPlayer()
                } else {
                    showMiniControls(autoHide = viewModel.isPlaying)
                }
            },
            onExpand = { expandFromMiniPlayer() },
            onDismiss = { stopAndClosePlayer() },
            onInteractionChanged = { interacting ->
                if (interacting) {
                    miniProgressHandler.removeCallbacks(hideMiniControlsRunnable)
                } else if (miniControlsVisible && viewModel.isPlaying) {
                    scheduleMiniControlsAutoHide()
                }
            },
        )

        playerBinding.miniCloseButton.setOnClickListener {
            stopAndClosePlayer()
        }
        playerBinding.miniRewindButton.setOnClickListener {
            viewModel.rewind()
            updateMiniProgress()
            showMiniControls(autoHide = viewModel.isPlaying)
        }
        playerBinding.miniPlayPauseButton.setOnClickListener {
            viewModel.togglePlayPause()
            updateMiniPlayPauseIcon()
            showMiniControls(autoHide = viewModel.isPlaying)
        }
        playerBinding.miniForwardButton.setOnClickListener {
            viewModel.fastForward()
            updateMiniProgress()
            showMiniControls(autoHide = viewModel.isPlaying)
        }
        playerBinding.miniSpeedBadge.setOnClickListener {
            onSpeedSelected(1.0f)
            showMiniControls(autoHide = viewModel.isPlaying)
        }
        playerBinding.miniExpandButton.setOnClickListener {
            expandFromMiniPlayer()
        }

        // Handle fullscreen switcher
        fullscreenSwitcher.setOnClickListener {
            toggleFullscreen()
        }
    }

    override fun onStart() {
        super.onStart()
        if (!isMinimized) {
            orientationListener.enable()
        }
    }

    override fun onResume() {
        super.onResume()

        if (appPreferences.exoPlayerAllowMiniPlayer) {
            toolbar.setNavigationIcon(R.drawable.ic_expand_more_white_24dp)
        }

        playerMenus?.refreshAutoPlayNext()
        shortsHudHelper?.refreshAutoPlayNext()

        // When returning from another app, fullscreen mode for landscape orientation has to be set again
        if (!isMinimized && isLandscape()) {
            playerFullscreenHelper.enableFullscreen()
        }

        // If playback ended during picture in picture we'll return to the main app when PiP is closed
        if (viewModel.playerOrNull == null) {
            closePlayer()
        }
    }

    override fun onInterceptBackPressed(): Boolean {
        if (isMinimized) return false
        if (playerMenus?.isChaptersSheetVisible == true) {
            playerMenus?.dismissChaptersSheet()
            return true
        }
        handleBackNavigation()
        return true
    }

    /**
     * Handle current orientation and update fullscreen state and switcher icon
     */
    private fun updateFullscreenState(configuration: Configuration) {
        // Do not handle any orientation changes while being in Picture-in-Picture mode
        if (AndroidVersion.isAtLeastN && activity?.isInPictureInPictureMode == true) {
            return
        }

        when {
            isLandscape(configuration) -> {
                // Landscape orientation is always fullscreen
                playerFullscreenHelper.enableFullscreen()
            }
            currentVideoStream?.isLandscape != false -> {
                // Disable fullscreen for landscape video in portrait orientation
                playerFullscreenHelper.disableFullscreen()
            }
        }
    }

    /**
     * Toggle fullscreen.
     *
     * If playing a portrait video, this just hides the status and navigation bars.
     * For landscape videos, additionally the screen gets rotated.
     */
    private fun toggleFullscreen() {
        val videoTrack = currentVideoStream
        if (videoTrack == null || videoTrack.isLandscape) {
            val current = resources.configuration.orientation
            requireActivity().requestedOrientation = when (current) {
                Configuration.ORIENTATION_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            // No need to call playerFullscreenHelper in this case,
            // since the configuration change triggers updateFullscreenState,
            // which does it for us.
        } else {
            playerFullscreenHelper.toggleFullscreen()
        }
    }

    /**
     * If true, the player controls will show indefinitely
     */
    fun suppressControllerAutoHide(suppress: Boolean) {
        playerView.controllerShowTimeoutMs = if (suppress) -1 else DEFAULT_CONTROLS_TIMEOUT_MS
    }

    fun isLandscape(configuration: Configuration = resources.configuration) =
        configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    fun onRewind() = viewModel.rewind()

    fun onFastForward() = viewModel.fastForward()

    fun onSeekByOffset(offsetMs: Long) = viewModel.seekByOffset(offsetMs)

    fun onPreviousChapter() = viewModel.previousChapter()

    fun onNextChapter() = viewModel.nextChapter()

    fun onSeekToChapter(positionMs: Long) = viewModel.seekTo(positionMs)

    /**
     * @param callback called if track selection was successful and UI needs to be updated
     */
    fun onAudioTrackSelected(index: Int, callback: TrackSelectionCallback): Job = lifecycleScope.launch {
        if (viewModel.trackSelectionHelper.selectAudioTrack(index)) {
            callback.onTrackSelected(true)
        }
    }

    /**
     * @param callback called if track selection was successful and UI needs to be updated
     */
    fun onSubtitleSelected(index: Int, callback: TrackSelectionCallback): Job = lifecycleScope.launch {
        if (viewModel.trackSelectionHelper.selectSubtitleTrack(index)) {
            callback.onTrackSelected(true)
        }
    }

    /**
     * Toggle subtitles, selecting the first by [MediaStream.index] if there are multiple.
     *
     * @return true if subtitles are enabled now, false if not
     */
    fun toggleSubtitles(callback: TrackSelectionCallback) = lifecycleScope.launch {
        callback.onTrackSelected(viewModel.trackSelectionHelper.toggleSubtitles())
    }

    fun onBitrateChanged(bitrate: Int?, callback: TrackSelectionCallback) = lifecycleScope.launch {
        callback.onTrackSelected(viewModel.changeBitrate(bitrate))
    }

    val currentPlaybackSpeed: Float
        get() = viewModel.currentPlaybackSpeed

    /**
     * @return true if the playback speed was changed
     */
    fun onSpeedSelected(speed: Float): Boolean {
        return viewModel.setPlaybackSpeed(speed).also { changed ->
            if (changed) {
                playerMenus?.updateSelectedSpeed(speed)
                updateMiniSpeedBadge()
                shortsHudHelper?.refreshSpeed(speed)
            }
        }
    }

    fun onPressSpeedUp(isPressing: Boolean): Boolean {
        return viewModel.setPressSpeedUp(isPressing, Constants.HOLD_SPEEDUP_MULTIPLIER).also {
            shortsHudHelper?.refreshSpeed(currentPlaybackSpeed)
        }
    }

    fun onToggleEndBehavior(): EndBehaviorDisplayState {
        val nextState = PlaybackEndPolicy.resolveNextToggleState(
            isShort = isCurrentVideoShort,
            autoPlayNextEnabled = appPreferences.exoPlayerAutoPlayNext,
            shortsLoopEnabled = appPreferences.exoPlayerShortsLoop,
        )
        when (nextState) {
            EndBehaviorDisplayState.AUTO_NEXT -> {
                appPreferences.exoPlayerAutoPlayNext = true
            }
            EndBehaviorDisplayState.LOOP -> {
                appPreferences.exoPlayerAutoPlayNext = false
                appPreferences.exoPlayerShortsLoop = true
            }
            EndBehaviorDisplayState.STOP -> {
                appPreferences.exoPlayerAutoPlayNext = false
            }
        }
        playerMenus?.refreshAutoPlayNext()
        shortsHudHelper?.refreshAutoPlayNext()
        return nextState
    }

    private fun applyMediaSourceToUi(mediaSource: JellyfinMediaSource) {
        val isShort = appPreferences.exoPlayerShortsSwipeMode && viewModel.isCurrentItemShort
        if (isMinimized) {
            miniPlayerHelper?.reclamp(currentAspectRatio(), lastSystemInsets)
        } else {
            applyMediaOrientationAndFullscreen(mediaSource, isShort)
        }

        if (_playerBinding == null || _playerControlsBinding == null) return

        // Update title and player menus
        val title = mediaSource.getName(requireContext())
        toolbar.title = title
        playerBinding.miniTitle.text = title
        shortsHudHelper?.bindMedia(mediaSource.itemId, title, isShort)
        playerMenus?.onQueueItemChanged(mediaSource, viewModel.queueManager.hasNext())
    }

    private fun applyMediaOrientationAndFullscreen(mediaSource: JellyfinMediaSource, isShort: Boolean) {
        val isPhone = resources.configuration.smallestScreenWidthDp < PHONE_MIN_SW_DP
        when {
            isShort -> {
                playerFullscreenHelper.enableFullscreen()
                if (isPhone) {
                    requireActivity().requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    wasInShortsOrientation = true
                }
            }
            wasInShortsOrientation -> {
                wasInShortsOrientation = false
                requireActivity().requestedOrientation = when {
                    mediaSource.selectedVideoStream?.isLandscape != false &&
                        appPreferences.exoPlayerStartLandscapeVideoInLandscape -> {
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    }
                    else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
            mediaSource.selectedVideoStream?.isLandscape == false -> {
                playerFullscreenHelper.enableFullscreen()
            }
            appPreferences.exoPlayerStartLandscapeVideoInLandscape -> {
                requireActivity().requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }
        if (_playerBinding != null) {
            playerView.controllerAutoShow = !isShort
            if (isShort) {
                playerView.hideController()
            }
        }
    }

    fun onCenterVerticalSwipeDrag(rawDeltaY: Float) {
        shortsHudHelper?.onVerticalDrag(rawDeltaY)
    }

    fun onCenterVerticalSwipeFinish(outcome: ShortsSwipeOutcome) {
        shortsHudHelper?.onVerticalFinish(outcome)
    }

    fun onBrightnessChanged() {
        shortsHudHelper?.refreshBrightness()
    }

    fun onDecoderSelected(type: DecoderType) {
        viewModel.updateDecoderType(type)
    }

    fun onSkipToPrevious() {
        viewModel.skipToPrevious()
    }

    fun onSkipToNext() {
        viewModel.skipToNext()
    }

    fun onSkipMediaSegment(mediaSegmentDto: MediaSegmentDto?) {
        viewModel.skipMediaSegment(mediaSegmentDto)
    }

    fun onPopupDismissed() {
        if (!AndroidVersion.isAtLeastR) {
            updateFullscreenState(resources.configuration)
        }
    }

    fun onUserLeaveHint() {
        if (isMinimized && !viewModel.isPlaying) return
        if (AndroidVersion.isAtLeastN && viewModel.playerOrNull != null) {
            requireActivity().enterPictureInPicture()
        }
    }

    @Suppress("NestedBlockDepth")
    @RequiresApi(Build.VERSION_CODES.N)
    private fun Activity.enterPictureInPicture() {
        if (AndroidVersion.isAtLeastO) {
            val params = PictureInPictureParams.Builder().apply {
                val aspectRational = currentVideoStream?.aspectRational?.let { aspectRational ->
                    when {
                        aspectRational < PIP_MIN_RATIONAL -> PIP_MIN_RATIONAL
                        aspectRational > PIP_MAX_RATIONAL -> PIP_MAX_RATIONAL
                        else -> aspectRational
                    }
                }
                setAspectRatio(aspectRational)
                val contentFrame: View = playerView.findViewById(Media3R.id.exo_content_frame)
                val contentRect = with(contentFrame) {
                    val (x, y) = intArrayOf(0, 0).also(::getLocationInWindow)
                    Rect(x, y, x + width, y + height)
                }
                setSourceRectHint(contentRect)
            }.build()
            enterPictureInPictureMode(params)
        } else {
            @Suppress("DEPRECATION")
            enterPictureInPictureMode()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean) {
        shortsHudHelper?.setInPiP(isInPictureInPictureMode)
        if (isInPictureInPictureMode) {
            playerView.useController = false
            playerMenus?.dismissPlaybackInfo()
            playerMenus?.dismissChaptersSheet()
            playerLockScreenHelper.hideUnlockButton()
            if (isMinimized) {
                wasMinimizedBeforePip = true
                miniProgressHandler.removeCallbacks(updateMiniProgressRunnable)
                miniProgressHandler.removeCallbacks(hideMiniControlsRunnable)
                miniControlsVisible = false
                playerBinding.miniControlsContainer.isVisible = false
                playerBinding.miniPlayerOverlay.isVisible = false
                miniPlayerHelper?.exitMiniMode(animate = false)
            }
        } else if (wasMinimizedBeforePip) {
            wasMinimizedBeforePip = false
            playerView.useController = false
            playerBinding.miniPlayerOverlay.isVisible = true
            updateMiniTitle()
            updateMiniSpeedBadge()
            updateMiniProgress()
            updateMiniPlayPauseIcon()
            if (viewModel.isPlaying) {
                hideMiniControls()
            } else {
                showMiniControls(autoHide = false)
            }
            miniProgressHandler.postDelayed(updateMiniProgressRunnable, MINI_PROGRESS_UPDATE_MS)
            miniPlayerHelper?.enterMiniMode(currentAspectRatio(), lastSystemInsets)
        } else {
            playerView.useController = true
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        Handler(Looper.getMainLooper()).post {
            if (!isAdded) return@post

            if (isMinimized) {
                miniPlayerHelper?.reclamp(currentAspectRatio(), lastSystemInsets)
            } else {
                updateFullscreenState(newConfig)
                playerGestureHelper.handleConfiguration(newConfig)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        orientationListener.disable()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        miniProgressHandler.removeCallbacksAndMessages(null)
        miniPlayerHelper = null
        shortsHudHelper?.release()
        shortsHudHelper = null
        // Detach player from PlayerView
        playerView.setControllerVisibilityListener(null as PlayerView.ControllerVisibilityListener?)
        playerView.player = null

        // Set binding references to null
        _playerBinding = null
        _playerControlsBinding = null
        playerMenus = null
    }

    override fun onDestroy() {
        super.onDestroy()
        val hostActivity = activity ?: return
        val isStillActive = hostActivity.supportFragmentManager.findFragmentById(R.id.player_container) != null
        if (!isStillActive) {
            hostActivity.window.keepScreenOn = false
            (hostActivity as? MainActivity)?.getPlayerContainer()?.let { container ->
                container.isVisible = false
                container.layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                container.translationX = 0f
                container.translationY = 0f
                container.scaleX = 1f
                container.scaleY = 1f
                container.alpha = 1f
                container.clipToOutline = false
                container.outlineProvider = null
                container.elevation = 0f
            }
            if (!isMinimized) {
                hostActivity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                playerFullscreenHelper.disableFullscreen()
                hostActivity.window.brightness = BRIGHTNESS_OVERRIDE_NONE
            }
        }
    }

    private fun handleBackNavigation() {
        if (appPreferences.exoPlayerAllowMiniPlayer && viewModel.playerOrNull != null) {
            minimizeToCorner()
        } else {
            stopAndClosePlayer()
        }
    }

    fun minimizeToCorner() {
        if (isMinimized || _playerBinding == null) return
        isMinimized = true
        wasInShortsOrientation = false

        shortsHudHelper?.setMinimized(true)
        playerView.hideController()
        playerView.useController = false
        playerMenus?.dismissPlaybackInfo()
        playerMenus?.dismissChaptersSheet()
        playerLockScreenHelper.hideUnlockButton()
        playerBinding.gestureOverlayLayout.isVisible = false
        playerBinding.seekOverlayLayout.isVisible = false
        playerBinding.skipSegmentButton.isVisible = false

        playerView.setPadding(0)
        playerOverlay.setPadding(0)
        playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT

        orientationListener.disable()
        requireActivity().apply {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            playerFullscreenHelper.disableFullscreen()
            window.brightness = BRIGHTNESS_OVERRIDE_NONE
        }

        playerBinding.miniPlayerOverlay.isVisible = true
        updateMiniTitle()
        updateMiniSpeedBadge()
        updateMiniPlayPauseIcon()
        updateMiniProgress()
        if (viewModel.isPlaying) {
            hideMiniControls()
        } else {
            showMiniControls(autoHide = false)
        }
        miniProgressHandler.removeCallbacks(updateMiniProgressRunnable)
        miniProgressHandler.postDelayed(updateMiniProgressRunnable, MINI_PROGRESS_UPDATE_MS)
        miniPlayerHelper?.enterMiniMode(currentAspectRatio(), lastSystemInsets)
    }

    fun expandFromMiniPlayer(unpause: Boolean = false) {
        if (!isMinimized || _playerBinding == null) return
        isMinimized = false

        miniProgressHandler.removeCallbacks(updateMiniProgressRunnable)
        miniProgressHandler.removeCallbacks(hideMiniControlsRunnable)
        miniControlsVisible = false
        playerBinding.miniControlsContainer.animate().cancel()
        playerBinding.miniControlsContainer.isVisible = false
        playerBinding.miniPlayerOverlay.isVisible = false
        miniPlayerHelper?.exitMiniMode(animate = true)

        playerView.useController = true
        orientationListener.enable()
        if (appPreferences.exoPlayerRememberBrightness) {
            requireActivity().window.brightness = appPreferences.exoPlayerBrightness
        }
        shortsHudHelper?.setMinimized(false)
        shortsHudHelper?.refreshBrightness()
        shortsHudHelper?.refreshSpeed(currentPlaybackSpeed)

        val isShort = isCurrentShortMode
        playerView.controllerAutoShow = !isShort
        if (isShort) {
            playerView.hideController()
            playerFullscreenHelper.enableFullscreen()
            if (resources.configuration.smallestScreenWidthDp < PHONE_MIN_SW_DP) {
                requireActivity().requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                wasInShortsOrientation = true
            }
        } else if (currentVideoStream?.isLandscape == false) {
            playerFullscreenHelper.enableFullscreen()
        } else {
            if (appPreferences.exoPlayerStartLandscapeVideoInLandscape) {
                requireActivity().requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
            updateFullscreenState(resources.configuration)
        }
        playerGestureHelper.handleConfiguration(resources.configuration)
        ViewCompat.requestApplyInsets(playerBinding.root)

        if (unpause && !viewModel.isPlaying) {
            viewModel.play()
        }
    }

    fun stopAndClosePlayer() {
        viewModel.stop()
        closePlayer()
    }

    fun closePlayer() {
        miniProgressHandler.removeCallbacksAndMessages(null)
        if (!isAdded || isRemoving) return
        parentFragmentManager.commit(allowStateLoss = true) {
            remove(this@PlayerFragment)
        }
    }

    fun isPlayingItem(playOptions: PlayOptions): Boolean {
        val targetId = playOptions.ids.getOrNull(playOptions.startIndex) ?: playOptions.ids.firstOrNull()
        return viewModel.playerOrNull != null && viewModel.currentItemId != null && viewModel.currentItemId == targetId
    }

    private fun showMiniControls(autoHide: Boolean) {
        val binding = _playerBinding ?: return
        miniControlsVisible = true
        binding.miniControlsContainer.animate().cancel()
        if (!binding.miniControlsContainer.isVisible) {
            binding.miniControlsContainer.alpha = 0f
            binding.miniControlsContainer.isVisible = true
        }
        binding.miniControlsContainer.animate()
            .alpha(1f)
            .setDuration(MINI_CONTROLS_FADE_MS)
            .start()
        miniProgressHandler.removeCallbacks(hideMiniControlsRunnable)
        if (autoHide) {
            scheduleMiniControlsAutoHide()
        }
    }

    private fun scheduleMiniControlsAutoHide() {
        miniProgressHandler.removeCallbacks(hideMiniControlsRunnable)
        miniProgressHandler.postDelayed(hideMiniControlsRunnable, MINI_CONTROLS_TIMEOUT_MS)
    }

    private fun hideMiniControls() {
        val binding = _playerBinding ?: return
        miniProgressHandler.removeCallbacks(hideMiniControlsRunnable)
        miniControlsVisible = false
        if (!binding.miniControlsContainer.isVisible) return
        binding.miniControlsContainer.animate().cancel()
        binding.miniControlsContainer.animate()
            .alpha(0f)
            .setDuration(MINI_CONTROLS_FADE_MS)
            .withEndAction {
                _playerBinding?.miniControlsContainer?.isVisible = false
            }
            .start()
    }

    private fun updateMiniSpeedBadge() {
        val binding = _playerBinding ?: return
        val speed = viewModel.currentPlaybackSpeed
        val showBadge = abs(speed - 1f) >= SPEED_BADGE_EPSILON
        binding.miniSpeedBadge.isVisible = showBadge
        if (showBadge) {
            binding.miniSpeedBadge.text = SpeedSwipeHelper.formatSpeed(speed)
        }
    }

    private fun updateMiniTitle() {
        val binding = _playerBinding ?: return
        binding.miniTitle.text = viewModel.mediaSourceOrNull?.getName(requireContext()).orEmpty()
    }

    private fun updateMiniPlayPauseIcon() {
        val binding = _playerBinding ?: return
        val iconRes = if (viewModel.isPlaying) {
            R.drawable.ic_pause_black_42dp
        } else {
            R.drawable.ic_play_black_42dp
        }
        binding.miniPlayPauseButton.setImageResource(iconRes)
    }

    private fun updateMiniProgress() {
        val binding = _playerBinding ?: return
        val player = viewModel.playerOrNull ?: return
        val duration = player.duration
        if (duration > 0) {
            val progress = ((player.currentPosition * MINI_PROGRESS_MAX) / duration).toInt()
                .coerceIn(0, MINI_PROGRESS_MAX)
            binding.miniProgressBar.progress = progress
        }
    }

    private fun currentAspectRatio(): Float {
        val rational = currentVideoStream?.aspectRational
        if (rational != null && rational.denominator > 0 && rational.numerator > 0) {
            return rational.toFloat()
        }
        val videoSize = viewModel.playerOrNull?.videoSize
        if (videoSize != null && videoSize.width > 0 && videoSize.height > 0) {
            return videoSize.width.toFloat() / videoSize.height.toFloat()
        }
        return DEFAULT_ASPECT_RATIO
    }

    fun setPlayerMenuHelper(menuHelper: PlayerMenuHelper) {
        viewModel.setPlayerMenuHelper(menuHelper)
    }

    companion object {
        private const val MINI_PROGRESS_MAX = 1000
        private const val MINI_PROGRESS_UPDATE_MS = 500L
        private const val MINI_CONTROLS_TIMEOUT_MS = 2500L
        private const val MINI_CONTROLS_FADE_MS = 160L
        private const val SPEED_BADGE_EPSILON = 0.01f
        private const val PHONE_MIN_SW_DP = 600
        private const val DEFAULT_ASPECT_RATIO = 16f / 9f
    }
}
