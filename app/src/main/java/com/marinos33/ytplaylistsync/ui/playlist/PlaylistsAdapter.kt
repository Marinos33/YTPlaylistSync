package com.marinos33.ytplaylistsync.ui.playlist

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.graphics.drawable.toBitmapOrNull
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.marinos33.ytplaylistsync.R
import com.marinos33.ytplaylistsync.databinding.PlaylistItemBinding
import com.marinos33.ytplaylistsync.persistence.entities.PlaylistEntity
import com.marinos33.ytplaylistsync.services.youtubedl.DownloadState
import com.squareup.picasso.Callback
import com.squareup.picasso.Picasso
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle

class PlaylistsAdapter(private val actions: Actions) :
    ListAdapter<PlaylistRow, PlaylistsAdapter.SleeveHolder>(RowDiff) {

    interface Actions {
        fun sync(playlist: PlaylistEntity)
        fun stop(playlist: PlaylistEntity)
        fun showMenu(playlist: PlaylistEntity, anchor: View)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        SleeveHolder(PlaylistItemBinding.inflate(LayoutInflater.from(parent.context), parent, false), actions)

    override fun onBindViewHolder(holder: SleeveHolder, position: Int) = holder.bind(getItem(position))

    override fun onBindViewHolder(holder: SleeveHolder, position: Int, payloads: List<Any>) {
        // progress comes several times a second, the cover must not be loaded again each time
        if (payloads.isEmpty()) holder.bind(getItem(position)) else holder.bindState(getItem(position), animate = true)
    }

    fun playlistAt(position: Int): PlaylistEntity? = currentList.getOrNull(position)?.playlist

    class SleeveHolder(
        private val binding: PlaylistItemBinding,
        private val actions: Actions
    ) : RecyclerView.ViewHolder(binding.root) {
        private val context = binding.root.context
        private val sleeve = SleeveDrawable(
            cornerRadius = 4 * context.resources.displayMetrics.density,
            coverWidth = context.resources.getDimensionPixelSize(R.dimen.sleeve_cover)
        )
        private var coverUrl: String? = null

        init {
            binding.root.background = sleeve
            binding.root.clipToOutline = true
        }

        fun bind(row: PlaylistRow) {
            val playlist = row.playlist
            binding.name.text = playlist.name
            binding.author.text = playlist.author
            binding.root.setOnClickListener { actions.showMenu(playlist, binding.name) }
            bindCover(playlist)
            bindState(row, animate = false)
        }

        private fun bindCover(playlist: PlaylistEntity) {
            val url = playlist.thumbnail?.ifBlank { null }
            coverUrl = url
            paint(CoverColors.cached(url) ?: CoverColors.fromName(playlist.name))

            val cover = binding.cover
            Picasso.get().cancelRequest(cover)
            cover.scaleType = ImageView.ScaleType.CENTER
            cover.setImageResource(R.drawable.ic_baseline_music_note_24)
            if (url == null) return
            Picasso.get().load(url).transform(WithoutBars).noPlaceholder()
                .into(cover, object : Callback.EmptyCallback() {
                    override fun onSuccess() {
                        cover.scaleType = ImageView.ScaleType.CENTER_CROP
                        if (CoverColors.cached(url) != null) return
                        val bitmap = cover.drawable.toBitmapOrNull() ?: return
                        // the row may show another playlist by then
                        CoverColors.read(url, bitmap) { if (coverUrl == url) paint(it) }
                    }
                })
        }

        private fun paint(tint: CoverColors.Tint) =
            sleeve.setColors(CoverColors.base(context, tint), CoverColors.fill(context, tint))

        fun bindState(row: PlaylistRow, animate: Boolean) {
            val (playlist, state) = row
            val active = state?.isActive == true

            sleeve.setProgress((state as? DownloadState.Running)?.fraction ?: 0f, animate)
            binding.status.text = status(playlist, state)
            val hasIssue = state is DownloadState.Failed
            binding.status.setTextColor(
                MaterialColors.getColor(binding.status, if (hasIssue) androidx.appcompat.R.attr.colorError else com.google.android.material.R.attr.colorOnSurface)
            )

            (binding.syncButton as MaterialButton)
                .setIconResource(if (active) R.drawable.ic_stop_24 else R.drawable.ic_sync_24)
            binding.syncButton.contentDescription =
                context.getString(if (active) R.string.stop_named else R.string.sync_named, playlist.name)
            binding.syncButton.setOnClickListener {
                if (active) actions.stop(playlist) else actions.sync(playlist)
            }
        }

        private fun status(playlist: PlaylistEntity, state: DownloadState?): String = when (state) {
            is DownloadState.Waiting -> context.getString(R.string.status_waiting)
            is DownloadState.Running -> when {
                state.total > 0 -> context.getString(R.string.status_track, state.item, state.total)
                state.percent > 0 -> context.getString(R.string.status_percent, state.percent)
                else -> context.getString(R.string.status_starting)
            }
            is DownloadState.Partial ->
                context.resources.getQuantityString(R.plurals.status_partial, state.failedItems, state.failedItems)
            is DownloadState.Failed -> context.getString(R.string.status_failed, state.reason)
            null -> lastSync(playlist)
        }

        private fun lastSync(playlist: PlaylistEntity): String = try {
            context.getString(R.string.synced_on, dateFormatter.format(LocalDateTime.parse(playlist.lastUpdated)))
        } catch (e: DateTimeParseException) {
            context.getString(R.string.never_synced)
        }

        private companion object {
            val dateFormatter: DateTimeFormatter =
                DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
        }
    }

    private object RowDiff : DiffUtil.ItemCallback<PlaylistRow>() {
        override fun areItemsTheSame(old: PlaylistRow, new: PlaylistRow) = old.playlist.id == new.playlist.id

        override fun areContentsTheSame(old: PlaylistRow, new: PlaylistRow) = old == new

        override fun getChangePayload(old: PlaylistRow, new: PlaylistRow): Any? =
            if (old.playlist.copy(lastUpdated = "") == new.playlist.copy(lastUpdated = "")) Unit else null
    }
}
