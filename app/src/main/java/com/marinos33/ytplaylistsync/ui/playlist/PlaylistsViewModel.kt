package com.marinos33.ytplaylistsync.ui.playlist

import android.database.sqlite.SQLiteConstraintException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.marinos33.ytplaylistsync.persistence.entities.PlaylistEntity
import com.marinos33.ytplaylistsync.persistence.repositories.PlaylistRepository
import com.marinos33.ytplaylistsync.services.youtubedl.DownloadState
import com.marinos33.ytplaylistsync.services.youtubedl.YoutubeDLService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** [state] is null when there is nothing to tell about the last sync. */
data class PlaylistRow(val playlist: PlaylistEntity, val state: DownloadState?)

data class LibraryUi(val rows: List<PlaylistRow>, val total: Int, val syncing: Int, val query: String)

sealed interface LibraryMessage {
    data class Added(val playlist: PlaylistEntity) : LibraryMessage
    data object Duplicate : LibraryMessage
    data class Unreadable(val reason: String) : LibraryMessage
    data class Removed(val playlist: PlaylistEntity) : LibraryMessage
}

/** Scoped to the activity, so that adding a playlist goes on when the user changes tab. */
@HiltViewModel
class PlaylistsViewModel @Inject constructor(
    private val repository: PlaylistRepository,
    private val youtubeDL: YoutubeDLService
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val playlists = repository.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Null until the database was read. */
    val ui: StateFlow<LibraryUi?> = combine(playlists, youtubeDL.playlistStates, query) { all, states, query ->
        all?.let {
            LibraryUi(
                rows = all.filter { it.name.contains(query, ignoreCase = true) || it.url.contains(query, ignoreCase = true) }
                    .map { PlaylistRow(it, states[it.id]) },
                total = all.size,
                syncing = states.values.count { it.isActive },
                query = query
            )
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _adding = MutableStateFlow(0)

    /** Number of playlists being read before they are added. */
    val adding: StateFlow<Int> = _adding

    private val _messages = Channel<LibraryMessage>(Channel.UNLIMITED)
    val messages = _messages.receiveAsFlow()

    /** Link received from another app, until the user was asked what to do with it. */
    val sharedLink = MutableStateFlow<String?>(null)

    fun search(text: String) {
        query.value = text.trim()
    }

    fun add(url: String) {
        viewModelScope.launch {
            _adding.update { it + 1 }
            try {
                val info = youtubeDL.getInfo(url)
                // the empty date stands for "never synced"
                val playlist = PlaylistEntity(null, info.title, info.uploader, "", url, info.thumbnail)
                val id = repository.insert(playlist)
                _messages.send(LibraryMessage.Added(playlist.copy(id = id.toInt())))
            } catch (e: CancellationException) {
                throw e
            } catch (e: SQLiteConstraintException) {
                // the link is the only unique column
                _messages.send(LibraryMessage.Duplicate)
            } catch (e: Exception) {
                _messages.send(LibraryMessage.Unreadable(e.message.orEmpty()))
            } finally {
                _adding.update { it - 1 }
            }
        }
    }

    fun remove(playlist: PlaylistEntity) {
        playlist.id?.let(youtubeDL::stopPlaylist)
        viewModelScope.launch {
            repository.delete(playlist)
            _messages.send(LibraryMessage.Removed(playlist))
        }
    }

    fun restore(playlist: PlaylistEntity) {
        viewModelScope.launch { repository.insert(playlist) }
    }

    fun sync(playlist: PlaylistEntity) = youtubeDL.syncPlaylists(listOf(playlist))

    fun stop(playlist: PlaylistEntity) {
        playlist.id?.let(youtubeDL::stopPlaylist)
    }

    /** The whole library, whatever is being searched. */
    fun syncAll() = youtubeDL.syncPlaylists(playlists.value.orEmpty())

    fun stopAll() {
        playlists.value.orEmpty().forEach(::stop)
    }
}
