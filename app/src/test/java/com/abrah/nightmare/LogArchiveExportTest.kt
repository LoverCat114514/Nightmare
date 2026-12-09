package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * ⭐⭐⭐ **The exported log file** — the thing the user actually hands over
 * ("导出的日志数据还是不够用，很多地方没法快速判断问题", 2026-12-09).
 *
 * ⚠ These tests drive the ARCHIVE directly rather than the whole app: the
 * export's job is to put the archive's lines into a file, and that part is
 * pure.
 */
class LogArchiveExportTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** ⚠ The archive is app-wide; a test installs it into a temp dir. */
    private fun install(dir: File): LogFiles {
        val lf = LogFiles(dir)
        // ⚠ The app-wide handle is private; the test writes through the same
        // object it reads back with.
        return lf
    }

    /**
     * ⭐⭐⭐ **The export carries the WHOLE archive, not a window.**
     *
     * ⚠ The old export carried the backend's last 400 lines. The session's
     * FIRST weight load — the thing the NPU question is about — can be
     * thousands of lines before the failure.
     */
    @Test
    fun theWholeArchiveIsCarried() {
        val dir = tmp.newFolder("a")
        val lf = install(dir)
        repeat(5_000) { lf.append("backend", "engine line $it") }
        lf.drain()
        val out = File(tmp.newFolder("out"), "export.txt")
        // ⚠ The stream API is what the export uses.
        java.io.OutputStreamWriter(java.io.FileOutputStream(out, false), Charsets.UTF_8).use { w ->
            w.appendLine("=== archived backend log (every line of this session) ===")
            lf.stream("backend", { true }) { w.appendLine(it) }
        }
        val text = out.readText(Charsets.UTF_8)
        assertTrue("the first line is there", text.contains("engine line 0"))
        assertTrue("the last line is there", text.contains("engine line 4999"))
        assertEquals(5_000, text.lines().count { it.startsWith("engine line ") })
    }

    /** ⚠ The QNN chatter is still left out — the user's call, 2026-10-01. */
    @Test
    fun theRoutineChatterIsStillLeftOut() {
        val dir = tmp.newFolder("b")
        val lf = install(dir)
        lf.append("backend", "QnnDsp <I> some context chatter")
        lf.append("backend", "   123.0ms [ ERROR ] [dit] a.cpp:1 - the real error")
        lf.drain()
        var kept = 0
        lf.stream("backend", { !ErrorReport.routine(it) }) { kept++ }
        assertEquals(1, kept)
    }

    /** ⭐ The rotation keeps the BEGINNING — the export reads every generation. */
    @Test
    fun aRotatedLogIsStillAllThere() {
        val dir = tmp.newFolder("c")
        // ⚠ A small cap: the point is the rotation, not the size.
        val lf = LogFiles(dir, maxBytes = 50_000L, backendMaxBytes = 50_000L)
        repeat(6000) { lf.append("backend", "the very first line") }
        repeat(6000) { lf.append("backend", "the very last line") }
        lf.drain()
        val seen = ArrayList<String>()
        lf.stream("backend", { true }) { seen.add(it) }
        // ⚠ The kept beginning plus the newest lines.
        assertTrue("the archive is not empty: ${seen.size}", seen.isNotEmpty())
        assertTrue("and the beginning is on disk", File(dir, "backend.old.log").isFile)
        assertTrue(
            "the session's first line is still in the export: ${seen.firstOrNull()}",
            seen.any { it.contains("the very first line") },
        )
        assertTrue(
            "and so is its last: ${seen.lastOrNull()}",
            seen.any { it.contains("the very last line") },
        )
    }

    /**
     * ⭐⭐⭐ **The prompt does not travel with the export.**
     *
     * ⚠ The user's call, 2026-10-01: a report goes to strangers and group
     * chats. The redaction has to happen on the way OUT, line by line — the
     * archive on disk keeps the raw line (it is the app's own log), and the
     * export redacts it as it streams.
     */
    @Test
    fun thePromptIsRedactedOnTheWayOut() {
        val prompt = "一张充满生活电影感的成年男女双人插画"
        val out = StringBuilder()
        ErrorReport.redact("Req Rcvd: P:$prompt NP: S:8", listOf(prompt)).let { out.append(it) }
        assertFalse(out.toString(), out.toString().contains(prompt.take(10)))
        assertTrue(out.toString(), out.toString().contains("S:8"))
    }
}
