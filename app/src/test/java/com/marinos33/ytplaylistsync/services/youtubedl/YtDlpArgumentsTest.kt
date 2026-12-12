package com.marinos33.ytplaylistsync.services.youtubedl

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class YtDlpArgumentsTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun folderName_replacesWhatAndroidRefuses() {
        assertEquals("AC_DC_ best of_", YtDlpArguments.toFolderName("AC/DC: best of?"))
        assertEquals("Mix", YtDlpArguments.toFolderName(" Mix... "))
        assertEquals("playlist", YtDlpArguments.toFolderName(".."))
        assertEquals("音楽 été", YtDlpArguments.toFolderName("音楽 été"))
    }

    @Test
    fun folderName_isShortEnoughForTheFileSystem() {
        assertEquals("🎵".repeat(50), YtDlpArguments.toFolderName("🎵".repeat(100)))
    }

    @Test
    fun playlistFolder_keepsTheNestedFolderOfOlderVersions() {
        val music = folder.root
        assertEquals(File(music, "AC_DC"), YtDlpArguments.playlistFolder(music, "AC/DC"))
        File(music, "AC/DC").mkdirs()
        assertEquals(File(music, "AC/DC"), YtDlpArguments.playlistFolder(music, "AC/DC"))
        // never outside of the music folder
        assertEquals(music, YtDlpArguments.playlistFolder(music, "../secret").parentFile)
    }

    @Test
    fun escapeTemplate_protectsPercents() {
        assertEquals("/Music/100%% hits", YtDlpArguments.escapeTemplate("/Music/100% hits"))
    }

    @Test
    fun shellQuote_protectsQuotes() {
        assertEquals("'Rock '\"'\"'n roll'", YtDlpArguments.shellQuote("Rock 'n roll"))
    }

    @Test
    fun splitCommand_handlesQuotesAndExtraSpaces() {
        assertEquals(
            listOf("-f", "best video", "--embed-subs", "a b", ""),
            YtDlpArguments.splitCommand("  -f  \"best video\"\n--embed-subs 'a b' ''  ")
        )
        assertEquals(emptyList<String>(), YtDlpArguments.splitCommand(" \n "))
    }

    @Test
    fun isItemDone_readsYtDlpOutput() {
        assertTrue(YtDlpArguments.isItemDone("[download] 100% of    1.20MiB in 00:00:01"))
        assertTrue(YtDlpArguments.isItemDone("[download] abc: has already been recorded in the archive"))
        assertFalse(YtDlpArguments.isItemDone("[download]  42.0% of    1.20MiB"))
    }

    @Test
    fun itemPosition_givesTheOverallProgress() {
        assertEquals(3 to 20, YtDlpArguments.itemPosition("[download] Downloading item 3 of 20"))
        assertEquals(null, YtDlpArguments.itemPosition("[download] Destination: Downloading item 3 of 20.mp3"))
        assertEquals(0.125f, DownloadState.Running(item = 3, total = 20, percent = 50).fraction)
        assertEquals(0.5f, DownloadState.Running(percent = 50).fraction)
    }

    @Test
    fun readableError_keepsTheLastError() {
        val output = "WARNING: old\nERROR: [youtube] a: Private video\nERROR: [youtube] b: Oops; please report this issue on  https://x\n"
        assertEquals("Oops", YtDlpArguments.readableError(output))
        assertEquals(
            "Unable to download webpage: [Errno 7] No address",
            YtDlpArguments.readableError("ERROR: [generic] list?a=1: Unable to download webpage: [Errno 7] No address (caused by X('y'))")
        )
        assertEquals(2, YtDlpArguments.countErrors(output))
        assertEquals("unknown error", YtDlpArguments.readableError(null))
    }

    @Test
    fun mediaInfo_hasFallbacks() {
        fun parse(json: String) = YtDlpArguments.toMediaInfo(ObjectMapper().readTree(json))
        assertEquals(
            MediaInfo("T", "C", "big"),
            parse("""{"title":"T","uploader":null,"channel":"C","thumbnails":[{"url":"small"},{"url":"big"}]}""")
        )
        assertEquals(MediaInfo("id1", "Unknown", null), parse("""{"id":"id1","thumbnails":[]}"""))
    }
}
