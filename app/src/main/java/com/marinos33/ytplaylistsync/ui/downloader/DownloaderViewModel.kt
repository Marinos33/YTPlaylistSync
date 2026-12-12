package com.marinos33.ytplaylistsync.ui.downloader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.marinos33.ytplaylistsync.common.isWebUrl
import com.marinos33.ytplaylistsync.services.youtubedl.DownloadState
import com.marinos33.ytplaylistsync.services.youtubedl.FileFormat
import com.marinos33.ytplaylistsync.services.youtubedl.MediaInfo
import com.marinos33.ytplaylistsync.services.youtubedl.YoutubeDLService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import javax.inject.Inject

sealed interface LinkInfo {
    data object None : LinkInfo
    data object Loading : LinkInfo
    data class Found(val media: MediaInfo) : LinkInfo
    data object Unreadable : LinkInfo
}

@HiltViewModel
class DownloaderViewModel @Inject constructor(private val youtubeDL: YoutubeDLService) : ViewModel() {

    private val url = MutableStateFlow("")

    /** What was found at the link. Changing the link cancels the search for the previous one. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val info: StateFlow<LinkInfo> = url.transformLatest { url ->
        emit(LinkInfo.None)
        if (!isWebUrl(url)) return@transformLatest
        // wait for the user to stop typing, each search starts a yt-dlp process
        delay(TYPING_DELAY_MS)
        emit(LinkInfo.Loading)
        emit(
            try {
                LinkInfo.Found(youtubeDL.getInfo(url, singleVideo = true))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LinkInfo.Unreadable
            }
        )
    }.stateIn(viewModelScope, SharingStarted.Lazily, LinkInfo.None)

    val download: StateFlow<DownloadState?> = youtubeDL.fileState

    /** Link received from another app, until it was put in the field. */
    val sharedLink = MutableStateFlow<String?>(null)

    fun setUrl(text: String) {
        url.value = text.trim()
    }

    fun hasValidUrl() = isWebUrl(url.value)

    /** @return false if a file is already being downloaded */
    fun start(format: FileFormat, command: String) = youtubeDL.downloadFile(url.value, format, command)

    fun stop() = youtubeDL.stopFile()

    private companion object {
        const val TYPING_DELAY_MS = 600L
    }
}
