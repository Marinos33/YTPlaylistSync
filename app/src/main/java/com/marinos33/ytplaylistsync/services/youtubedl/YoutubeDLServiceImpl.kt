package com.marinos33.ytplaylistsync.services.youtubedl

import android.content.Context
import android.os.Environment
import android.util.Log
import com.fasterxml.jackson.databind.ObjectMapper
import com.marinos33.ytplaylistsync.persistence.entities.PlaylistEntity
import com.marinos33.ytplaylistsync.persistence.repositories.PlaylistRepository
import com.marinos33.ytplaylistsync.services.preferences.PrefsManager
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import io.sentry.Sentry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class YoutubeDLServiceImpl(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: PlaylistRepository
) : YoutubeDLService {

    private val objectMapper = ObjectMapper()

    private val preparation = Mutex()
    private var unpacked = false
    @Volatile
    private var updated = false
    private var updateJob: Job? = null
    private val runningProcesses = AtomicInteger()

    private val playlistJobs = ConcurrentHashMap<Int, Job>()
    private val playlistSlots = Semaphore(SIMULTANEOUS_PLAYLISTS)
    private var fileJob: Job? = null
    private val processCount = AtomicInteger()

    private val _playlistStates = MutableStateFlow<Map<Int, DownloadState>>(emptyMap())
    override val playlistStates = _playlistStates.asStateFlow()

    private val _fileState = MutableStateFlow<DownloadState?>(null)
    override val fileState = _fileState.asStateFlow()

    private val _events = Channel<DownloadEvent>(Channel.UNLIMITED)
    override val events = _events.receiveAsFlow()

    init {
        // a foreground service keeps the process alive while something is downloading
        scope.launch {
            combine(playlistStates, fileState) { playlists, file ->
                file?.isActive == true || playlists.values.any { it.isActive }
            }.distinctUntilChanged().collect { active ->
                if (active) DownloadForegroundService.start(context)
            }
        }
    }

    override fun prepare() {
        scope.launch {
            try {
                preparation.withLock { ensurePrepared() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Sentry.captureException(e)
                _events.send(DownloadEvent.InitializationFailed(e.message ?: e.toString()))
            }
        }
    }

    /** Must be called with [preparation] locked. */
    private suspend fun ensurePrepared() {
        if (!unpacked) {
            // unpacks python and ffmpeg on the first launch, which takes several seconds
            withContext(Dispatchers.IO) {
                YoutubeDL.getInstance().init(context)
                FFmpeg.getInstance().init(context)
            }
            unpacked = true
        }
        // The update replaces the yt-dlp file, so nothing should run in the meantime. When it fails
        // (no network...) the installed version is used and the next call tries again.
        if (updated || runningProcesses.get() > 0) return
        val update = updateJob?.takeIf { it.isActive } ?: scope.launch(Dispatchers.IO) {
            try {
                YoutubeDL.getInstance().updateYoutubeDL(context)
                updated = true
            } catch (e: Exception) {
                Log.w(TAG, "could not update yt-dlp, keeping the installed version", e)
            }
        }.also { updateJob = it }
        // it has no timeout of its own
        withTimeoutOrNull(UPDATE_TIMEOUT_MS) { update.join() }
    }

    private suspend fun <T> withYtDlp(block: suspend () -> T): T {
        preparation.withLock {
            ensurePrepared()
            runningProcesses.incrementAndGet()
        }
        return try {
            block()
        } finally {
            runningProcesses.decrementAndGet()
        }
    }

    override fun syncPlaylists(playlists: List<PlaylistEntity>) = playlists.forEach(::syncPlaylist)

    private fun syncPlaylist(playlist: PlaylistEntity) {
        val id = playlist.id ?: return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val result = playlistSlots.withPermit {
                run(onState = { state -> _playlistStates.update { if (id in it) it + (id to state) else it } }) {
                    playlistRequest(playlist)
                }
            }
            if (result !is DownloadState.Failed) {
                repository.updatePlaylistLastUpdate(id, LocalDateTime.now().toString())
            }
            _playlistStates.update { if (result == null) it - id else it + (id to result) }
        }
        if (playlistJobs.putIfAbsent(id, job) != null) {
            job.cancel()
            return
        }
        _playlistStates.update { it + (id to DownloadState.Waiting) }
        job.invokeOnCompletion { cause ->
            playlistJobs.remove(id)
            // stopped by the user, or an unexpected error
            if (cause != null) _playlistStates.update { it - id }
        }
        job.start()
    }

    override fun stopPlaylist(playlistId: Int) {
        playlistJobs[playlistId]?.cancel()
    }

    @Synchronized
    override fun downloadFile(url: String, format: FileFormat, command: String): Boolean {
        if (fileJob?.isActive == true) return false
        _fileState.value = DownloadState.Waiting
        fileJob = scope.launch {
            val result = run(onState = { state -> _fileState.update { if (it == null) null else state } }) {
                fileRequest(url, format, command)
            }
            _fileState.value = null
            _events.send(
                if (result is DownloadState.Failed) DownloadEvent.FileFailed(result.reason) else DownloadEvent.FileSaved
            )
        }
        return true
    }

    @Synchronized
    override fun stopFile() {
        fileJob?.cancel()
        fileJob = null
        _fileState.value = null
    }

    override fun stopAll() {
        playlistJobs.values.forEach { it.cancel() }
        stopFile()
    }

    /**
     * Cancelling the caller interrupts the thread, on which youtubedl-android kills the process.
     *
     * @return null when everything was downloaded
     */
    private suspend fun run(
        onState: (DownloadState) -> Unit,
        createRequest: () -> YoutubeDLRequest
    ): DownloadState? {
        var itemsDone = 0
        var state = DownloadState.Running()
        return try {
            withYtDlp {
                val request = createRequest()
                // ids cannot be reused, a stopped download may still be shutting down
                val processId = "download-${processCount.incrementAndGet()}"
                runInterruptible(Dispatchers.IO) {
                    YoutubeDL.getInstance().execute(request, processId) { progress, _, line ->
                        if (YtDlpArguments.isItemDone(line)) itemsDone++
                        val position = YtDlpArguments.itemPosition(line)
                        val next = if (position != null) {
                            DownloadState.Running(position.first, position.second)
                        } else {
                            state.copy(percent = progress.toInt().coerceIn(0, 100))
                        }
                        // yt-dlp prints many lines for the same percentage
                        if (next != state) {
                            state = next
                            onState(next)
                        }
                    }
                }
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val errors = YtDlpArguments.countErrors(e.message.orEmpty())
            if (itemsDone > 0 && errors > 0) {
                DownloadState.Partial(errors)
            } else {
                Sentry.captureException(e)
                DownloadState.Failed(YtDlpArguments.readableError(e.message))
            }
        }
    }

    private fun playlistRequest(playlist: PlaylistEntity): YoutubeDLRequest {
        val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        val folder = YtDlpArguments.playlistFolder(musicDir, playlist.name)

        return YoutubeDLRequest(playlist.url).apply {
            addMp3Options()
            addOption("--no-abort-on-error")
            addOption("--yes-playlist")
            addOption("--postprocessor-args", "-metadata album=${YtDlpArguments.shellQuote(playlist.name)}")
            if (PrefsManager.getBoolean("use_archive", true)) {
                addOption("--download-archive", folder.absolutePath + "/archive.txt")
            }
            addOutput(folder.absolutePath)
        }
    }

    private fun fileRequest(url: String, format: FileFormat, command: String): YoutubeDLRequest {
        val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

        return YoutubeDLRequest(url).apply {
            when (format) {
                FileFormat.MP3 -> {
                    addMp3Options()
                    addOption("--no-playlist")
                }
                FileFormat.MP4 -> {
                    addOption("-f", "bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/bv*+ba/b")
                    addOption("--merge-output-format", "mp4")
                    addOption("--embed-metadata")
                    addOption("--no-playlist")
                }
                FileFormat.CUSTOM -> addCommands(YtDlpArguments.splitCommand(command))
            }
            addOutput(downloadDir.absolutePath)
        }
    }

    private fun YoutubeDLRequest.addMp3Options() {
        addOption("-f", "ba/b")
        addOption("--extract-audio")
        addOption("--audio-format", "mp3")
        addOption("--audio-quality", "0")
        addOption("--embed-metadata")
        addOption("--ignore-errors")
        if (PrefsManager.getBoolean("use_thumbnail", false)) {
            addOption("--embed-thumbnail")
            addOption("--convert-thumbnails", "jpg")
        }
    }

    private fun YoutubeDLRequest.addOutput(folder: String) {
        addOption("--restrict-filenames")
        addOption("-o", YtDlpArguments.escapeTemplate(folder) + "/%(title)s - %(uploader)s.%(ext)s")
    }

    override suspend fun getInfo(url: String, singleVideo: Boolean): MediaInfo {
        val request = YoutubeDLRequest(url)
        request.addOption("--flat-playlist")
        request.addOption("--dump-single-json")
        if (singleVideo) request.addOption("--no-playlist")
        return try {
            withYtDlp {
                runInterruptible(Dispatchers.IO) {
                    val response = YoutubeDL.getInstance().execute(request, null, null)
                    YtDlpArguments.toMediaInfo(objectMapper.readTree(response.out))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Sentry.captureException(e)
            throw IllegalStateException(YtDlpArguments.readableError(e.message), e)
        }
    }

    private companion object {
        const val TAG = "YoutubeDLService"

        /** More would only share the same connection, and YouTube blocks eager clients. */
        const val SIMULTANEOUS_PLAYLISTS = 2
        const val UPDATE_TIMEOUT_MS = 30_000L
    }
}
