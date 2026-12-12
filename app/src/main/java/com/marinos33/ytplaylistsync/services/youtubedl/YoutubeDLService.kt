package com.marinos33.ytplaylistsync.services.youtubedl

import com.marinos33.ytplaylistsync.persistence.entities.PlaylistEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

data class MediaInfo(val title: String, val uploader: String, val thumbnail: String?)

/** State of a download. Nothing is kept for a playlist that was never synced or ended without any issue. */
sealed interface DownloadState {
    /** Queued, or being prepared by yt-dlp. */
    data object Waiting : DownloadState

    /** [item] and [total] are 0 until yt-dlp tells them, or for a single video. */
    data class Running(val item: Int = 0, val total: Int = 0, val percent: Int = 0) : DownloadState {
        /** Progress of the whole download, from 0 to 1. */
        val fraction: Float
            get() = if (total > 0) ((item - 1) + percent / 100f) / total else percent / 100f
    }

    /** Some items were downloaded (or already there), [failedItems] were not. */
    data class Partial(val failedItems: Int) : DownloadState
    data class Failed(val reason: String) : DownloadState

    val isActive: Boolean get() = this is Waiting || this is Running
}

enum class FileFormat { MP3, MP4, CUSTOM }

sealed interface DownloadEvent {
    data object FileSaved : DownloadEvent
    data class FileFailed(val reason: String) : DownloadEvent
    data class InitializationFailed(val reason: String) : DownloadEvent
}

/**
 * Owns the downloads, so they and their state outlive the screens that started them.
 */
interface YoutubeDLService {

    /** By playlist id. Results stay until the next sync of the playlist. */
    val playlistStates: StateFlow<Map<Int, DownloadState>>

    /** State of the single file download, null when there is none. */
    val fileState: StateFlow<DownloadState?>

    /** Each event is delivered once, and kept until someone collects it. */
    val events: Flow<DownloadEvent>

    /** Unpack and update yt-dlp in the background. Downloads wait for it on their own. */
    fun prepare()

    /** Playlists already queued or running are left alone. */
    fun syncPlaylists(playlists: List<PlaylistEntity>)

    fun stopPlaylist(playlistId: Int)

    /** @return false if a file is already being downloaded */
    fun downloadFile(url: String, format: FileFormat, command: String): Boolean

    fun stopFile()

    fun stopAll()

    /** @throws Exception with a readable message when yt-dlp cannot read the url */
    suspend fun getInfo(url: String, singleVideo: Boolean = false): MediaInfo
}
