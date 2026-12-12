package com.marinos33.ytplaylistsync.ui.playlist

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.PopupMenu
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.marinos33.ytplaylistsync.MainActivity
import com.marinos33.ytplaylistsync.R
import com.marinos33.ytplaylistsync.common.collectIn
import com.marinos33.ytplaylistsync.common.isWebUrl
import com.marinos33.ytplaylistsync.databinding.DialogAddPlaylistBinding
import com.marinos33.ytplaylistsync.databinding.FragmentPlaylistsBinding
import com.marinos33.ytplaylistsync.persistence.entities.PlaylistEntity
import com.marinos33.ytplaylistsync.ui.settings.SettingsActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.filterNotNull
import me.zhanghai.android.fastscroll.FastScrollerBuilder

@AndroidEntryPoint
class PlaylistsFragment : Fragment(), PlaylistsAdapter.Actions {

    private val viewModel: PlaylistsViewModel by activityViewModels()

    private var _binding: FragmentPlaylistsBinding? = null
    private val binding get() = _binding!!

    private var shownQuery = ""
    private var addDialog: AlertDialog? = null
    private var addDialogText: (() -> String)? = null

    private val mainActivity get() = requireActivity() as MainActivity

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentPlaylistsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val adapter = PlaylistsAdapter(this)
        setUpList(adapter)

        binding.addButton.setOnClickListener { showAddDialog("") }
        binding.settingsButton.setOnClickListener {
            startActivity(Intent(requireContext(), SettingsActivity::class.java))
        }
        binding.search.doAfterTextChanged { viewModel.search(it.toString()) }

        viewModel.ui.filterNotNull().collectIn(viewLifecycleOwner) { show(it, adapter) }
        viewModel.adding.collectIn(viewLifecycleOwner) { binding.adding.isVisible = it > 0 }
        viewModel.messages.collectIn(viewLifecycleOwner, ::showMessage)
        viewModel.sharedLink.filterNotNull().collectIn(viewLifecycleOwner) {
            viewModel.sharedLink.value = null
            showAddDialog(it)
        }
        // folding or rotating the device must not lose the link being typed
        savedInstanceState?.getString(KEY_ADD_DIALOG)?.let(::showAddDialog)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (addDialog?.isShowing == true) outState.putString(KEY_ADD_DIALOG, addDialogText?.invoke())
    }

    override fun onDestroyView() {
        super.onDestroyView()
        addDialog?.dismiss()
        addDialog = null
        addDialogText = null
        _binding = null
    }

    private fun setUpList(adapter: PlaylistsAdapter) {
        val list = binding.playlistsList
        val grid = GridLayoutManager(requireContext(), 1)
        list.layoutManager = grid
        list.adapter = adapter
        list.setHasFixedSize(true)
        val minWidth = resources.getDimensionPixelSize(R.dimen.sleeve_min_width)
        list.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val columns = ((right - left) / minWidth).coerceAtLeast(1)
            // not allowed during a layout
            if (columns != grid.spanCount) list.post { grid.spanCount = columns }
        }
        if (!hasRoomForLabel()) binding.addButton.shrink()
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0) binding.addButton.shrink() else if (dy < 0 && hasRoomForLabel()) binding.addButton.extend()
            }
        })
        FastScrollerBuilder(list).useMd2Style().build()

        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.START) {
            override fun onMove(list: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder) = false

            override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) {
                adapter.playlistAt(holder.bindingAdapterPosition)?.let(viewModel::remove)
            }
        }).attachToRecyclerView(list)
    }

    /** On a small or short screen, the label of the add button would cover the list. */
    private fun hasRoomForLabel() = resources.configuration.run { screenHeightDp >= 600 && screenWidthDp >= 360 }

    private fun show(ui: LibraryUi, adapter: PlaylistsAdapter) {
        val queryChanged = ui.query != shownQuery
        shownQuery = ui.query
        adapter.submitList(ui.rows) {
            // the list would otherwise stay where the previous results were
            if (queryChanged) _binding?.playlistsList?.scrollToPosition(0)
            // nothing left to scroll to bring the header back
            if (ui.rows.isEmpty()) _binding?.header?.setExpanded(true)
        }

        val count = resources.getQuantityString(R.plurals.playlist_count, ui.total, ui.total)
        val isEmpty = ui.total == 0
        val syncing = ui.syncing > 0
        binding.summary.isVisible = !isEmpty
        binding.summary.text = if (syncing) getString(R.string.summary_syncing, ui.syncing, count) else count
        binding.searchLayout.isVisible = !isEmpty

        (binding.syncAllButton as MaterialButton).apply {
            isVisible = !isEmpty
            setText(if (syncing) R.string.stop_all else R.string.sync_all)
            setIconResource(if (syncing) R.drawable.ic_stop_24 else R.drawable.ic_sync_24)
            setOnClickListener {
                if (syncing) viewModel.stopAll() else mainActivity.whenDownloadAllowed(viewModel::syncAll)
            }
        }

        binding.empty.isVisible = ui.rows.isEmpty()
        binding.emptyTitle.text = if (isEmpty) getString(R.string.empty_library) else getString(R.string.no_match, ui.query)
        binding.emptyHelp.isVisible = isEmpty
    }

    private fun showMessage(message: LibraryMessage) = when (message) {
        is LibraryMessage.Added ->
            mainActivity.showMessage(getString(R.string.playlist_added, message.playlist.name), R.string.sync) { sync(message.playlist) }
        is LibraryMessage.Duplicate ->
            mainActivity.showMessage(getString(R.string.playlist_duplicate))
        is LibraryMessage.Unreadable ->
            mainActivity.showMessage(getString(R.string.playlist_unreadable, message.reason))
        is LibraryMessage.Removed ->
            mainActivity.showMessage(getString(R.string.removed, message.playlist.name), R.string.undo) { viewModel.restore(message.playlist) }
    }

    private fun showAddDialog(url: String) {
        addDialog?.dismiss()
        val field = DialogAddPlaylistBinding.inflate(layoutInflater)
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.add_playlist)
            .setView(field.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.add, null)
            .create()

        addDialog = dialog
        addDialogText = { field.url.text.toString() }

        fun submit() {
            val text = field.url.text.toString().trim()
            if (isWebUrl(text)) {
                viewModel.add(text)
                dialog.dismiss()
            } else {
                field.urlLayout.error = getString(R.string.invalid_link)
            }
        }
        field.url.setText(url)
        field.url.doAfterTextChanged { field.urlLayout.error = null }
        field.url.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) submit()
            action == EditorInfo.IME_ACTION_DONE
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        // set afterwards, a listener given to the builder always closes the dialog
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { submit() }
        field.url.requestFocus()
    }

    override fun sync(playlist: PlaylistEntity) = mainActivity.whenDownloadAllowed { viewModel.sync(playlist) }

    override fun stop(playlist: PlaylistEntity) = viewModel.stop(playlist)

    override fun showMenu(playlist: PlaylistEntity, anchor: View) {
        PopupMenu(requireContext(), anchor).apply {
            menu.add(R.string.open_youtube).setOnMenuItemClickListener {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, playlist.url.toUri()))
                } catch (e: ActivityNotFoundException) {
                    mainActivity.showMessage(playlist.url)
                }
                true
            }
            menu.add(R.string.remove).setOnMenuItemClickListener {
                viewModel.remove(playlist)
                true
            }
        }.show()
    }

    private companion object {
        const val KEY_ADD_DIALOG = "add_dialog"
    }
}
