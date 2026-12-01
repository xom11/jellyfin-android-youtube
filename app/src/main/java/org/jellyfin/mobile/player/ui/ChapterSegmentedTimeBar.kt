package org.jellyfin.mobile.player.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.TimeBar
import org.jellyfin.mobile.R
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.roundToLong

@Suppress("TooManyFunctions")
@OptIn(UnstableApi::class)
class ChapterSegmentedTimeBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr), TimeBar {

    private val density = context.resources.displayMetrics.density
    private val idleTrackHeightPx = IDLE_TRACK_HEIGHT_DP * density
    private val activeTrackHeightPx = ACTIVE_TRACK_HEIGHT_DP * density
    private val segmentGapPx = SEGMENT_GAP_DP * density
    private val idleScrubberRadiusPx = (IDLE_SCRUBBER_DIAMETER_DP * HALF) * density
    private val draggedScrubberRadiusPx = (DRAGGED_SCRUBBER_DIAMETER_DP * HALF) * density

    private val playedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.playback_timebar_played)
        style = Paint.Style.FILL
    }
    private val bufferedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.playback_timebar_buffered)
        style = Paint.Style.FILL
    }
    private val unplayedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.playback_timebar_unplayed_youtube)
        style = Paint.Style.FILL
    }
    private val scrubberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.playback_timebar_played)
        style = Paint.Style.FILL
    }

    private val listeners = CopyOnWriteArraySet<TimeBar.OnScrubListener>()
    private val drawRect = RectF()
    private val clipRect = RectF()

    private var segments: List<ChapterSegment> = emptyList()
    private var cachedBounds: List<SegmentPixelBounds> = emptyList()
    private var cachedWidth = -1
    private var cachedDuration = C.TIME_UNSET

    private var durationMs = C.TIME_UNSET
    private var positionMs = 0L
    private var bufferedPositionMs = 0L
    private var scrubPositionMs = 0L
    private var scrubbing = false
    private var lastScrubbedChapterIdx = -1
    private var expandFraction = 0f
    private var drawPosX = 0f
    private var drawBufX = 0f

    private var expandAnimator: ValueAnimator? = null

    init {
        isFocusable = true
    }

    fun setChapters(chapters: List<ChapterSegment>) {
        if (segments == chapters) return
        segments = chapters
        cachedBounds = emptyList()
        invalidate()
    }

    override fun addListener(listener: TimeBar.OnScrubListener) {
        listeners.add(listener)
    }

    override fun removeListener(listener: TimeBar.OnScrubListener) {
        listeners.remove(listener)
    }

    override fun setKeyTimeIncrement(time: Long) = Unit

    override fun setKeyCountIncrement(count: Int) = Unit

    override fun setPosition(position: Long) {
        if (this.positionMs == position) return
        this.positionMs = position
        if (!scrubbing) invalidate()
    }

    override fun setBufferedPosition(bufferedPosition: Long) {
        if (this.bufferedPositionMs == bufferedPosition) return
        this.bufferedPositionMs = bufferedPosition
        invalidate()
    }

    override fun setDuration(duration: Long) {
        if (this.durationMs == duration) return
        this.durationMs = duration
        if (scrubbing && duration > 0L) {
            scrubPositionMs = scrubPositionMs.coerceIn(0L, duration)
        }
        cachedBounds = emptyList()
        invalidate()
    }

    override fun getPreferredUpdateDelay(): Long {
        val trackW = (trackRight() - trackLeft()).toInt()
        return if (trackW <= 0 || durationMs <= 0L || durationMs == C.TIME_UNSET) {
            MAX_UPDATE_DELAY_MS
        } else {
            (durationMs / trackW).coerceIn(MIN_UPDATE_DELAY_MS, MAX_UPDATE_DELAY_MS)
        }
    }

    override fun setAdGroupTimesMs(
        adGroupTimesMs: LongArray?,
        playedAdGroups: BooleanArray?,
        adGroupCount: Int,
    ) = Unit

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        if (scrubbing && !enabled) stopScrubbing(canceled = true)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val minHeight = (MIN_TOUCH_HEIGHT_DP * density).toInt()
        val resolvedHeight = resolveSize(minHeight, heightMeasureSpec)
        val resolvedWidth = getDefaultSize(suggestedMinimumWidth, widthMeasureSpec)
        setMeasuredDimension(resolvedWidth, resolvedHeight)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = trackLeft()
        val right = trackRight()
        if (right <= left) return

        val centerY = height * HALF
        val displayDuration = if (durationMs > 0L && durationMs != C.TIME_UNSET) durationMs else 0L
        val displayPos = (if (scrubbing) scrubPositionMs else positionMs).coerceIn(0L, displayDuration)
        val displayBuffered = bufferedPositionMs.coerceIn(0L, displayDuration)

        if (displayDuration <= 0L) {
            drawPosX = 0f
            drawBufX = 0f
            drawSingleBar(canvas, left, right, idleTrackHeightPx)
            return
        }

        val bounds = resolveBounds(left, right, displayDuration)
        drawPosX = positionToX(displayPos, displayDuration, left, right)
        drawBufX = positionToX(displayBuffered, displayDuration, left, right)
        val hoveredChapter = if (scrubbing && segments.size >= 2) {
            ChapterTimelineGeometry.findChapterIndex(segments, displayPos)
        } else {
            -1
        }

        for (seg in bounds) {
            val isHovered = seg.index == hoveredChapter
            val h = if (isHovered) {
                idleTrackHeightPx + (activeTrackHeightPx - idleTrackHeightPx) * expandFraction
            } else {
                idleTrackHeightPx
            }
            drawSingleBar(canvas, seg.left, seg.right, h)
        }

        val thumbRadius = idleScrubberRadiusPx + (draggedScrubberRadiusPx - idleScrubberRadiusPx) * expandFraction
        canvas.drawCircle(drawPosX, centerY, thumbRadius, scrubberPaint)
    }

    private fun drawSingleBar(
        canvas: Canvas,
        segLeft: Float,
        segRight: Float,
        barHeight: Float,
    ) {
        if (segRight <= segLeft) return
        val centerY = height * HALF
        val halfH = barHeight * HALF
        val top = centerY - halfH
        val bottom = centerY + halfH
        val radius = halfH

        drawRect.set(segLeft, top, segRight, bottom)
        canvas.drawRoundRect(drawRect, radius, radius, unplayedPaint)

        val clampedBuf = drawBufX.coerceIn(segLeft, segRight)
        if (clampedBuf > segLeft) {
            drawClippedFill(canvas, clampedBuf, radius, bufferedPaint)
        }
        val clampedPos = drawPosX.coerceIn(segLeft, segRight)
        if (clampedPos > segLeft) {
            drawClippedFill(canvas, clampedPos, radius, playedPaint)
        }
    }

    private fun drawClippedFill(
        canvas: Canvas,
        fillRight: Float,
        radius: Float,
        paint: Paint,
    ) {
        clipRect.set(drawRect.left, drawRect.top, fillRight, drawRect.bottom)
        canvas.save()
        canvas.clipRect(clipRect)
        canvas.drawRoundRect(drawRect, radius, radius, paint)
        canvas.restore()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || durationMs <= 0L || durationMs == C.TIME_UNSET) return false
        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                startScrubbing(xToPosition(event.x))
                true
            }
            MotionEvent.ACTION_MOVE -> {
                if (scrubbing) updateScrubbing(xToPosition(event.x))
                true
            }
            MotionEvent.ACTION_UP -> {
                if (scrubbing) stopScrubbing(canceled = false)
                parent?.requestDisallowInterceptTouchEvent(false)
                true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (scrubbing) stopScrubbing(canceled = true)
                parent?.requestDisallowInterceptTouchEvent(false)
                true
            }
            else -> super.onTouchEvent(event)
        }
    }

    private fun startScrubbing(posMs: Long) {
        scrubbing = true
        scrubPositionMs = posMs
        lastScrubbedChapterIdx = ChapterTimelineGeometry.findChapterIndex(segments, posMs)
        animateExpand(true)
        listeners.forEach { it.onScrubStart(this, posMs) }
        invalidate()
    }

    private fun updateScrubbing(posMs: Long) {
        scrubPositionMs = posMs
        val currentIdx = ChapterTimelineGeometry.findChapterIndex(segments, posMs)
        if (segments.size >= 2 && currentIdx != lastScrubbedChapterIdx) {
            lastScrubbedChapterIdx = currentIdx
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        listeners.forEach { it.onScrubMove(this, posMs) }
        invalidate()
    }

    private fun stopScrubbing(canceled: Boolean) {
        scrubbing = false
        lastScrubbedChapterIdx = -1
        animateExpand(false)
        if (!canceled) {
            positionMs = scrubPositionMs
        }
        listeners.forEach { it.onScrubStop(this, scrubPositionMs, canceled) }
        invalidate()
    }

    private fun animateExpand(expanded: Boolean) {
        expandAnimator?.cancel()
        val target = if (expanded) 1f else 0f
        expandAnimator = ValueAnimator.ofFloat(expandFraction, target).apply {
            duration = EXPAND_ANIM_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                expandFraction = anim.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun resolveBounds(left: Float, right: Float, durMs: Long): List<SegmentPixelBounds> {
        if (cachedBounds.isEmpty() || cachedWidth != width || cachedDuration != durMs) {
            cachedWidth = width
            cachedDuration = durMs
            cachedBounds = ChapterTimelineGeometry.computeSegmentBounds(left, right, segmentGapPx, segments, durMs)
        }
        return cachedBounds
    }

    private fun trackLeft(): Float = paddingLeft + draggedScrubberRadiusPx

    private fun trackRight(): Float = (width - paddingRight - draggedScrubberRadiusPx).coerceAtLeast(trackLeft())

    private fun positionToX(posMs: Long, durMs: Long, left: Float, right: Float): Float {
        if (durMs <= 0L) return left
        val ratio = (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)
        return left + (right - left) * ratio
    }

    private fun xToPosition(x: Float): Long {
        val left = trackLeft()
        val right = trackRight()
        if (right <= left || durationMs <= 0L) return 0L
        val ratio = ((x - left) / (right - left)).coerceIn(0f, 1f)
        return (ratio * durationMs).roundToLong().coerceIn(0L, durationMs)
    }

    companion object {
        private const val HALF = 0.5f
        private const val IDLE_TRACK_HEIGHT_DP = 3.5f
        private const val ACTIVE_TRACK_HEIGHT_DP = 6.5f
        private const val SEGMENT_GAP_DP = 2.5f
        private const val IDLE_SCRUBBER_DIAMETER_DP = 14f
        private const val DRAGGED_SCRUBBER_DIAMETER_DP = 20f
        private const val MIN_TOUCH_HEIGHT_DP = 28f
        private const val EXPAND_ANIM_MS = 120L
        private const val MIN_UPDATE_DELAY_MS = 33L
        private const val MAX_UPDATE_DELAY_MS = 500L
    }
}
