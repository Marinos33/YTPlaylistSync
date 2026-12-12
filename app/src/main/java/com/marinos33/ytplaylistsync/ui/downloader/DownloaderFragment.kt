package com.marinos33.ytplaylistsync.ui.downloader

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.drawable.toBitmapOrNull
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.marinos33.ytplaylistsync.MainActivity
import com.marinos33.ytplaylistsync.R
import com.marinos33.ytplaylistsync.common.collectIn
import com.marinos33.ytplaylistsync.databinding.FragmentDownloaderBinding
import com.marinos33.ytplaylistsync.services.youtubedl.DownloadState
import com.marinos33.ytplaylistsync.services.youtubedl.FileFormat
import com.marinos33.ytplaylistsync.services.youtubedl.MediaInfo
import com.marinos33.ytplaylistsync.ui.playlist.CoverColors
import com.marinos33.ytplaylistsync.ui.playlist.SleeveDrawable
import com.squareup.picasso.Callback
import com.squareup.picasso.Picasso
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.filterNotNull
import kotlin.math.roundToInt

@AndroidEntryPoint
class DownloaderFragment : Fragment() {

    private val viewModel: DownloaderViewModel by activityViewModels()

    private var _binding: FragmentDownloaderBinding? = null
    private val binding get() = _binding!!

    private val mainActivity get() = requireActivity() as MainActivity

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentDownloaderBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.preview.root.clipToOutline = true
        binding.url.doAfterTextChanged {
            binding.urlLayout.error = null
            viewModel.setUrl(it.toString())
        }
        binding.formats.setOnCheckedStateChangeListener { _, _ -> showCommandField() }

        viewModel.info.collectIn(viewLifecycleOwner, ::showInfo)
        viewModel.download.collectIn(viewLifecycleOwner, ::showDownload)
        viewModel.sharedLink.filterNotNull().collectIn(viewLifecycleOwner) {
            viewModel.sharedLink.value = null
            binding.url.setText(it)
        }
    }

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        showCommandField()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        Picasso.get().cancelRequest(binding.preview.thumbnail)
        _binding = null
    }

    private fun showCommandField() {
        binding.commandLayout.isVisible = selectedFormat() == FileFormat.CUSTOM
    }

    private fun selectedFormat() = when (binding.formats.checkedChipId) {
        R.id.format_mp4 -> FileFormat.MP4
        R.id.format_custom -> FileFormat.CUSTOM
        else -> FileFormat.MP3
    }

    private fun showInfo(info: LinkInfo) {
        binding.loadingInfo.isVisible = info is LinkInfo.Loading
        binding.preview.root.isVisible = info is LinkInfo.Found
        if (info is LinkInfo.Found) showMedia(info.media)
        if (info is LinkInfo.Unreadable) binding.urlLayout.error = getString(R.string.link_unreadable)
    }

    private fun showMedia(media: MediaInfo) {
        binding.preview.videoTitle.text = media.title
        binding.preview.videoAuthor.text = media.uploader

        val sleeve = SleeveDrawable(4 * resources.displayMetrics.density)
        fun paint(tint: CoverColors.Tint) {
            val color = CoverColors.base(binding.root.context, tint)
            sleeve.setColors(color, color)
        }
        binding.preview.root.background = sleeve
        paint(CoverColors.cached(media.thumbnail) ?: CoverColors.fromName(media.title))

        val thumbnail = binding.preview.thumbnail
        thumbnail.setImageDrawable(null)
        val url = media.thumbnail ?: return
        Picasso.get().load(url).fit().centerCrop().into(thumbnail, object : Callback.EmptyCallback() {
            override fun onSuccess() {
                val bitmap = thumbnail.drawable.toBitmapOrNull() ?: return
                CoverColors.read(url, bitmap) { if (_binding != null) paint(it) }
            }
        })
    }

    private fun showDownload(state: DownloadState?) {
        val active = state != null
        binding.downloadButton.setText(if (active) R.string.stop else R.string.download)
        binding.downloadButton.setOnClickListener { if (active) viewModel.stop() else startDownload() }

        val progress = (state as? DownloadState.Running)?.let { (it.fraction * 100).roundToInt() } ?: 0
        binding.fileStatus.isVisible = active
        binding.fileStatus.text = when {
            state is DownloadState.Waiting -> getString(R.string.status_waiting)
            progress > 0 -> getString(R.string.status_percent, progress)
            else -> getString(R.string.status_starting)
        }
        showProgress(active, progress)
    }

    private fun showProgress(visible: Boolean, progress: Int) {
        val bar = binding.fileProgress
        val indeterminate = progress == 0
        if (bar.isIndeterminate != indeterminate) {
            // the indicator refuses to become indeterminate while it is visible
            bar.isVisible = false
            bar.isIndeterminate = indeterminate
        }
        bar.isVisible = visible
        if (!indeterminate) bar.setProgressCompat(progress, true)
    }

    private fun startDownload() {
        if (!viewModel.hasValidUrl()) {
            binding.urlLayout.error = getString(R.string.invalid_link)
            return
        }
        mainActivity.whenDownloadAllowed {
            val started = viewModel.start(selectedFormat(), binding.command.text.toString())
            if (!started) mainActivity.showMessage(getString(R.string.file_busy))
        }
    }
}
