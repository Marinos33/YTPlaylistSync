package com.marinos33.ytplaylistsync.common

private val webUrl = "https?://\\S+\\.\\S+".toRegex(RegexOption.IGNORE_CASE)
private val playlistMark = "[?&]list=|/playlist".toRegex()

fun isWebUrl(text: String): Boolean = webUrl.matches(text)

/** Apps often share a link along with a title. */
fun findWebUrl(text: String): String? = webUrl.find(text)?.value

fun isPlaylistUrl(url: String): Boolean = playlistMark.containsMatchIn(url)
