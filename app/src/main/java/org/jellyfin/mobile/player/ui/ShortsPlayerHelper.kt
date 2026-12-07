package org.jellyfin.mobile.player.ui

import org.jellyfin.mobile.player.source.JellyfinMediaSource
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaStreamType
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

@Suppress("MagicNumber")
object ShortsDetector {
    const val MAX_DURATION_SECONDS = 185L
    const val MAX_ASPECT_RATIO = 0.85f
    private const val TICKS_PER_SECOND = 10_000_000L

    fun isShort(width: Int?, height: Int?, durationSeconds: Long?): Boolean {
        val validDims = width != null && height != null && width > 0 && height > 0
        if (!validDims) return false
        val aspect = width.toFloat() / height.toFloat()
        val validDuration = durationSeconds == null || durationSeconds <= 0L || durationSeconds <= MAX_DURATION_SECONDS
        return aspect <= MAX_ASPECT_RATIO && validDuration
    }

    fun isShort(mediaSource: JellyfinMediaSource?): Boolean {
        if (mediaSource == null) return false
        val videoStream = mediaSource.selectedVideoStream
        val width = videoStream?.width ?: mediaSource.item?.width
        val height = videoStream?.height ?: mediaSource.item?.height
        val durationSeconds = mediaSource.runTime.inWholeSeconds.takeIf { it > 0L }
            ?: mediaSource.item?.runTimeTicks?.div(TICKS_PER_SECOND)
        return isShort(width, height, durationSeconds)
    }

    fun isShort(item: BaseItemDto): Boolean {
        val videoStream = item.mediaSources
            ?.firstOrNull()
            ?.mediaStreams
            ?.firstOrNull { it.type == MediaStreamType.VIDEO }
        val width = videoStream?.width ?: item.width
        val height = videoStream?.height ?: item.height
        val durationSeconds = item.runTimeTicks?.div(TICKS_PER_SECOND)
        return isShort(width, height, durationSeconds)
    }
}

enum class VerticalSwipeZone {
    LEFT_BRIGHTNESS,
    CENTER_SWITCH,
    RIGHT_VOLUME,
}

enum class SwipeAxis {
    NONE,
    HORIZONTAL,
    VERTICAL,
}

enum class ShortsSwipeOutcome {
    NEXT,
    PREVIOUS,
    CANCEL,
}

enum class PlaybackEndAction {
    AUTO_NEXT,
    LOOP_CURRENT,
    STOP_AND_CLOSE,
}

data class SiblingCandidate(
    val id: UUID,
    val isShort: Boolean,
)

@Suppress("MagicNumber")
object ShortsGestureGeometry {
    const val SIDE_ZONE_RATIO = 0.25f
    const val COMMIT_DISTANCE_RATIO = 0.14f
    const val COMMIT_VELOCITY_PX_PER_SEC = 950f
    const val FLING_MIN_DISTANCE_RATIO = 0.30f
    const val HORIZONTAL_LOCK_RATIO = 1.5f
    const val VERTICAL_LOCK_RATIO = 1.4f
    const val BOUNDARY_DAMPING = 0.28f
    const val BRIGHTNESS_STEP = 0.10f
    private const val MAX_DRAG_RATIO = 0.45f
    private const val MIN_BRIGHTNESS = 0.01f
    private const val MAX_BRIGHTNESS = 1.0f

    fun resolveSwipeAxis(deltaX: Float, deltaY: Float): SwipeAxis {
        val absX = abs(deltaX)
        val absY = abs(deltaY)
        return when {
            absX > absY * HORIZONTAL_LOCK_RATIO -> SwipeAxis.HORIZONTAL
            absY > absX * VERTICAL_LOCK_RATIO -> SwipeAxis.VERTICAL
            else -> SwipeAxis.NONE
        }
    }

    fun resolveVerticalZone(startX: Float, viewWidth: Int, centerSwitchEnabled: Boolean): VerticalSwipeZone {
        if (!centerSwitchEnabled || viewWidth <= 0) {
            return if (startX > viewWidth / 2f) VerticalSwipeZone.RIGHT_VOLUME else VerticalSwipeZone.LEFT_BRIGHTNESS
        }
        val ratio = startX / viewWidth.toFloat()
        return when {
            ratio < SIDE_ZONE_RATIO -> VerticalSwipeZone.LEFT_BRIGHTNESS
            ratio > 1f - SIDE_ZONE_RATIO -> VerticalSwipeZone.RIGHT_VOLUME
            else -> VerticalSwipeZone.CENTER_SWITCH
        }
    }

    fun computeDragTranslation(
        rawDeltaY: Float,
        viewHeight: Int,
        hasPrevious: Boolean,
        hasNext: Boolean,
    ): Float {
        val damped = when {
            rawDeltaY < 0f && !hasNext -> rawDeltaY * BOUNDARY_DAMPING
            rawDeltaY > 0f && !hasPrevious -> rawDeltaY * BOUNDARY_DAMPING
            else -> rawDeltaY
        }
        val maxDrag = (viewHeight * MAX_DRAG_RATIO).coerceAtLeast(1f)
        return damped.coerceIn(-maxDrag, maxDrag)
    }

    fun hasReachedCommitThreshold(rawDeltaY: Float, viewHeight: Int): Boolean {
        val threshold = (viewHeight * COMMIT_DISTANCE_RATIO).coerceAtLeast(1f)
        return abs(rawDeltaY) >= threshold
    }

    fun resolveSwipeOutcome(
        rawDeltaY: Float,
        velocityYPxPerSec: Float,
        viewHeight: Int,
        hasPrevious: Boolean,
        hasNext: Boolean,
    ): ShortsSwipeOutcome {
        val threshold = (viewHeight * COMMIT_DISTANCE_RATIO).coerceAtLeast(1f)
        val minFlingDist = threshold * FLING_MIN_DISTANCE_RATIO
        val isNextByDist = rawDeltaY <= -threshold
        val isNextByFling = velocityYPxPerSec <= -COMMIT_VELOCITY_PX_PER_SEC && rawDeltaY < -minFlingDist
        val isPrevByDist = rawDeltaY >= threshold
        val isPrevByFling = velocityYPxPerSec >= COMMIT_VELOCITY_PX_PER_SEC && rawDeltaY > minFlingDist
        return when {
            hasNext && (isNextByDist || isNextByFling) -> ShortsSwipeOutcome.NEXT
            hasPrevious && (isPrevByDist || isPrevByFling) -> ShortsSwipeOutcome.PREVIOUS
            else -> ShortsSwipeOutcome.CANCEL
        }
    }

    fun stepBrightness(current: Float, steps: Int, step: Float = BRIGHTNESS_STEP): Float {
        val next = (current + steps * step).coerceIn(MIN_BRIGHTNESS, MAX_BRIGHTNESS)
        return ((next * 100f).roundToInt() / 100f).coerceIn(MIN_BRIGHTNESS, MAX_BRIGHTNESS)
    }

    fun formatBrightnessPercent(brightness: Float, isAuto: Boolean): String {
        return if (isAuto) {
            "Auto"
        } else {
            "${(brightness.coerceIn(MIN_BRIGHTNESS, MAX_BRIGHTNESS) * 100f).roundToInt()}%"
        }
    }
}

object PlaybackEndPolicy {
    @Suppress("LongParameterList")
    fun resolve(
        isShort: Boolean,
        shortsModeEnabled: Boolean,
        autoPlayNextEnabled: Boolean,
        shortsLoopEnabled: Boolean,
        serverAutoPlayNextEpisodeEnabled: Boolean,
        hasNext: Boolean,
    ): PlaybackEndAction = when {
        autoPlayNextEnabled && hasNext -> PlaybackEndAction.AUTO_NEXT
        isShort && shortsModeEnabled && shortsLoopEnabled -> PlaybackEndAction.LOOP_CURRENT
        !isShort && serverAutoPlayNextEpisodeEnabled && hasNext -> PlaybackEndAction.AUTO_NEXT
        else -> PlaybackEndAction.STOP_AND_CLOSE
    }
}

object QueueSiblingSelector {
    fun selectQueueIds(
        currentItemId: UUID,
        currentIsShort: Boolean,
        isEpisode: Boolean,
        candidates: List<SiblingCandidate>,
    ): List<UUID> {
        if (candidates.isEmpty()) return listOf(currentItemId)
        val filtered = when {
            isEpisode -> candidates
            currentIsShort -> {
                val shortsOnly = candidates.filter { it.isShort || it.id == currentItemId }
                if (shortsOnly.size > 1) shortsOnly else candidates
            }
            else -> {
                val longOnly = candidates.filter { !it.isShort || it.id == currentItemId }
                if (longOnly.size > 1) longOnly else candidates
            }
        }
        val ids = filtered.map { it.id }.distinct()
        return if (currentItemId in ids) ids else listOf(currentItemId) + ids
    }
}
