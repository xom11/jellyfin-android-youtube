package org.jellyfin.mobile.player.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

@Suppress("MagicNumber")
class ShortsPlayerHelperTest {
    @Test
    fun `detects portrait short up to 185 seconds and rejects long or landscape videos`() {
        assertTrue(ShortsDetector.isShort(1080, 1920, 45L))
        assertTrue(ShortsDetector.isShort(1080, 1920, 185L))
        assertTrue(ShortsDetector.isShort(720, 1280, null))
        assertTrue(ShortsDetector.isShort(720, 1280, 0L))

        assertFalse(ShortsDetector.isShort(1080, 1920, 186L))
        assertFalse(ShortsDetector.isShort(1920, 1080, 30L))
        assertFalse(ShortsDetector.isShort(1080, 1080, 30L))
        assertFalse(ShortsDetector.isShort(null, 1920, 30L))
        assertFalse(ShortsDetector.isShort(1080, 0, 30L))
    }

    @Test
    fun `detects rotated portrait shorts and video size aspect ratio accurately`() {
        assertTrue(ShortsDetector.isShort(1920, 1080, 45L, rotationDegrees = 90))
        assertTrue(ShortsDetector.isShort(1920, 1080, 45L, rotationDegrees = 270))
        assertTrue(ShortsDetector.isShort(1920, 1080, 45L, rotationDegrees = -90))
        assertFalse(ShortsDetector.isShort(1920, 1080, 45L, rotationDegrees = 0))
        assertFalse(ShortsDetector.isShort(1920, 1080, 45L, rotationDegrees = 180))
        assertFalse(ShortsDetector.isShort(1920, 1080, 200L, rotationDegrees = 90))
        assertFalse(ShortsDetector.isShort(1080, 1920, 45L, rotationDegrees = 90))

        assertTrue(ShortsDetector.isShort(1920, 1080, 45L, aspectRatioString = "9:16"))
        assertTrue(ShortsDetector.isShort(null, null, 45L, aspectRatioString = "9:16"))
        assertTrue(ShortsDetector.isShort(null, null, 45L, aspectRatioString = "0.5625"))
        assertFalse(ShortsDetector.isShort(null, null, 45L, aspectRatioString = "16:9"))
        assertFalse(ShortsDetector.isShort(null, null, 45L, aspectRatioString = "invalid"))

        assertTrue(ShortsDetector.isShortFromVideoSize(1080, 1920, 0, 1f, 60L))
        assertTrue(ShortsDetector.isShortFromVideoSize(1920, 1080, 90, 1f, 60L))
        assertTrue(ShortsDetector.isShortFromVideoSize(1920, 1080, 270, 1f, 60L))
        assertFalse(ShortsDetector.isShortFromVideoSize(1920, 1080, 0, 1f, 60L))
        assertFalse(ShortsDetector.isShortFromVideoSize(1080, 1920, 0, 1f, 300L))
        assertFalse(ShortsDetector.isShortFromVideoSize(0, 1920, 0, 1f, 60L))
    }

    @Test
    fun `splits vertical gestures into left brightness, center switch, and right volume`() {
        val width = 1000
        assertEquals(
            VerticalSwipeZone.LEFT_BRIGHTNESS,
            ShortsGestureGeometry.resolveVerticalZone(100f, width, centerSwitchEnabled = true),
        )
        assertEquals(
            VerticalSwipeZone.LEFT_BRIGHTNESS,
            ShortsGestureGeometry.resolveVerticalZone(249f, width, centerSwitchEnabled = true),
        )
        assertEquals(
            VerticalSwipeZone.CENTER_SWITCH,
            ShortsGestureGeometry.resolveVerticalZone(250f, width, centerSwitchEnabled = true),
        )
        assertEquals(
            VerticalSwipeZone.CENTER_SWITCH,
            ShortsGestureGeometry.resolveVerticalZone(750f, width, centerSwitchEnabled = true),
        )
        assertEquals(
            VerticalSwipeZone.RIGHT_VOLUME,
            ShortsGestureGeometry.resolveVerticalZone(751f, width, centerSwitchEnabled = true),
        )
        assertEquals(
            VerticalSwipeZone.RIGHT_VOLUME,
            ShortsGestureGeometry.resolveVerticalZone(950f, width, centerSwitchEnabled = true),
        )
    }

    @Test
    fun `falls back to 50 50 left-right zones when center switch is disabled`() {
        val width = 1000
        assertEquals(
            VerticalSwipeZone.LEFT_BRIGHTNESS,
            ShortsGestureGeometry.resolveVerticalZone(400f, width, centerSwitchEnabled = false),
        )
        assertEquals(
            VerticalSwipeZone.RIGHT_VOLUME,
            ShortsGestureGeometry.resolveVerticalZone(600f, width, centerSwitchEnabled = false),
        )
    }

    @Test
    fun `resolves swipe axis with horizontal, vertical thumb arc, and diagonal deadband`() {
        assertEquals(SwipeAxis.HORIZONTAL, ShortsGestureGeometry.resolveSwipeAxis(100f, 20f))
        assertEquals(SwipeAxis.HORIZONTAL, ShortsGestureGeometry.resolveSwipeAxis(-100f, 66f))
        assertEquals(SwipeAxis.NONE, ShortsGestureGeometry.resolveSwipeAxis(100f, 67f))

        // ~30 degree vertical thumb arc: abs(deltaY)=180 > abs(deltaX)*1.4=140
        assertEquals(SwipeAxis.VERTICAL, ShortsGestureGeometry.resolveSwipeAxis(100f, 180f))
        assertEquals(SwipeAxis.VERTICAL, ShortsGestureGeometry.resolveSwipeAxis(-100f, -141f))
        assertEquals(SwipeAxis.VERTICAL, ShortsGestureGeometry.resolveSwipeAxis(0f, 10f))

        // Diagonal deadband
        assertEquals(SwipeAxis.NONE, ShortsGestureGeometry.resolveSwipeAxis(100f, 100f))
        assertEquals(SwipeAxis.NONE, ShortsGestureGeometry.resolveSwipeAxis(100f, 140f))
        assertEquals(SwipeAxis.NONE, ShortsGestureGeometry.resolveSwipeAxis(0f, 0f))
    }

    @Test
    fun `applies boundary damping when swiping past ends`() {
        val height = 2000
        assertEquals(
            -300f,
            ShortsGestureGeometry.computeDragTranslation(-300f, height, hasPrevious = true, hasNext = true),
            0.01f,
        )
        assertEquals(
            -300f * ShortsGestureGeometry.BOUNDARY_DAMPING,
            ShortsGestureGeometry.computeDragTranslation(-300f, height, hasPrevious = true, hasNext = false),
            0.01f,
        )
        assertEquals(
            300f * ShortsGestureGeometry.BOUNDARY_DAMPING,
            ShortsGestureGeometry.computeDragTranslation(300f, height, hasPrevious = false, hasNext = true),
            0.01f,
        )
    }

    @Test
    fun `checks commit distance threshold cleanly`() {
        val height = 1000
        assertFalse(ShortsGestureGeometry.hasReachedCommitThreshold(0f, height))
        assertFalse(ShortsGestureGeometry.hasReachedCommitThreshold(-139f, height))
        assertTrue(ShortsGestureGeometry.hasReachedCommitThreshold(-140f, height))
        assertTrue(ShortsGestureGeometry.hasReachedCommitThreshold(140f, height))
        assertTrue(ShortsGestureGeometry.hasReachedCommitThreshold(220f, height))

        // Coerced minimum 1f when viewHeight <= 0
        assertFalse(ShortsGestureGeometry.hasReachedCommitThreshold(0.5f, 0))
        assertTrue(ShortsGestureGeometry.hasReachedCommitThreshold(-1f, 0))
    }

    @Test
    fun `resolves swipe outcome by distance, velocity fling, and boundary limits`() {
        val height = 1000
        assertEquals(
            ShortsSwipeOutcome.NEXT,
            ShortsGestureGeometry.resolveSwipeOutcome(-170f, 0f, height, hasPrevious = true, hasNext = true),
        )
        assertEquals(
            ShortsSwipeOutcome.NEXT,
            ShortsGestureGeometry.resolveSwipeOutcome(-140f, 0f, height, hasPrevious = true, hasNext = true),
        )
        assertEquals(
            ShortsSwipeOutcome.CANCEL,
            ShortsGestureGeometry.resolveSwipeOutcome(-139f, 0f, height, hasPrevious = true, hasNext = true),
        )
        assertEquals(
            ShortsSwipeOutcome.NEXT,
            ShortsGestureGeometry.resolveSwipeOutcome(-70f, -1300f, height, hasPrevious = true, hasNext = true),
        )
        assertEquals(
            ShortsSwipeOutcome.NEXT,
            ShortsGestureGeometry.resolveSwipeOutcome(-45f, -950f, height, hasPrevious = true, hasNext = true),
        )
        assertEquals(
            ShortsSwipeOutcome.CANCEL,
            ShortsGestureGeometry.resolveSwipeOutcome(-40f, -1300f, height, hasPrevious = true, hasNext = true),
        )
        assertEquals(
            ShortsSwipeOutcome.CANCEL,
            ShortsGestureGeometry.resolveSwipeOutcome(-70f, -949f, height, hasPrevious = true, hasNext = true),
        )
        assertEquals(
            ShortsSwipeOutcome.PREVIOUS,
            ShortsGestureGeometry.resolveSwipeOutcome(170f, 0f, height, hasPrevious = true, hasNext = true),
        )
        assertEquals(
            ShortsSwipeOutcome.PREVIOUS,
            ShortsGestureGeometry.resolveSwipeOutcome(140f, 0f, height, hasPrevious = true, hasNext = true),
        )
        assertEquals(
            ShortsSwipeOutcome.PREVIOUS,
            ShortsGestureGeometry.resolveSwipeOutcome(70f, 1300f, height, hasPrevious = true, hasNext = true),
        )
        assertEquals(
            ShortsSwipeOutcome.PREVIOUS,
            ShortsGestureGeometry.resolveSwipeOutcome(45f, 950f, height, hasPrevious = true, hasNext = true),
        )
        assertEquals(
            ShortsSwipeOutcome.CANCEL,
            ShortsGestureGeometry.resolveSwipeOutcome(-40f, 0f, height, hasPrevious = true, hasNext = true),
        )
        assertEquals(
            ShortsSwipeOutcome.CANCEL,
            ShortsGestureGeometry.resolveSwipeOutcome(-300f, -1800f, height, hasPrevious = true, hasNext = false),
        )
        assertEquals(
            ShortsSwipeOutcome.CANCEL,
            ShortsGestureGeometry.resolveSwipeOutcome(300f, 1800f, height, hasPrevious = false, hasNext = true),
        )
    }

    @Test
    fun `steps and formats brightness cleanly within bounds`() {
        assertEquals(0.6f, ShortsGestureGeometry.stepBrightness(0.5f, 1), 0.001f)
        assertEquals(0.4f, ShortsGestureGeometry.stepBrightness(0.5f, -1), 0.001f)
        assertEquals(0.01f, ShortsGestureGeometry.stepBrightness(0.05f, -2), 0.001f)
        assertEquals(1.0f, ShortsGestureGeometry.stepBrightness(0.95f, 2), 0.001f)

        assertEquals("Auto", ShortsGestureGeometry.formatBrightnessPercent(0.5f, isAuto = true))
        assertEquals("60%", ShortsGestureGeometry.formatBrightnessPercent(0.6f, isAuto = false))
    }

    @Test
    fun `resolves playback end action for shorts when auto-next is enabled`() {
        assertEquals(
            PlaybackEndAction.AUTO_NEXT,
            PlaybackEndPolicy.resolve(
                isShort = true,
                autoPlayNextEnabled = true,
                shortsLoopEnabled = true,
                serverAutoPlayNextEpisodeEnabled = false,
                hasNext = true,
            ),
        )
        assertEquals(
            PlaybackEndAction.LOOP_CURRENT,
            PlaybackEndPolicy.resolve(
                isShort = true,
                autoPlayNextEnabled = true,
                shortsLoopEnabled = true,
                serverAutoPlayNextEpisodeEnabled = false,
                hasNext = false,
            ),
        )
        assertEquals(
            PlaybackEndAction.STOP_AND_CLOSE,
            PlaybackEndPolicy.resolve(
                isShort = true,
                autoPlayNextEnabled = true,
                shortsLoopEnabled = false,
                serverAutoPlayNextEpisodeEnabled = false,
                hasNext = false,
            ),
        )
    }

    @Test
    fun `resolves playback end action for shorts when auto-next is disabled`() {
        assertEquals(
            PlaybackEndAction.LOOP_CURRENT,
            PlaybackEndPolicy.resolve(
                isShort = true,
                autoPlayNextEnabled = false,
                shortsLoopEnabled = true,
                serverAutoPlayNextEpisodeEnabled = false,
                hasNext = true,
            ),
        )
        // Loop works on Shorts independently of server next-episode auto-play
        assertEquals(
            PlaybackEndAction.LOOP_CURRENT,
            PlaybackEndPolicy.resolve(
                isShort = true,
                autoPlayNextEnabled = false,
                shortsLoopEnabled = true,
                serverAutoPlayNextEpisodeEnabled = true,
                hasNext = true,
                autoPlayNextPreferenceSet = false,
            ),
        )
        assertEquals(
            PlaybackEndAction.STOP_AND_CLOSE,
            PlaybackEndPolicy.resolve(
                isShort = true,
                autoPlayNextEnabled = false,
                shortsLoopEnabled = false,
                serverAutoPlayNextEpisodeEnabled = true,
                hasNext = true,
            ),
        )
    }

    @Test
    fun `resolves playback end action for long videos respecting explicit app preference`() {
        assertEquals(
            PlaybackEndAction.AUTO_NEXT,
            PlaybackEndPolicy.resolve(
                isShort = false,
                autoPlayNextEnabled = true,
                shortsLoopEnabled = true,
                serverAutoPlayNextEpisodeEnabled = false,
                hasNext = true,
                autoPlayNextPreferenceSet = true,
            ),
        )
        // Explicit app OFF overrides server auto-play next episode
        assertEquals(
            PlaybackEndAction.STOP_AND_CLOSE,
            PlaybackEndPolicy.resolve(
                isShort = false,
                autoPlayNextEnabled = false,
                shortsLoopEnabled = true,
                serverAutoPlayNextEpisodeEnabled = true,
                hasNext = true,
                autoPlayNextPreferenceSet = true,
            ),
        )
        // Unset app preference still falls back to server auto-play next episode
        assertEquals(
            PlaybackEndAction.AUTO_NEXT,
            PlaybackEndPolicy.resolve(
                isShort = false,
                autoPlayNextEnabled = false,
                shortsLoopEnabled = true,
                serverAutoPlayNextEpisodeEnabled = true,
                hasNext = true,
                autoPlayNextPreferenceSet = false,
            ),
        )
        assertEquals(
            PlaybackEndAction.STOP_AND_CLOSE,
            PlaybackEndPolicy.resolve(
                isShort = false,
                autoPlayNextEnabled = false,
                shortsLoopEnabled = true,
                serverAutoPlayNextEpisodeEnabled = false,
                hasNext = true,
                autoPlayNextPreferenceSet = false,
            ),
        )
        assertEquals(
            PlaybackEndAction.STOP_AND_CLOSE,
            PlaybackEndPolicy.resolve(
                isShort = false,
                autoPlayNextEnabled = true,
                shortsLoopEnabled = true,
                serverAutoPlayNextEpisodeEnabled = true,
                hasNext = false,
                autoPlayNextPreferenceSet = true,
            ),
        )
    }

    @Test
    fun `resolves display states consistently for shorts and long videos`() {
        assertEquals(
            EndBehaviorDisplayState.AUTO_NEXT,
            PlaybackEndPolicy.resolveDisplayState(
                isShort = true,
                autoPlayNextEnabled = true,
                shortsLoopEnabled = true,
            ),
        )
        assertEquals(
            EndBehaviorDisplayState.LOOP,
            PlaybackEndPolicy.resolveDisplayState(
                isShort = true,
                autoPlayNextEnabled = false,
                shortsLoopEnabled = true,
            ),
        )
        assertEquals(
            EndBehaviorDisplayState.STOP,
            PlaybackEndPolicy.resolveDisplayState(
                isShort = true,
                autoPlayNextEnabled = false,
                shortsLoopEnabled = false,
            ),
        )
        assertEquals(
            EndBehaviorDisplayState.STOP,
            PlaybackEndPolicy.resolveDisplayState(
                isShort = false,
                autoPlayNextEnabled = false,
                shortsLoopEnabled = true,
            ),
        )
    }

    @Test
    fun `resolves toggle transitions consistently for shorts and long videos`() {
        // Shorts toggle alternates AUTO_NEXT <-> LOOP (and STOP -> AUTO_NEXT)
        assertEquals(
            EndBehaviorDisplayState.LOOP,
            PlaybackEndPolicy.resolveNextToggleState(
                isShort = true,
                autoPlayNextEnabled = true,
                shortsLoopEnabled = false,
            ),
        )
        assertEquals(
            EndBehaviorDisplayState.AUTO_NEXT,
            PlaybackEndPolicy.resolveNextToggleState(
                isShort = true,
                autoPlayNextEnabled = false,
                shortsLoopEnabled = true,
            ),
        )
        assertEquals(
            EndBehaviorDisplayState.AUTO_NEXT,
            PlaybackEndPolicy.resolveNextToggleState(
                isShort = true,
                autoPlayNextEnabled = false,
                shortsLoopEnabled = false,
            ),
        )

        // Long videos toggle alternates AUTO_NEXT <-> STOP
        assertEquals(
            EndBehaviorDisplayState.STOP,
            PlaybackEndPolicy.resolveNextToggleState(
                isShort = false,
                autoPlayNextEnabled = true,
                shortsLoopEnabled = true,
            ),
        )
        assertEquals(
            EndBehaviorDisplayState.AUTO_NEXT,
            PlaybackEndPolicy.resolveNextToggleState(
                isShort = false,
                autoPlayNextEnabled = false,
                shortsLoopEnabled = true,
            ),
        )
    }

    @Test
    fun `merges adjacent candidates when current item falls outside top primary window`() {
        val newest1 = UUID.randomUUID()
        val newest2 = UUID.randomUUID()
        val prevOld = UUID.randomUUID()
        val currentOld = UUID.randomUUID()
        val nextOld = UUID.randomUUID()

        val primary = listOf(
            SiblingCandidate(newest1, isShort = true),
            SiblingCandidate(newest2, isShort = true),
        )
        val adjacent = listOf(
            SiblingCandidate(prevOld, isShort = true),
            SiblingCandidate(currentOld, isShort = true),
            SiblingCandidate(nextOld, isShort = true),
            SiblingCandidate(newest1, isShort = true),
        )

        val merged = QueueSiblingSelector.mergeWithAdjacent(currentOld, primary, adjacent)
        val ids = QueueSiblingSelector.selectQueueIds(currentOld, currentIsShort = true, isEpisode = false, merged)
        assertEquals(listOf(prevOld, currentOld, nextOld, newest1, newest2), ids)

        // When current item is already in primary, keep primary ordering untouched
        val untouched = QueueSiblingSelector.mergeWithAdjacent(newest2, primary, adjacent)
        assertEquals(primary, untouched)
    }

    @Test
    fun `selects sibling queue ids for mixed folders, episodes, deduplication, and missing current id`() {
        val s1 = UUID.randomUUID()
        val s2 = UUID.randomUUID()
        val l1 = UUID.randomUUID()
        val l2 = UUID.randomUUID()
        val missing = UUID.randomUUID()
        val mixed = listOf(
            SiblingCandidate(s1, isShort = true),
            SiblingCandidate(l1, isShort = false),
            SiblingCandidate(s2, isShort = true),
            SiblingCandidate(l2, isShort = false),
            SiblingCandidate(s2, isShort = true),
        )

        assertEquals(
            listOf(s1, s2),
            QueueSiblingSelector.selectQueueIds(s1, currentIsShort = true, isEpisode = false, mixed),
        )
        assertEquals(
            listOf(l1, l2),
            QueueSiblingSelector.selectQueueIds(l1, currentIsShort = false, isEpisode = false, mixed),
        )

        // Single short in a long folder falls back to all siblings
        val singleShortFolder = listOf(
            SiblingCandidate(s1, isShort = true),
            SiblingCandidate(l1, isShort = false),
            SiblingCandidate(l2, isShort = false),
        )
        assertEquals(
            listOf(s1, l1, l2),
            QueueSiblingSelector.selectQueueIds(s1, currentIsShort = true, isEpisode = false, singleShortFolder),
        )

        // TV Episode preserves full season order regardless of aspect/duration
        assertEquals(
            listOf(s1, l1, s2, l2),
            QueueSiblingSelector.selectQueueIds(s1, currentIsShort = true, isEpisode = true, mixed),
        )

        // Missing currentItemId safeguard & empty candidate list
        assertEquals(
            listOf(missing, l1, l2),
            QueueSiblingSelector.selectQueueIds(missing, currentIsShort = false, isEpisode = false, mixed),
        )
        assertEquals(
            listOf(missing),
            QueueSiblingSelector.selectQueueIds(missing, currentIsShort = true, isEpisode = false, emptyList()),
        )
    }
}
