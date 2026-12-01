package org.jellyfin.mobile.player.ui

import java.time.LocalDateTime
import org.jellyfin.sdk.model.api.ChapterInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@Suppress("MagicNumber")
class ChapterTimelineGeometryTest {
    private fun ch(name: String, startSec: Long, tag: String? = null) = ChapterInfo(
        startPositionTicks = startSec * 10_000_000L,
        name = name,
        imagePath = null,
        imageDateModified = LocalDateTime.of(2026, 1, 1, 0, 0),
        imageTag = tag,
    )

    @Test
    fun `normalizeChapters returns empty for empty, single, or zero duration`() {
        assertTrue(ChapterTimelineGeometry.normalizeChapters(null, 60_000L).isEmpty())
        assertTrue(ChapterTimelineGeometry.normalizeChapters(emptyList(), 60_000L).isEmpty())
        assertTrue(ChapterTimelineGeometry.normalizeChapters(listOf(ch("Intro", 0)), 60_000L).isEmpty())
        assertTrue(ChapterTimelineGeometry.normalizeChapters(listOf(ch("A", 0), ch("B", 30)), 0L).isEmpty())
    }

    @Test
    fun `normalizeChapters sorts, snaps leading gap, deduplicates, and preserves API index`() {
        val input = listOf(
            ch("Part 2", 30, "tag2"),
            ch("Part 1", 1, "tag1"),
            ch("Part 2", 35, "dupTitle"),
            ch("Outro", 90, "tag3"),
        )
        val result = ChapterTimelineGeometry.normalizeChapters(input, 100_000L)
        assertEquals(3, result.size)
        assertEquals(1, result[0].index)
        assertEquals(0L, result[0].startMs)
        assertEquals(30_000L, result[0].endMs)
        assertEquals("Part 1", result[0].name)
        assertEquals("tag1", result[0].imageTag)

        assertEquals(0, result[1].index)
        assertEquals(30_000L, result[1].startMs)
        assertEquals(90_000L, result[1].endMs)

        assertEquals(3, result[2].index)
        assertEquals(90_000L, result[2].startMs)
        assertEquals(100_000L, result[2].endMs)
    }

    @Test
    fun `normalizeChapters prepends blank opening segment when first chapter starts after 2s`() {
        val input = listOf(ch("First", 5), ch("Second", 40))
        val result = ChapterTimelineGeometry.normalizeChapters(input, 60_000L)
        assertEquals(3, result.size)
        assertEquals(-1, result[0].index)
        assertEquals(0L, result[0].startMs)
        assertEquals(5_000L, result[0].endMs)
        assertEquals("First", result[1].name)
    }

    @Test
    fun `findChapterIndex handles boundary positions cleanly`() {
        val segments = ChapterTimelineGeometry.normalizeChapters(
            listOf(ch("A", 0), ch("B", 10), ch("C", 30)),
            60_000L,
        )
        assertEquals(-1, ChapterTimelineGeometry.findChapterIndex(emptyList(), 5_000L))
        assertEquals(0, ChapterTimelineGeometry.findChapterIndex(segments, -100L))
        assertEquals(0, ChapterTimelineGeometry.findChapterIndex(segments, 0L))
        assertEquals(0, ChapterTimelineGeometry.findChapterIndex(segments, 9_999L))
        assertEquals(1, ChapterTimelineGeometry.findChapterIndex(segments, 10_000L))
        assertEquals(2, ChapterTimelineGeometry.findChapterIndex(segments, 30_000L))
        assertEquals(2, ChapterTimelineGeometry.findChapterIndex(segments, 99_000L))
    }

    @Test
    fun `computeSegmentBounds adds gaps for multiple chapters and compresses gaps for many short chapters`() {
        val four = ChapterTimelineGeometry.normalizeChapters(
            listOf(ch("1", 0), ch("2", 25), ch("3", 50), ch("4", 75)),
            100_000L,
        )
        val bounds = ChapterTimelineGeometry.computeSegmentBounds(10f, 410f, 4f, four, 100_000L)
        assertEquals(4, bounds.size)
        assertEquals(10f, bounds.first().left)
        assertEquals(410f, bounds.last().right)
        for (i in 0 until bounds.size - 1) {
            assertEquals(4f, bounds[i + 1].left - bounds[i].right, 0.01f)
            assertTrue(bounds[i].right > bounds[i].left)
        }

        // Single/empty returns continuous bar without gaps
        val singleBounds = ChapterTimelineGeometry.computeSegmentBounds(0f, 200f, 4f, emptyList(), 100_000L)
        assertEquals(1, singleBounds.size)
        assertEquals(0f, singleBounds[0].left)
        assertEquals(200f, singleBounds[0].right)

        // Many chapters on a narrow track: gap shrinks so total gaps <= 35%
        val many = (0 until 20).map { ch("S$it", it.toLong() * 5L) }
        val normMany = ChapterTimelineGeometry.normalizeChapters(many, 100_000L)
        val narrow = ChapterTimelineGeometry.computeSegmentBounds(0f, 100f, 10f, normMany, 100_000L)
        assertEquals(20, narrow.size)
        assertTrue(narrow.all { it.right > it.left })

        // Zero width track returns empty
        assertTrue(ChapterTimelineGeometry.computeSegmentBounds(10f, 10f, 4f, four, 100_000L).isEmpty())
    }

    @Test
    fun `formatChapterTime formats mm_ss and hh_mm_ss`() {
        assertEquals("0:00", ChapterTimelineGeometry.formatChapterTime(0L))
        assertEquals("0:43", ChapterTimelineGeometry.formatChapterTime(43_000L))
        assertEquals("9:09", ChapterTimelineGeometry.formatChapterTime(549_000L))
        assertEquals("1:02:05", ChapterTimelineGeometry.formatChapterTime(3_725_000L))
    }
}
