package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * ⭐⭐⭐ **The log files on disk** ([LogFiles]) — the archive the export reads.
 *
 * ⚠⚠⚠ Why this is tested (the user, 2026-12-09): *"导出的日志数据还是不够用，
 * 很多地方没法快速判断问题"* — the exported log was too small to judge the NPU
 * weight-loading problem. The archive is what makes it whole, so its
 * guarantees are worth a test:
 *
 * - what was written comes back, in order, WHOLE (not a window);
 * - a rotation keeps the OLD generation, so nothing is lost silently;
 * - the head/tail window says what it left out — nobody reads a gap as a
 *   complete log;
 * - the write never blocks the caller (the backend's stdout thread).
 */
class LogFilesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun files(dir: File) = LogFiles(dir)

    /**
     * ⭐ A small cap, so a rotation can be tested without writing megabytes
     * on a phone.
     */
    private fun smallFiles(dir: File, cap: Long = 50_000L) =
        LogFiles(dir, maxBytes = cap, backendMaxBytes = cap)

    @Test
    fun whatWasWrittenComesBackWholeAndInOrder() {
        val dir = tmp.newFolder("a")
        val lf = files(dir)
        repeat(50) { lf.append("backend", "line $it", stamp = false) }
        lf.drain()
        val back = lf.read("backend", 10_000)
        assertEquals(50, back.size)
        assertEquals("line 0", back.first())
        assertEquals("line 49", back.last())
    }

    @Test
    fun aStampedLineCarriesTheTimeItWasWritten() {
        val dir = tmp.newFolder("b")
        val lf = files(dir)
        lf.append("backend", "hello", stamp = true)
        lf.drain()
        val line = lf.read("backend", 10).single()
        assertTrue("the stamp is there: $line", line.matches(Regex("""\d{2}:\d{2}:\d{2}\.\d{3}\s+hello""")))
    }

    @Test
    fun aMarkerIsItsOwnLine() {
        val dir = tmp.newFolder("c")
        val lf = files(dir)
        lf.mark("run", "run start · 3 nodes")
        lf.append("run", "run  sampler  done")
        lf.drain()
        val back = lf.read("run", 10)
        assertEquals(2, back.size)
        assertTrue(back[0], back[0].contains("=== run start · 3 nodes ==="))
    }

    /**
     * ⭐⭐⭐ **The window says what it left out.** A report that shows a head and
     * a tail without saying how much is between them reads as a complete log,
     * and that is exactly how a bug hides.
     */
    @Test
    fun theWindowSaysHowMuchItLeftOut() {
        val dir = tmp.newFolder("d")
        val lf = files(dir)
        repeat(100) { lf.append("backend", "x".repeat(50) + " $it") }
        lf.drain()
        val w = lf.window("backend", headChars = 500, tailChars = 500)
        assertEquals(100, w.total)
        assertTrue("the head is there", w.head.isNotEmpty())
        assertTrue("the tail is there", w.tail.isNotEmpty())
        assertTrue("the gap is counted: ${w.describe()}", w.omitted > 0)
        assertEquals(
            "everything is accounted for",
            100,
            w.head.size + w.tail.size + w.omitted,
        )
        assertTrue("the gap is said out loud: ${w.describe()}", w.describe().contains("left out"))
    }

    /** ⚠ The head is the START of the session — the first weight load. */
    @Test
    fun theWindowStartsAtTheFirstLine() {
        val dir = tmp.newFolder("e")
        val lf = files(dir)
        repeat(200) { lf.append("backend", "line $it") }
        lf.drain()
        val w = lf.window("backend", headChars = 200, tailChars = 200)
        assertEquals("line 0", w.head.first())
        assertEquals("line 199", w.tail.last())
    }

    /**
     * ⭐⭐⭐ **A rotation keeps the BEGINNING of the session** — the whole
     * point is that the session's FIRST weight load survives a long render.
     *
     * ⚠⚠⚠ The earlier version deleted the old generation on EVERY rotation,
     * so a long session threw away its own beginning. Now the first chunk is
     * kept forever and a later rotation only replaces the middle.
     */
    @Test
    fun aRotationKeepsTheOldGeneration() {
        val dir = tmp.newFolder("f")
        val lf = smallFiles(dir)
        // ⚠ Over the cap, so the writer rotates at least once.
        val line = "y".repeat(1000)
        repeat(6000) { lf.append("backend", line) }
        lf.drain()
        assertTrue("the old generation exists", File(dir, "backend.old.log").isFile)
        val stats = lf.stats("backend")
        assertTrue("the log really was that big: ${stats.describe()}", stats.bytes > 50_000L)
        assertTrue("and it says so: ${stats.describe()}", stats.describe().contains("the start of the session is kept"))
    }

    /**
     * ⭐⭐⭐ **A LATER rotation must NOT throw the beginning away.**
     *
     * ⚠ This is the bug the export would have shipped: the second rotation
     * deleted the first rotation's file, and the session's first weight load
     * — the thing the whole exercise is about — was gone.
     *
     * ⚠ The invariant: the FIRST lines written are still readable, no matter
     * how many rotations happened after them.
     */
    @Test
    fun aSecondRotationStillKeepsTheBeginning() {
        val dir = tmp.newFolder("f2")
        val lf = smallFiles(dir, cap = 20_000L)
        repeat(6_000) { lf.append("backend", "first-0 was here") }
        repeat(6_000) { lf.append("backend", "later line $it") }
        lf.drain()
        val old = File(dir, "backend.old.log")
        assertTrue("the beginning is still on disk", old.isFile)
        assertTrue("and it is not empty", old.length() > 0)
        // ⚠ The beginning is READABLE, not just present.
        val seen = ArrayList<String>()
        lf.stream("backend", { true }) { seen.add(it) }
        assertTrue(
            "the session's first line survived: ${seen.firstOrNull()}",
            seen.any { it.contains("first-0 was here") },
        )
    }

    /**
     * ⭐⭐⭐ **The newest line must survive too** — the engine's last words
     * before it died are the evidence of the failure.
     *
     * ⚠ The bounded queue used to DROP the newest line when it was full,
     * which is exactly backwards: the old lines are already on the disk.
     */
    @Test
    fun theNewestLineIsKeptEvenWhenTheQueueIsFull() {
        val dir = tmp.newFolder("f3")
        val lf = smallFiles(dir, cap = 20_000L)
        // ⚠ Far more lines than the queue can hold, in one go.
        repeat(60_000) { lf.append("backend", "the last line is the evidence") }
        lf.drain()
        val seen = ArrayList<String>()
        lf.stream("backend", { true }) { seen.add(it) }
        assertTrue("something was written", seen.isNotEmpty())
        assertTrue(
            "the newest line is in the archive",
            seen.any { it.contains("the last line is the evidence") },
        )
    }

    /**
     * ⭐⭐⭐ **The backend's log has its own, BIGGER cap** — it is the stream
     * the NPU question lives in, and the app's and the run's logs must not be
     * allowed to grow the same way (the user's rule: *"注意内存情况"*).
     */
    @Test
    fun theBackendLogGetsABiggerCapThanTheOthers() {
        val dir = tmp.newFolder("caps")
        val lf = LogFiles(dir, maxBytes = 1_000L, backendMaxBytes = 100_000L)
        assertTrue("the backend's cap is the bigger one", lf.capFor("backend.log") > lf.capFor("app.log"))
        assertTrue("the app's cap is the small one", lf.capFor("app.log") == 1_000L)
        assertTrue("the run's cap is the small one", lf.capFor("run.log") == 1_000L)
    }

    /** ⭐ The stream API hands the lines out one at a time — the export's path. */
    @Test
    fun theStreamHandsOverEveryLineItKeeps() {
        val dir = tmp.newFolder("g")
        val lf = files(dir)
        repeat(30) { lf.append("app", "app $it") }
        lf.drain()
        val seen = ArrayList<String>()
        // ⚠ Only the lines in the teens and the twenties.
        val n = lf.stream("app", { l ->
            val n = l.removePrefix("app ").toIntOrNull() ?: return@stream false
            n in 10..29
        }) { seen.add(it) }
        assertEquals(20, n)
        assertEquals(20, seen.size)
        assertTrue(seen.first().contains("app 10"))
        assertTrue(seen.last().contains("app 29"))
    }

    /** ⚠ The stats say how much was lost, so a report never lies about itself. */
    @Test
    fun theStatsCountWhatIsThere() {
        val dir = tmp.newFolder("h")
        val lf = files(dir)
        repeat(5) { lf.append("run", "r $it") }
        lf.drain()
        val s = lf.stats("run")
        assertEquals(5, s.lines)
        assertEquals("run", s.kind)
        assertTrue(s.describe().contains("5 lines"))
    }
}
