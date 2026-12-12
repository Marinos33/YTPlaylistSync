package com.marinos33.ytplaylistsync.services.youtubedl

import com.fasterxml.jackson.databind.JsonNode
import java.io.File

/** Plain helpers around yt-dlp inputs and outputs, free of Android so they can be unit tested. */
object YtDlpArguments {
    private val forbiddenInFileNames = "[\\\\/:*?\"<>|\\p{Cntrl}]".toRegex()
    private val itemPositionPattern = "^\\[download] Downloading item (\\d+) of (\\d+)".toRegex()
    private val errorOrigin = "^\\[[^]]+] (\\S+: )?".toRegex()
    private const val MAX_FOLDER_NAME_BYTES = 200

    /** Android's shared storage refuses these characters, and a "/" would create nested folders. */
    fun toFolderName(playlistName: String): String {
        var name = playlistName.replace(forbiddenInFileNames, "_").trim().trimEnd('.', ' ')
        while (name.toByteArray().size > MAX_FOLDER_NAME_BYTES) {
            name = name.substring(0, name.offsetByCodePoints(name.length, -1))
        }
        return name.ifBlank { "playlist" }
    }

    /** Folder of a playlist, reusing the nested one older versions created for names with a "/". */
    fun playlistFolder(musicDir: File, playlistName: String): File {
        if ('/' in playlistName && playlistName.split('/').none { it == ".." }) {
            val legacy = File(musicDir, playlistName)
            if (legacy.isDirectory) return legacy
        }
        return File(musicDir, toFolderName(playlistName))
    }

    /** "%" starts a field in a yt-dlp output template. */
    fun escapeTemplate(path: String): String = path.replace("%", "%%")

    /** yt-dlp splits --postprocessor-args like a shell would. */
    fun shellQuote(value: String): String = "'" + value.replace("'", "'\"'\"'") + "'"

    /** Split a command typed by the user on spaces and new lines, keeping quoted parts together. */
    fun splitCommand(command: String): List<String> {
        val arguments = mutableListOf<String>()
        val current = StringBuilder()
        var inArgument = false
        var quote: Char? = null
        for (char in command) {
            when {
                quote != null -> if (char == quote) quote = null else current.append(char)
                char == '"' || char == '\'' -> {
                    quote = char
                    inArgument = true
                }
                char.isWhitespace() -> if (inArgument) {
                    arguments.add(current.toString())
                    current.clear()
                    inArgument = false
                }
                else -> {
                    current.append(char)
                    inArgument = true
                }
            }
        }
        if (inArgument) arguments.add(current.toString())
        return arguments
    }

    /** True when an output line tells that an item is now (or was already) on the device. */
    fun isItemDone(line: String): Boolean =
        "[download] 100%" in line ||
            "has already been downloaded" in line ||
            "has already been recorded in the archive" in line

    /** Position and size of the playlist, from "[download] Downloading item 3 of 20". */
    fun itemPosition(line: String): Pair<Int, Int>? =
        itemPositionPattern.find(line)?.destructured?.let { (item, total) -> item.toInt() to total.toInt() }

    fun countErrors(errorOutput: String): Int =
        errorOutput.lineSequence().count { it.trimStart().startsWith("ERROR:") }

    /** Last error of yt-dlp, without the site and id before it nor the technical details after it. */
    fun readableError(errorOutput: String?): String {
        val lines = errorOutput.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
        val error = lines.lastOrNull { it.startsWith("ERROR:") } ?: lines.lastOrNull()
        return error?.removePrefix("ERROR:")
            ?.substringBefore("; please report this issue")
            ?.substringBefore(" (caused by ")
            ?.trim()
            ?.replace(errorOrigin, "")
            ?.ifEmpty { null }
            ?: "unknown error"
    }

    fun toMediaInfo(json: JsonNode): MediaInfo {
        fun text(node: JsonNode, vararg keys: String): String? =
            keys.firstNotNullOfOrNull { key ->
                node.path(key).takeIf { it.isTextual }?.asText()?.ifBlank { null }
            }
        return MediaInfo(
            title = text(json, "title", "id") ?: "Untitled",
            uploader = text(json, "uploader", "channel") ?: "Unknown",
            // yt-dlp sorts thumbnails from worst to best
            thumbnail = text(json, "thumbnail")
                ?: json.path("thumbnails").mapNotNull { text(it, "url") }.lastOrNull()
        )
    }
}
