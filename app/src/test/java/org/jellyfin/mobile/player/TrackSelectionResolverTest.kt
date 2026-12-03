package org.jellyfin.mobile.player

import androidx.media3.common.C
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@Suppress("MagicNumber")
class TrackSelectionResolverTest {
    @Test
    fun `findEmbeddedTrack picks Vietnamese first when MergingMediaPeriod prefixes 26 audio tracks`() {
        val tracks = buildList {
            add(TrackEntry(C.TRACK_TYPE_VIDEO, "0:1", "video"))
            // 26 audio tracks: "0:2" (vi) through "0:27" (ar)
            for (trackId in 2..27) {
                add(TrackEntry(C.TRACK_TYPE_AUDIO, "0:$trackId", "audio-$trackId"))
            }
            // Data/chapter track in container
            add(TrackEntry(C.TRACK_TYPE_METADATA, "0:28", "metadata"))
            // 26 external SRT subtitles merged after period 0
            for (subIdx in 0..25) {
                add(TrackEntry(C.TRACK_TYPE_TEXT, "${subIdx + 1}:external:$subIdx", "ext-sub-$subIdx"))
            }
        }

        // Index 0 in embedded audio streams must map to "0:2" (Vietnamese), NOT "0:10" (Italian)
        assertEquals("audio-2", TrackSelectionResolver.findEmbeddedTrack(tracks, C.TRACK_TYPE_AUDIO, 0))
        // Index 8 must map to "0:10"
        assertEquals("audio-10", TrackSelectionResolver.findEmbeddedTrack(tracks, C.TRACK_TYPE_AUDIO, 8))
        // Last audio index (25) must map to "0:27"
        assertEquals("audio-27", TrackSelectionResolver.findEmbeddedTrack(tracks, C.TRACK_TYPE_AUDIO, 25))
    }

    @Test
    fun `findEmbeddedTrack restores container order when multiple renderers reorder track groups`() {
        val tracks = listOf(
            TrackEntry(C.TRACK_TYPE_VIDEO, "0:1", "video"),
            TrackEntry(C.TRACK_TYPE_AUDIO, "0:2", "aac-1"),
            TrackEntry(C.TRACK_TYPE_AUDIO, "0:10", "aac-9"),
            TrackEntry(C.TRACK_TYPE_AUDIO, "0:3", "dts-2"),
            TrackEntry(C.TRACK_TYPE_AUDIO, "0:11", "aac-10"),
        )

        assertEquals("aac-1", TrackSelectionResolver.findEmbeddedTrack(tracks, C.TRACK_TYPE_AUDIO, 0))
        assertEquals("dts-2", TrackSelectionResolver.findEmbeddedTrack(tracks, C.TRACK_TYPE_AUDIO, 1))
        assertEquals("aac-9", TrackSelectionResolver.findEmbeddedTrack(tracks, C.TRACK_TYPE_AUDIO, 2))
        assertEquals("aac-10", TrackSelectionResolver.findEmbeddedTrack(tracks, C.TRACK_TYPE_AUDIO, 3))
    }

    @Test
    fun `findEmbeddedTrack handles unmerged numeric IDs and ignores preceding non-audio tracks`() {
        val tracks = listOf(
            TrackEntry(C.TRACK_TYPE_VIDEO, "1", "video"),
            TrackEntry(C.TRACK_TYPE_IMAGE, "2", "cover"),
            TrackEntry(C.TRACK_TYPE_METADATA, "3", "tmcd"),
            TrackEntry(C.TRACK_TYPE_AUDIO, "10", "audio-9"),
            TrackEntry(C.TRACK_TYPE_AUDIO, "4", "audio-1"),
        )

        assertEquals("audio-1", TrackSelectionResolver.findEmbeddedTrack(tracks, C.TRACK_TYPE_AUDIO, 0))
        assertEquals("audio-9", TrackSelectionResolver.findEmbeddedTrack(tracks, C.TRACK_TYPE_AUDIO, 1))
    }

    @Test
    fun `findEmbeddedTrack selects embedded subtitles accurately without matching external subtitles`() {
        val tracks = listOf(
            TrackEntry(C.TRACK_TYPE_VIDEO, "0:1", "video"),
            TrackEntry(C.TRACK_TYPE_AUDIO, "0:2", "audio"),
            TrackEntry(C.TRACK_TYPE_TEXT, "1:external:0", "ext-0"),
            TrackEntry(C.TRACK_TYPE_TEXT, "0:12", "embed-sub-2"),
            TrackEntry(C.TRACK_TYPE_TEXT, "0:3", "embed-sub-1"),
            TrackEntry(C.TRACK_TYPE_TEXT, "2:external:1", "ext-1"),
        )

        assertEquals("embed-sub-1", TrackSelectionResolver.findEmbeddedTrack(tracks, C.TRACK_TYPE_TEXT, 0))
        assertEquals("embed-sub-2", TrackSelectionResolver.findEmbeddedTrack(tracks, C.TRACK_TYPE_TEXT, 1))
        assertNull(TrackSelectionResolver.findEmbeddedTrack(tracks, C.TRACK_TYPE_TEXT, 2))
        assertNull(TrackSelectionResolver.findEmbeddedTrack(tracks, C.TRACK_TYPE_TEXT, -1))
    }

    @Test
    fun `formatIdSortKey and external subtitle detection handle null and empty suffixes cleanly`() {
        assertNull(TrackSelectionResolver.formatIdSortKey(null))
        assertNull(TrackSelectionResolver.formatIdSortKey(""))
        assertNull(TrackSelectionResolver.formatIdSortKey("0:"))

        assertTrue(TrackSelectionResolver.isExternalSubtitleFormatId("external:0"))
        assertTrue(TrackSelectionResolver.isExternalSubtitleFormatId("12:external:3"))
        assertFalse(TrackSelectionResolver.isExternalSubtitleFormatId("0:10"))
        assertFalse(TrackSelectionResolver.isExternalSubtitleFormatId(null))

        val nullIdTracks = listOf(
            TrackEntry(C.TRACK_TYPE_AUDIO, null, "first"),
            TrackEntry(C.TRACK_TYPE_AUDIO, "0:", "second"),
        )
        assertEquals("first", TrackSelectionResolver.findEmbeddedTrack(nullIdTracks, C.TRACK_TYPE_AUDIO, 0))
        assertEquals("second", TrackSelectionResolver.findEmbeddedTrack(nullIdTracks, C.TRACK_TYPE_AUDIO, 1))
    }
}
