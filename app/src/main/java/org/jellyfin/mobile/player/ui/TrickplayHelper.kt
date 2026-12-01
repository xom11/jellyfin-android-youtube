package org.jellyfin.mobile.player.ui

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import coil3.ImageLoader
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.request.maxBitmapSize
import coil3.request.transformations
import coil3.size.Dimension
import coil3.size.Size
import coil3.toBitmap
import org.jellyfin.mobile.R
import org.jellyfin.mobile.player.source.JellyfinMediaSource
import org.jellyfin.mobile.utils.Constants
import org.jellyfin.mobile.utils.coil.SubsetTransformation
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.trickplayApi
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.model.api.TrickplayInfo
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

class TrickplayHelper(
    private val thumbnailContainer: View,
    private val thumbnailView: AppCompatImageView,
    private val seekBarContainer: View,
    private val chapterNameView: AppCompatTextView,
    private val timeView: AppCompatTextView,
) : KoinComponent {
    private val api: ApiClient by inject()
    private val imageLoader: ImageLoader by inject()
    private val context = thumbnailView.context
    private val handler = Handler(Looper.getMainLooper())
    private val thumbnailDisplayHeight = context.resources.getDimensionPixelSize(R.dimen.trickplay_thumbnail_height)
    private var thumbnailDisplayWidth = 0

    private var trickPlayInfo: TrickplayInfo? = null
    private var itemId: UUID? = null
    private var mediaSourceId: UUID? = null
    private var durationMs: Long = 0L
    private var currentRequest: Disposable? = null
    private var pendingRequest: Runnable? = null
    private var pendingTile = -1
    private var lastDispatchedTile = -1
    private var lastDispatchedChapterIndex = -1
    private var isScrubbing = false
    private var nextDispatchAt = 0L
    private var segments: List<ChapterSegment> = emptyList()

    fun onMediaSourceChanged(source: JellyfinMediaSource?) {
        trickPlayInfo = null
        itemId = null
        mediaSourceId = null
        durationMs = 0L
        pendingTile = -1
        lastDispatchedTile = -1
        lastDispatchedChapterIndex = -1
        pendingRequest?.let { handler.removeCallbacks(it) }
        pendingRequest = null
        currentRequest?.dispose()
        currentRequest = null
        segments = emptyList()
        thumbnailContainer.visibility = View.GONE

        val item = source?.item ?: return
        val resolvedSourceId = source.id
        val resolvedTrickPlayInfo = item.trickplay?.get(resolvedSourceId)?.values?.firstOrNull()
        val resolvedDurationMs = source.runTime.inWholeMilliseconds.takeIf { it > 0L }
            ?: item.runTimeTicks?.div(Constants.TICKS_PER_MILLISECOND)
            ?: 0L
        if (resolvedDurationMs <= 0L) return

        itemId = item.id
        mediaSourceId = resolvedSourceId.toUUIDOrNull()
        durationMs = resolvedDurationMs
        segments = ChapterTimelineGeometry.normalizeChapters(item.chapters, resolvedDurationMs)
        trickPlayInfo = resolvedTrickPlayInfo

        thumbnailDisplayWidth = if (resolvedTrickPlayInfo != null && resolvedTrickPlayInfo.height > 0) {
            (thumbnailDisplayHeight * resolvedTrickPlayInfo.width.toFloat() / resolvedTrickPlayInfo.height).roundToInt()
        } else {
            (thumbnailDisplayHeight * ASPECT_RATIO_16_9).roundToInt()
        }
        thumbnailView.updateLayoutParams<ViewGroup.LayoutParams> { width = thumbnailDisplayWidth }
    }

    fun onScrubMove(position: Long) {
        isScrubbing = true
        val resolvedItemId = itemId ?: return
        if (durationMs <= 0L) return

        val clampedPos = position.coerceIn(0L, durationMs)
        val activeIdx = ChapterTimelineGeometry.findChapterIndex(segments, clampedPos)
        val activeSegment = segments.getOrNull(activeIdx)
        val chapterName = activeSegment?.name.orEmpty()
        chapterNameView.isVisible = chapterName.isNotEmpty()
        if (chapterName.isNotEmpty()) chapterNameView.text = chapterName
        timeView.text = formatPositionAsElapsedTime(clampedPos)

        val resolvedTrickPlayInfo = trickPlayInfo
        val resolvedMediaSourceId = mediaSourceId
        if (resolvedTrickPlayInfo != null && resolvedMediaSourceId != null) {
            thumbnailView.isVisible = true
            handleTrickplayScrub(resolvedItemId, resolvedMediaSourceId, resolvedTrickPlayInfo, clampedPos)
        } else {
            handleChapterFallbackScrub(resolvedItemId, activeSegment)
        }

        positionBubble(clampedPos)
        thumbnailContainer.post {
            if (isScrubbing) positionBubble(clampedPos)
        }
    }

    private fun handleTrickplayScrub(
        resolvedItemId: UUID,
        resolvedMediaSourceId: UUID,
        info: TrickplayInfo,
        position: Long,
    ) {
        val currentTile = position.floorDiv(info.interval).toInt()
        if (currentTile == pendingTile || currentTile == lastDispatchedTile) return

        val tileSize = info.tileWidth * info.tileHeight
        val tileOffset = currentTile % tileSize
        val tileIndex = currentTile / tileSize
        val tileOffsetX = tileOffset % info.tileWidth
        val tileOffsetY = tileOffset / info.tileWidth
        val offsetX = tileOffsetX * info.width
        val offsetY = tileOffsetY * info.height

        pendingRequest?.let { handler.removeCallbacks(it) }
        pendingTile = currentTile

        val url = api.trickplayApi.getTrickplayTileImageUrl(
            itemId = resolvedItemId,
            width = info.width,
            index = tileIndex,
            mediaSourceId = resolvedMediaSourceId,
        )

        val runnable = Runnable {
            dispatchTrickplayRequest(url, offsetX, offsetY, info.width, info.height, currentTile)
        }
        pendingRequest = runnable
        handler.postAtTime(runnable, maxOf(SystemClock.uptimeMillis(), nextDispatchAt))
    }

    private fun handleChapterFallbackScrub(resolvedItemId: UUID, segment: ChapterSegment?) {
        val baseUrl = api.baseUrl?.trimEnd('/')
        val tag = segment?.imageTag
        if (segment == null || segment.index < 0 || tag.isNullOrEmpty() || baseUrl == null) {
            currentRequest?.dispose()
            currentRequest = null
            lastDispatchedChapterIndex = -1
            thumbnailView.setImageDrawable(null)
            thumbnailView.isVisible = false
            thumbnailContainer.visibility = View.VISIBLE
            return
        }

        if (segment.index == lastDispatchedChapterIndex) {
            thumbnailContainer.visibility = View.VISIBLE
            return
        }
        lastDispatchedChapterIndex = segment.index
        val encodedTag = Uri.encode(tag)
        val url = "$baseUrl/Items/$resolvedItemId/Images/Chapter/${segment.index}" +
            "?tag=$encodedTag&maxHeight=$thumbnailDisplayHeight"

        currentRequest?.dispose()
        currentRequest = imageLoader.enqueue(
            ImageRequest.Builder(context)
                .data(url)
                .httpHeaders(buildAuthHeaders())
                .target(
                    onSuccess = { image ->
                        if (isScrubbing) {
                            thumbnailView.setImageBitmap(image.toBitmap())
                            thumbnailView.isVisible = true
                            thumbnailContainer.visibility = View.VISIBLE
                        }
                    },
                    onError = {
                        if (isScrubbing) {
                            thumbnailView.isVisible = false
                            thumbnailContainer.visibility = View.VISIBLE
                        }
                    },
                )
                .build(),
        )
        thumbnailContainer.visibility = View.VISIBLE
    }

    private fun dispatchTrickplayRequest(
        url: String,
        offsetX: Int,
        offsetY: Int,
        tileWidth: Int,
        tileHeight: Int,
        tile: Int,
    ) {
        lastDispatchedTile = tile
        pendingTile = -1
        pendingRequest = null
        nextDispatchAt = SystemClock.uptimeMillis() + Constants.TRICKPLAY_TILE_REFRESH_WINDOW_MS

        currentRequest?.dispose()
        currentRequest = imageLoader.enqueue(
            ImageRequest.Builder(context)
                .data(url)
                .size(Size.ORIGINAL)
                .maxBitmapSize(Size(Dimension.Undefined, Dimension.Undefined))
                .httpHeaders(buildAuthHeaders())
                .transformations(SubsetTransformation(offsetX, offsetY, tileWidth, tileHeight))
                .target(
                    onSuccess = { image ->
                        if (isScrubbing) {
                            thumbnailView.setImageBitmap(image.toBitmap())
                            thumbnailView.isVisible = true
                            thumbnailContainer.visibility = View.VISIBLE
                        }
                    },
                )
                .build(),
        )
    }

    private fun positionBubble(position: Long) {
        if (durationMs <= 0L) return
        val bubbleWidth = when {
            thumbnailContainer.width > 0 -> thumbnailContainer.width
            thumbnailView.isVisible -> thumbnailDisplayWidth
            else -> FALLBACK_PILL_WIDTH_PX
        }
        val fraction = position.toFloat() / durationMs.toFloat()
        val scrubberX = seekBarContainer.x + fraction * seekBarContainer.width
        val clampMin = seekBarContainer.x
        val clampMax = (seekBarContainer.x + seekBarContainer.width - bubbleWidth).coerceAtLeast(clampMin)
        thumbnailContainer.x = (scrubberX - bubbleWidth / 2f).coerceIn(clampMin, clampMax)
    }

    private fun buildAuthHeaders(): NetworkHeaders = NetworkHeaders.Builder()
        .set(
            "Authorization",
            AuthorizationHeaderBuilder.buildHeader(
                clientName = api.clientInfo.name,
                clientVersion = api.clientInfo.version,
                deviceId = api.deviceInfo.id,
                deviceName = api.deviceInfo.name,
                accessToken = api.accessToken,
            ),
        )
        .build()

    fun onScrubStop() {
        isScrubbing = false
        pendingRequest?.let { handler.removeCallbacks(it) }
        pendingRequest = null
        pendingTile = -1
        lastDispatchedTile = -1
        lastDispatchedChapterIndex = -1
        nextDispatchAt = 0L
        currentRequest?.dispose()
        currentRequest = null
        thumbnailContainer.visibility = View.GONE
    }

    private fun formatPositionAsElapsedTime(positionMs: Long): String {
        val roundToNearestThresholdMs = ROUND_TO_NEAREST_THRESHOLD_MS
        return DateUtils.formatElapsedTime((positionMs + roundToNearestThresholdMs).milliseconds.inWholeSeconds)
    }

    companion object {
        private const val ASPECT_RATIO_16_9 = 16f / 9f
        private const val FALLBACK_PILL_WIDTH_PX = 160
        private const val ROUND_TO_NEAREST_THRESHOLD_MS = 500L
    }
}
