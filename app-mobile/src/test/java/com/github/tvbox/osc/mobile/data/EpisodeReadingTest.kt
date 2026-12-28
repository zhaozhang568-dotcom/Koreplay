package com.github.tvbox.osc.mobile.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class EpisodeReadingTest {
    private val line = PlaySource("main", listOf(Episode("一", "a"), Episode("二", "b")))

    @Test fun onlyReadingSchemesOpenReaders() {
        assertEquals("novel", readingKind("novel://正文"))
        assertEquals("comic", readingKind("pics://a&&b"))
        assertNull(readingKind("https://example.org/pics://video.mp4"))
        assertNull(readingKind("push://abc"))
    }

    @Test fun resumeMatchesChapterAcrossReorderingAndSkipsMissingEntries() {
        val key = readingKey("api", "s", "1", "main")
        val records = listOf(ReadingPosition(key, "gone", 2), ReadingPosition(key, "a", 1))
        val lines = listOf(line.copy(flag = "other"), line.copy(episodes = line.episodes.reversed()))
        assertEquals(1 to 1, readingTarget("api", "s", "1", lines, records))
        assertNull(readingTarget("api2", "s", "1", lines, records))
    }

    @Test fun mixedVideoEpisodeIsNotLoadedAsText() = runBlocking {
        val info = DetailInfo("1", "", "book", "", 0, "", "", "", "", "", "", "s", "source")
        val book = EpisodeReading("novel", info, line, 0, "novel://正文", emptyMap()) {
            ReadingResponse("https://example.org/video.mp4", emptyMap())
        }
        assertTrue(runCatching { book.load("b") }.exceptionOrNull() is IllegalStateException)
    }

    @Test fun firstChapterReusesResultAndNextChapterHasOwnHeaders() = runBlocking {
        val info = DetailInfo("1", "", "book", "", 0, "", "", "", "", "", "", "s", "source")
        val calls = mutableListOf<String>()
        val book = EpisodeReading("comic", info, line, 0, "pics://1", emptyMap()) {
            calls += it
            ReadingResponse("pics://2", mapOf("Referer" to "example"))
        }
        assertEquals("pics://1", book.load("a"))
        assertEquals("pics://2", book.load("b"))
        assertEquals(listOf("b"), calls)
        assertTrue(book.headers("a").isEmpty())
        assertEquals("example", book.headers("b")["Referer"])
    }
}
