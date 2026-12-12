package com.marinos33.ytplaylistsync.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlsTest {
    @Test
    fun findWebUrl_readsSharedText() {
        assertEquals("https://youtu.be/abc?si=1", findWebUrl("A song https://youtu.be/abc?si=1"))
        assertEquals(null, findWebUrl("A song"))
    }

    @Test
    fun isWebUrl_refusesTheRest() {
        assertTrue(isWebUrl("https://youtu.be/abc"))
        assertFalse(isWebUrl("https://"))
        assertFalse(isWebUrl("file:///sdcard/a.b"))
        assertFalse(isWebUrl("look https://youtu.be/abc"))
    }

    @Test
    fun isPlaylistUrl_findsTheList() {
        assertTrue(isPlaylistUrl("https://www.youtube.com/playlist?list=PL1"))
        assertTrue(isPlaylistUrl("https://www.youtube.com/watch?v=abc&list=PL1"))
        assertFalse(isPlaylistUrl("https://youtu.be/abc?si=1"))
    }
}
