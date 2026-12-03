package org.jellyfin.mobile.player

import androidx.media3.common.C
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import org.jellyfin.mobile.player.source.ExternalSubtitleStream
import org.jellyfin.mobile.player.source.JellyfinMediaSource
import org.jellyfin.mobile.player.source.LocalJellyfinMediaSource
import org.jellyfin.mobile.utils.clearSelectionAndDisableRendererByType
import org.jellyfin.mobile.utils.selectTrackByTypeAndGroup
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod

class TrackSelectionHelper(
    private val viewModel: PlayerViewModel,
    private val trackSelector: DefaultTrackSelector,
) {
    private val mediaSourceOrNull: JellyfinMediaSource?
        get() = viewModel.mediaSourceOrNull

    fun selectInitialTracks() {
        val mediaSource = mediaSourceOrNull ?: return

        mediaSource.selectedAudioStream?.let { stream ->
            selectPlayerAudioTrack(mediaSource, stream, initial = true)
        }
        selectSubtitleTrack(mediaSource, mediaSource.selectedSubtitleStream, initial = true)
    }

    /**
     * Select an audio track in the media source and apply changes to the current player, if necessary and possible.
     *
     * @param mediaStreamIndex the [MediaStream.index] that should be selected
     * @return true if the audio track was changed
     */
    suspend fun selectAudioTrack(mediaStreamIndex: Int): Boolean {
        val mediaSource = mediaSourceOrNull ?: return false
        val selectedMediaStream = mediaSource.mediaStreams[mediaStreamIndex]
        require(selectedMediaStream.type == MediaStreamType.AUDIO)

        // For transcoding and external streams, we need to restart playback
        if (mediaSource.playMethod == PlayMethod.TRANSCODE || selectedMediaStream.isExternal) {
            return viewModel.queueManager.selectAudioStreamAndRestartPlayback(selectedMediaStream)
        }

        return selectPlayerAudioTrack(mediaSource, selectedMediaStream, initial = false).also { success ->
            if (success) viewModel.logTracks()
        }
    }

    /**
     * Select the audio track in the player.
     *
     * @param initial whether this is an initial selection and checks for re-selection should be skipped.
     * @see selectPlayerAudioTrack
     */
    @Suppress("ReturnCount")
    private fun selectPlayerAudioTrack(
        mediaSource: JellyfinMediaSource,
        audioStream: MediaStream,
        initial: Boolean,
    ): Boolean {
        if (mediaSource.playMethod == PlayMethod.TRANSCODE) {
            // Transcoding does not require explicit audio selection
            return true
        }

        when {
            // Fast-pass: Skip execution on subsequent calls with the correct selection or if only one track exists
            mediaSource.audioStreams.size == 1 || !initial && audioStream === mediaSource.selectedAudioStream -> return true
            // Apply selection in media source, abort on failure
            !mediaSource.selectAudioStream(audioStream) -> return false
        }

        val player = viewModel.playerOrNull ?: return false
        val audioGroup = findEmbeddedTrackGroup(
            currentTracks = player.currentTracks,
            streams = mediaSource.audioStreams,
            targetStream = audioStream,
            trackType = C.TRACK_TYPE_AUDIO,
        ) ?: return false

        return trackSelector.selectTrackByTypeAndGroup(C.TRACK_TYPE_AUDIO, audioGroup.mediaTrackGroup)
    }

    /**
     * Select a subtitle track in the media source and apply changes to the current player, if necessary.
     *
     * @param mediaStreamIndex the [MediaStream.index] that should be selected, or -1 to disable subtitles
     * @return true if the subtitle was changed
     */
    suspend fun selectSubtitleTrack(mediaStreamIndex: Int): Boolean {
        val mediaSource = viewModel.mediaSourceOrNull ?: return false
        val selectedMediaStream = mediaSource.mediaStreams.getOrNull(mediaStreamIndex)
        require(selectedMediaStream == null || selectedMediaStream.type == MediaStreamType.SUBTITLE)

        // If the selected subtitle stream requires encoding or the current subtitle is baked into the stream,
        // we need to restart playback
        if (
            selectedMediaStream?.deliveryMethod == SubtitleDeliveryMethod.ENCODE ||
            mediaSource.selectedSubtitleStream?.deliveryMethod == SubtitleDeliveryMethod.ENCODE
        ) {
            return viewModel.queueManager.selectSubtitleStreamAndRestartPlayback(selectedMediaStream)
        }

        return selectSubtitleTrack(mediaSource, selectedMediaStream, initial = false).also { success ->
            if (success) viewModel.logTracks()
        }
    }

    /**
     * Select the subtitle track in the player.
     *
     * @param initial whether this is an initial selection and checks for re-selection should be skipped.
     * @see selectSubtitleTrack
     */
    @Suppress("ReturnCount")
    private fun selectSubtitleTrack(
        mediaSource: JellyfinMediaSource,
        subtitleStream: MediaStream?,
        initial: Boolean,
    ): Boolean {
        when {
            // Fast-pass: Skip execution on subsequent calls with the same selection
            !initial && subtitleStream === mediaSource.selectedSubtitleStream -> return true
            // Apply selection in media source, abort on failure
            !mediaSource.selectSubtitleStream(subtitleStream) -> return false
        }

        // Apply selection in player
        if (subtitleStream == null) {
            // If no subtitle is selected, simply clear the selection and disable the subtitle renderer
            trackSelector.clearSelectionAndDisableRendererByType(C.TRACK_TYPE_TEXT)
            return true
        }

        val player = viewModel.playerOrNull ?: return false
        val deliveryMethod = when (mediaSource) {
            is LocalJellyfinMediaSource -> when {
                subtitleStream.isExternal -> SubtitleDeliveryMethod.EXTERNAL
                else -> SubtitleDeliveryMethod.EMBED
            }

            else -> subtitleStream.deliveryMethod
        }
        when (deliveryMethod) {
            SubtitleDeliveryMethod.ENCODE -> {
                // Normally handled in selectSubtitleTrack(int) by restarting playback,
                // initial selection is always considered successful
                return true
            }

            SubtitleDeliveryMethod.EMBED -> {
                val subtitleGroup = findEmbeddedTrackGroup(
                    currentTracks = player.currentTracks,
                    streams = mediaSource.subtitleStreams,
                    targetStream = subtitleStream,
                    trackType = C.TRACK_TYPE_TEXT,
                ) ?: return false

                return trackSelector.selectTrackByTypeAndGroup(C.TRACK_TYPE_TEXT, subtitleGroup.mediaTrackGroup)
            }

            SubtitleDeliveryMethod.EXTERNAL -> {
                // For external subtitles, we can simply match the ID that we set when creating the player media source.
                for (group in player.currentTracks.groups) {
                    val formatId = group.getTrackFormat(0).id ?: continue
                    val originalFormatPrefixIndex = formatId.indexOf(ExternalSubtitleStream.ID_PREFIX)
                    if (originalFormatPrefixIndex < 0) continue
                    val originalFormatId = formatId.substring(originalFormatPrefixIndex)
                    if (originalFormatId == "${ExternalSubtitleStream.ID_PREFIX}${subtitleStream.index}") {
                        return trackSelector.selectTrackByTypeAndGroup(C.TRACK_TYPE_TEXT, group.mediaTrackGroup)
                    }
                }
                return false
            }

            else -> return false
        }
    }

    /**
     * Toggle subtitles, selecting the first by [MediaStream.index] if there are multiple.
     *
     * @return true if subtitles are enabled now, false if not
     */
    suspend fun toggleSubtitles(): Boolean {
        val mediaSource = mediaSourceOrNull ?: return false
        val newSubtitleIndex = when (mediaSource.selectedSubtitleStream) {
            null -> mediaSource.subtitleStreams.firstOrNull()?.index ?: -1
            else -> -1
        }
        selectSubtitleTrack(newSubtitleIndex)
        // Media source may have changed by now
        return mediaSourceOrNull?.selectedSubtitleStream != null
    }

    private fun findEmbeddedTrackGroup(
        currentTracks: Tracks,
        streams: List<MediaStream>,
        targetStream: MediaStream,
        trackType: Int,
    ): Tracks.Group? {
        val embeddedIndex = streams
            .filterNot { it.isExternal }
            .indexOfFirst { it === targetStream }
        return TrackSelectionResolver.findEmbeddedTrack(
            tracks = currentTracks.toTrackEntries(),
            trackType = trackType,
            embeddedTypeIndex = embeddedIndex,
        )
    }

    private fun Tracks.toTrackEntries(): List<TrackEntry<Tracks.Group>> = groups.map { group ->
        val formatId = group.mediaTrackGroup.takeIf { it.length > 0 }?.getFormat(0)?.id
        TrackEntry(
            trackType = group.type,
            formatId = formatId,
            payload = group,
        )
    }
}

internal data class TrackEntry<T>(
    val trackType: Int,
    val formatId: String?,
    val payload: T,
)

internal object TrackSelectionResolver {
    private const val SORT_DIGIT_WIDTH = 10
    private val DIGITS_REGEX = Regex("\\d+")
    private val MERGING_PERIOD_PREFIX_REGEX = Regex("^(\\d+:)+")
    private val EXTERNAL_SUBTITLE_ID_REGEX =
        Regex("^(?:\\d+:)*${Regex.escape(ExternalSubtitleStream.ID_PREFIX)}\\d+$")

    fun isExternalSubtitleFormatId(formatId: String?): Boolean =
        formatId != null && EXTERNAL_SUBTITLE_ID_REGEX.matches(formatId)

    /**
     * Builds a natural-sort key for track format IDs so numeric IDs sort numerically
     * even when Media3 MergingMediaPeriod prepends "<periodIndex>:" (e.g. "0:1".."0:10").
     */
    fun formatIdSortKey(formatId: String?): String? {
        val raw = formatId?.takeIf { it.isNotBlank() } ?: return null
        val stripped = raw.replace(MERGING_PERIOD_PREFIX_REGEX, "")
        if (stripped.isEmpty()) return null
        return raw.replace(DIGITS_REGEX) { match ->
            match.value.padStart(SORT_DIGIT_WIDTH, '0')
        }
    }

    fun <T> findEmbeddedTrack(
        tracks: List<TrackEntry<T>>,
        trackType: Int,
        embeddedTypeIndex: Int,
    ): T? {
        if (embeddedTypeIndex < 0) return null
        return tracks
            .asSequence()
            .filter { it.trackType == trackType && !isExternalSubtitleFormatId(it.formatId) }
            .sortedWith(compareBy(nullsLast()) { formatIdSortKey(it.formatId) })
            .elementAtOrNull(embeddedTypeIndex)
            ?.payload
    }
}
