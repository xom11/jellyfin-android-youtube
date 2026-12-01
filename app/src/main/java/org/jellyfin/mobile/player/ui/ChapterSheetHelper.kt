package org.jellyfin.mobile.player.ui

import android.annotation.SuppressLint
import android.graphics.Typeface
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil3.ImageLoader
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.toBitmap
import org.jellyfin.mobile.R
import org.jellyfin.mobile.databinding.ExoPlayerControlViewBinding
import org.jellyfin.mobile.databinding.FragmentPlayerBinding
import org.jellyfin.mobile.databinding.ItemChapterRowBinding
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.UUID

class ChapterSheetHelper(
    private val fragment: PlayerFragment,
    playerBinding: FragmentPlayerBinding,
    playerControlsBinding: ExoPlayerControlViewBinding,
) : KoinComponent {

    private val api: ApiClient by inject()
    private val imageLoader: ImageLoader by inject()
    private val context = playerBinding.root.context

    private val currentChapterButton: View = playerControlsBinding.currentChapterButton
    private val currentChapterTitle = playerControlsBinding.currentChapterTitle
    private val sheetOverlay: View = playerBinding.chaptersSheetOverlay
    private val sheetPanel: View = playerBinding.chaptersSheetPanel
    private val sheetTitle = playerBinding.chaptersSheetTitle
    private val closeButton: View = playerBinding.chaptersCloseButton
    private val recyclerView: RecyclerView = playerBinding.chaptersRecyclerView

    private val layoutManager = LinearLayoutManager(context)
    private val adapter = ChapterAdapter { segment ->
        fragment.onSeekToChapter(segment.startMs)
        updatePosition(segment.startMs)
        hide()
    }

    private var itemId: UUID? = null
    private var segments: List<ChapterSegment> = emptyList()
    private var activeIndex = -1

    val isSheetVisible: Boolean
        get() = sheetOverlay.isVisible

    init {
        recyclerView.layoutManager = layoutManager
        recyclerView.adapter = adapter

        currentChapterButton.setOnClickListener {
            show()
        }
        sheetOverlay.setOnClickListener {
            hide()
        }
        sheetPanel.setOnClickListener {
            // Consume clicks inside the drawer panel so scrim dismissal only runs outside.
        }
        closeButton.setOnClickListener {
            hide()
        }
    }

    fun setChapters(itemId: UUID?, chapters: List<ChapterSegment>) {
        this.itemId = itemId
        this.segments = chapters
        this.activeIndex = if (chapters.isNotEmpty()) 0 else -1
        adapter.submit(itemId, chapters, activeIndex)

        val visible = chapters.size >= 2
        currentChapterButton.isVisible = visible
        if (visible) {
            sheetTitle.text = context.getString(R.string.chapters_title, chapters.size)
            updateTitleForIndex(activeIndex)
        } else {
            hide()
        }
    }

    fun updatePosition(positionMs: Long) {
        if (segments.size < 2) return
        val nextIdx = ChapterTimelineGeometry.findChapterIndex(segments, positionMs)
        if (nextIdx == activeIndex) return
        val prevIdx = activeIndex
        activeIndex = nextIdx
        updateTitleForIndex(nextIdx)
        adapter.updateActiveIndex(prevIdx, nextIdx)
    }

    fun show() {
        if (segments.size < 2) return
        sheetOverlay.isVisible = true
        fragment.suppressControllerAutoHide(true)
        if (activeIndex in segments.indices) {
            recyclerView.post {
                layoutManager.scrollToPositionWithOffset(activeIndex, SCROLL_TOP_OFFSET_PX)
            }
        }
    }

    fun hide() {
        if (!sheetOverlay.isVisible) return
        sheetOverlay.isVisible = false
        fragment.suppressControllerAutoHide(false)
    }

    private fun updateTitleForIndex(index: Int) {
        val seg = segments.getOrNull(index) ?: return
        val displayName = seg.name.ifEmpty {
            ChapterTimelineGeometry.formatChapterTime(seg.startMs)
        }
        currentChapterTitle.text = displayName
    }

    private fun buildChapterThumbUrl(resolvedItemId: UUID, seg: ChapterSegment): String? {
        val baseUrl = api.baseUrl?.trimEnd('/') ?: return null
        val tag = seg.imageTag ?: return null
        if (seg.index < 0 || tag.isEmpty()) return null
        val encodedTag = Uri.encode(tag)
        val thumbHeightPx = (THUMB_HEIGHT_DP * context.resources.displayMetrics.density).toInt()
        return "$baseUrl/Items/$resolvedItemId/Images/Chapter/${seg.index}?tag=$encodedTag&maxHeight=$thumbHeightPx"
    }

    private fun authHeaders(): NetworkHeaders = NetworkHeaders.Builder()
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

    private inner class ChapterAdapter(
        private val onClick: (ChapterSegment) -> Unit,
    ) : RecyclerView.Adapter<ChapterViewHolder>() {

        private var rowItemId: UUID? = null
        private var rows: List<ChapterSegment> = emptyList()
        private var currentActive = -1

        @SuppressLint("NotifyDataSetChanged")
        fun submit(newItemId: UUID?, newRows: List<ChapterSegment>, active: Int) {
            rowItemId = newItemId
            rows = newRows
            currentActive = active
            notifyDataSetChanged()
        }

        fun updateActiveIndex(oldIdx: Int, newIdx: Int) {
            currentActive = newIdx
            if (oldIdx in rows.indices) notifyItemChanged(oldIdx)
            if (newIdx in rows.indices) notifyItemChanged(newIdx)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChapterViewHolder {
            val binding = ItemChapterRowBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            binding.chapterRowThumbContainer.clipToOutline = true
            return ChapterViewHolder(binding)
        }

        override fun getItemCount(): Int = rows.size

        override fun onBindViewHolder(holder: ChapterViewHolder, position: Int) {
            val seg = rows[position]
            val isActive = position == currentActive
            holder.bind(rowItemId, seg, position, isActive, onClick)
        }
    }

    private inner class ChapterViewHolder(
        private val binding: ItemChapterRowBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        private var pendingImage: Disposable? = null

        fun bind(
            resolvedItemId: UUID?,
            seg: ChapterSegment,
            position: Int,
            isActive: Boolean,
            onClick: (ChapterSegment) -> Unit,
        ) {
            pendingImage?.dispose()
            pendingImage = null

            val label = seg.name.ifEmpty {
                context.getString(R.string.chapter_number_fallback, position + 1)
            }
            binding.chapterRowTitle.text = label
            binding.chapterRowTitle.setTypeface(null, if (isActive) Typeface.BOLD else Typeface.NORMAL)
            binding.chapterRowTime.text = ChapterTimelineGeometry.formatChapterTime(seg.startMs)
            binding.chapterActiveIndicator.visibility = if (isActive) View.VISIBLE else View.INVISIBLE
            binding.root.setBackgroundResource(
                if (isActive) R.drawable.chapter_row_active_background else R.drawable.chapter_row_idle_background,
            )

            binding.chapterRowNumber.text = context.getString(R.string.chapter_number_fallback, position + 1)
            binding.chapterRowNumber.isVisible = true
            binding.chapterRowThumbnail.setImageDrawable(null)

            val url = resolvedItemId?.let { buildChapterThumbUrl(it, seg) }
            if (url != null) {
                val request = ImageRequest.Builder(context)
                    .data(url)
                    .httpHeaders(authHeaders())
                    .target(
                        onSuccess = { image ->
                            binding.chapterRowNumber.isVisible = false
                            binding.chapterRowThumbnail.setImageBitmap(image.toBitmap())
                        },
                    )
                    .build()
                pendingImage = imageLoader.enqueue(request)
            }

            binding.root.setOnClickListener {
                onClick(seg)
            }
        }
    }

    companion object {
        private const val THUMB_HEIGHT_DP = 54
        private const val SCROLL_TOP_OFFSET_PX = 48
    }
}
