package org.jellyfin.mobile.player.ui

import org.jellyfin.sdk.model.api.ChapterInfo
import kotlin.math.min

data class ChapterSegment(
    val index: Int,
    val name: String,
    val startMs: Long,
    val endMs: Long,
    val imageTag: String?,
)

data class SegmentPixelBounds(
    val index: Int,
    val left: Float,
    val right: Float,
)

object ChapterTimelineGeometry {
    private const val TICKS_PER_MS = 10_000L
    private const val SNAP_FIRST_THRESHOLD_MS = 2_000L
    private const val MIN_SEGMENT_DURATION_MS = 100L
    private const val MAX_GAP_FRACTION = 0.35f
    private const val SECONDS_PER_MINUTE = 60L
    private const val SECONDS_PER_HOUR = 3_600L
    private const val MS_PER_SECOND = 1_000L
    private const val MILLIS_ROUNDING_OFFSET = 500L

    fun normalizeChapters(chapters: List<ChapterInfo>?, durationMs: Long): List<ChapterSegment> {
        if (chapters.isNullOrEmpty() || durationMs <= 0L) return emptyList()
        val maxStart = (durationMs - MIN_SEGMENT_DURATION_MS).coerceAtLeast(0L)

        val indexed = chapters.mapIndexedNotNull { originalIndex, info ->
            val rawTicks = info.startPositionTicks
            if (rawTicks < 0L) return@mapIndexedNotNull null
            val startMs = (rawTicks / TICKS_PER_MS).coerceIn(0L, maxStart)
            val title = info.name?.trim().orEmpty()
            Triple(originalIndex, startMs, title to info.imageTag)
        }.sortedBy { it.second }

        if (indexed.size < 2) return emptyList()

        val working = deduplicateChapters(indexed, durationMs)
        if (working.size < 2) return emptyList()

        return working.mapIndexed { i, entry ->
            val endMs = if (i + 1 < working.size) working[i + 1].second else durationMs
            ChapterSegment(
                index = entry.first,
                name = entry.third.first,
                startMs = entry.second,
                endMs = endMs,
                imageTag = entry.third.second,
            )
        }
    }

    private fun deduplicateChapters(
        indexed: List<Triple<Int, Long, Pair<String, String?>>>,
        durationMs: Long,
    ): List<Triple<Int, Long, Pair<String, String?>>> {
        val working = mutableListOf<Triple<Int, Long, Pair<String, String?>>>()
        val first = indexed.first()
        when {
            first.second in 1L..SNAP_FIRST_THRESHOLD_MS ->
                working.add(first.copy(second = 0L))
            first.second > SNAP_FIRST_THRESHOLD_MS -> {
                working.add(Triple(-1, 0L, "" to null))
                working.add(first)
            }
            else -> working.add(first)
        }
        indexed.drop(1).forEach { item ->
            val prev = working.last()
            val prevTitle = prev.third.first
            val curTitle = item.third.first
            if (curTitle.isNotEmpty() && curTitle == prevTitle) return@forEach
            val adjustedStart = if (item.second - prev.second < MIN_SEGMENT_DURATION_MS) {
                if (working.size == 1 && prev.second == 0L) return@forEach
                prev.second + MIN_SEGMENT_DURATION_MS
            } else {
                item.second
            }
            if (adjustedStart < durationMs - MIN_SEGMENT_DURATION_MS / 2L) {
                working.add(item.copy(second = adjustedStart))
            }
        }
        return working
    }

    fun findChapterIndex(segments: List<ChapterSegment>, positionMs: Long): Int {
        if (segments.isEmpty()) return -1
        val pos = positionMs.coerceAtLeast(0L)
        var found = 0
        for (i in segments.indices) {
            if (pos >= segments[i].startMs) {
                found = i
            } else {
                break
            }
        }
        return found
    }

    fun computeSegmentBounds(
        trackLeft: Float,
        trackRight: Float,
        gapPx: Float,
        segments: List<ChapterSegment>,
        durationMs: Long,
    ): List<SegmentPixelBounds> {
        val totalWidth = trackRight - trackLeft
        if (totalWidth <= 0f || durationMs <= 0L) return emptyList()
        if (segments.size < 2) {
            return listOf(SegmentPixelBounds(index = 0, left = trackLeft, right = trackRight))
        }

        val gapCount = segments.size - 1
        val maxTotalGap = totalWidth * MAX_GAP_FRACTION
        val effectiveGap = min(gapPx.coerceAtLeast(0f), maxTotalGap / gapCount)
        val usableWidth = totalWidth - effectiveGap * gapCount
        val totalDur = durationMs.toFloat()

        val result = ArrayList<SegmentPixelBounds>(segments.size)
        var cursor = trackLeft
        segments.forEachIndexed { i, seg ->
            val segDur = (seg.endMs - seg.startMs).coerceAtLeast(0L)
            val width = usableWidth * (segDur / totalDur)
            val left = if (i == 0) trackLeft else cursor
            val right = if (i == segments.lastIndex) trackRight else (left + width).coerceAtMost(trackRight)
            result.add(SegmentPixelBounds(index = i, left = left, right = right))
            cursor = right + effectiveGap
        }
        return result
    }

    fun formatChapterTime(positionMs: Long): String {
        val clampedMs = positionMs.coerceAtLeast(0L)
        val totalSec = (clampedMs + MILLIS_ROUNDING_OFFSET) / MS_PER_SECOND
        val hours = totalSec / SECONDS_PER_HOUR
        val minutes = (totalSec % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
        val seconds = totalSec % SECONDS_PER_MINUTE
        return if (hours > 0L) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%d:%02d".format(minutes, seconds)
        }
    }
}
