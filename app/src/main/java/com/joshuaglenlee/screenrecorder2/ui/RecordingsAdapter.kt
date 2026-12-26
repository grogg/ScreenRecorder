package com.joshuaglenlee.screenrecorder2.ui

import android.graphics.Bitmap
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.joshuaglenlee.screenrecorder2.R
import com.joshuaglenlee.screenrecorder2.databinding.ItemRecordingBinding
import com.joshuaglenlee.screenrecorder2.model.FormatUtils
import com.joshuaglenlee.screenrecorder2.model.RecordedVideo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class RecordingsAdapter(
    private val scope: CoroutineScope,
    private val loadThumbnail: suspend (RecordedVideo) -> Bitmap?,
    private val onPlay: (RecordedVideo) -> Unit,
    private val onShare: (RecordedVideo) -> Unit,
    private val onDelete: (RecordedVideo) -> Unit,
) : ListAdapter<RecordedVideo, RecordingsAdapter.RecordingViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecordingViewHolder {
        val binding = ItemRecordingBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return RecordingViewHolder(binding)
    }

    override fun onBindViewHolder(holder: RecordingViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    override fun onViewRecycled(holder: RecordingViewHolder) {
        holder.cancelThumbnailJob()
        super.onViewRecycled(holder)
    }

    inner class RecordingViewHolder(
        private val binding: ItemRecordingBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        private var thumbnailJob: Job? = null
        private var boundUriKey: String? = null

        fun bind(video: RecordedVideo) {
            val context = binding.root.context
            binding.videoTitleText.text = video.displayName.removeSuffix(".mp4")
            binding.durationBadge.text = FormatUtils.formatDurationMs(video.durationMs)

            val metaParts = buildList {
                if (video.width > 0 && video.height > 0) {
                    add("${video.width}×${video.height}")
                }
                add(FormatUtils.formatFileSize(video.sizeBytes))
            }.joinToString(" · ")
            binding.videoMetaText.text = metaParts

            binding.videoDateText.text = DateUtils.getRelativeTimeSpanString(
                video.dateAddedEpochSec * 1000L,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS,
            ).toString()

            binding.playButton.contentDescription = context.getString(R.string.cd_play_recording, video.displayName)
            binding.shareButton.contentDescription = context.getString(R.string.cd_share_recording, video.displayName)
            binding.deleteButton.contentDescription = context.getString(R.string.cd_delete_recording, video.displayName)
            binding.thumbnailImage.contentDescription = context.getString(R.string.cd_thumbnail, video.displayName)

            binding.recordingCard.setOnClickListener { onPlay(video) }
            binding.playButton.setOnClickListener { onPlay(video) }
            binding.shareButton.setOnClickListener { onShare(video) }
            binding.deleteButton.setOnClickListener { onDelete(video) }

            val uriKey = video.uri.toString()
            if (boundUriKey != uriKey) {
                cancelThumbnailJob()
                boundUriKey = uriKey
                binding.thumbnailImage.setImageDrawable(null)
                binding.thumbnailImage.visibility = View.GONE
                binding.thumbnailPlaceholder.visibility = View.VISIBLE

                thumbnailJob = scope.launch {
                    val bitmap = loadThumbnail(video)
                    if (boundUriKey == uriKey && bitmap != null) {
                        binding.thumbnailImage.setImageBitmap(bitmap)
                        binding.thumbnailImage.visibility = View.VISIBLE
                        binding.thumbnailPlaceholder.visibility = View.GONE
                    }
                }
            }
        }

        fun cancelThumbnailJob() {
            thumbnailJob?.cancel()
            thumbnailJob = null
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<RecordedVideo>() {
        override fun areItemsTheSame(oldItem: RecordedVideo, newItem: RecordedVideo): Boolean =
            oldItem.uri == newItem.uri

        override fun areContentsTheSame(oldItem: RecordedVideo, newItem: RecordedVideo): Boolean =
            oldItem == newItem
    }
}
