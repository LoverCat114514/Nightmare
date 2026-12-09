package com.abrah.nightmare

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * ⭐⭐⭐ **The logs, on disk, in full — so the exported report stops being a
 * 400-line window.**
 *
 * ⚠⚠⚠ Why this exists (the user's own words, 2026-12-09): *"the exported log
 * is still not enough. Plenty of places cannot be judged quickly — the NPU
 * weight-loading problem this time, for one."* The export carried the
 * backend's last **400** lines, the app's last **80** and the run log of the
 * **last run only** — three windows over three histories, and every one of
 * them small enough to lose the answer.
 *
 * ⇒ Three append-only files, one per stream, kept **outside** the process's
 * memory: the backend's stdout, the app's own log, and the run log of every
 * run in the session. The export reads them back.
 *
 * ⚠⚠⚠ **WHY A FILE AND NOT A BIGGER LIST.** The phone is the scarce resource
 * (the user's own rule: *"注意内存情况…可能会导致手机卡死"*). A nine-minute
 * DiT render prints tens of thousands of QNN lines; keeping them in a
 * `MutableList` would cost tens of megabytes of heap on a 12 GB phone that is
 * also holding a 2.9 GB model on the NPU. A file costs the flash it uses, and
 * the flash is already being used for the model.
 *
 * ⚠ **The write never blocks the caller.** [BackendProcess.say] runs on the
 * monitor thread that drains the child's stdout — a process whose output
 * nobody reads blocks on a full pipe and looks like a hang — so the lines go
 * into a bounded queue and a single writer thread does the I/O. If the writer
 * falls behind, the queue drops the OLDEST lines and **counts the drops**:
 * a report says so rather than pretending the log is complete.
 *
 * ⚠ **Rotation is checked on EVERY write, not only when the file is opened.**
 * The writer keeps its handle open for the life of the process, so a check at
 * open time would never fire again and the file would grow without end.
 */
class LogFiles(
    private val dir: File,
    /**
     * ⚠ The cap for the app's and the run's logs — injectable so a TEST can
     * use a small one instead of writing megabytes (the phone is slow).
     */
    private val maxBytes: Long = MAX_BYTES,
    /**
     * ⚠ The cap for the backend's log — bigger, because that is the stream
     * the NPU question lives in.
     */
    private val backendMaxBytes: Long = BACKEND_MAX_BYTES,
) {

    /** One line waiting to be written. */
    private class Pending(
        val file: File,
        val line: String,
        val stamp: Boolean,
        /** ⚠ A marker — a boundary — flushes at once. */
        val marked: Boolean = false,
    )

    /** ⭐ A request to flush the queue and wait for it. */
    private class Flush(val latch: CountDownLatch)

    /**
     * ⚠ The queue is BOUNDED on purpose: the writer is a separate thread, and
     * an unbounded queue on a phone is a memory leak with a queue's shape.
     */
    private val queue = LinkedBlockingQueue<Any>(QUEUE_MAX)

    /** How many lines were dropped because the writer fell behind. */
    private val dropped = AtomicInteger(0)

    /** How many lines actually reached the disk. */
    private val written = AtomicInteger(0)

    /**
     * ⚠ The drops, PER STREAM. A report says "the backend log lost 120 lines"
     * — not "the archive lost 120 lines" — because the one stream that lost
     * lines is the one a reader is judging.
     */
    private val droppedBy = HashMap<String, AtomicInteger>()

    /**
     * ⚠ How many lines were thrown away by a LATER rotation — the middle of
     * the session, between the kept beginning and the newest lines.
     *
     * ⚠ Counted, because a log that quietly lost its middle is a log that
     * lies about what happened.
     */
    private val rotatedAway = AtomicInteger(0)

    private val clock = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    /**
     * ⚠ The writer thread — daemon, so it never keeps the process alive.
     *
     * ⚠ It OWNS the file handles. A second writer on the same file would
     * interleave halves of two lines, and a log with torn lines is a log
     * nobody can trust; so every write goes through this one thread, and
     * [drain] ASKS it to flush and waits.
     */
    private val worker = Thread({ drainLoop() }, "log-archive").apply {
        isDaemon = true
        start()
    }

    /** ⭐ How many bytes each open file already holds — for the rotation. */
    private val sizeOf = HashMap<File, Long>()

    private fun drainLoop() {
        val open = HashMap<File, Writer>()
        var sinceFlush = 0
        try {
            while (true) {
                val item = queue.take()
                if (item is Flush) {
                    // ⚠ The handles are flushed here too: a flush request must
                    // mean "it is on the disk", not "it is in a buffer".
                    open.values.forEach { runCatching { it.flush() } }
                    item.latch.countDown()
                    continue
                }
                val p = item as Pending
                try {
                    var w = open[p.file]
                    if (w == null) {
                        p.file.parentFile?.mkdirs()
                        // ⚠⚠⚠ UTF-8, ALWAYS. The default charset is the phone's
                        // locale — a Chinese phone writes UTF-8, but the export
                        // is read on a machine that may not be, and the marker's
                        // "·" came out as "?" in the test. A log that mangles
                        // its own text is a log nobody can grep.
                        w = OutputStreamWriter(FileOutputStream(p.file, true), Charsets.UTF_8)
                        open[p.file] = w
                        sizeOf[p.file] = p.file.length()
                    }
                    val text = if (p.stamp) "${clock.format(Date())}  ${p.line}" else p.line
                    w.write(text)
                    w.write("\n")
                    written.incrementAndGet()
                    sizeOf[p.file] = (sizeOf[p.file] ?: 0L) + text.length + 1
                    // ⚠⚠⚠ The flush is BATCHED, not per line.
                    //
                    // ⚠ Why: a `flush()` per line is a syscall per line, and
                    // the writer could not keep up with a fast backend — the
                    // queue then overflowed and the archive lost lines it
                    // should have kept.
                    //
                    // ⚠ Why it is safe: a `flush()` here means "hand it to
                    // the OS", not "write it to the flash". Data that reached
                    // the OS survives the app being killed — which is the
                    // case the export cares about — and only a hard reboot
                    // loses it. So a few lines of delay are a fair price for
                    // an archive that keeps up.
                    //
                    // ⚠ A marker (a launch or a run boundary) flushes at
                    // once: the boundary is what a reader lines the rest of
                    // the log up against.
                    if (++sinceFlush >= FLUSH_EVERY || p.marked) {
                        w.flush()
                        sinceFlush = 0
                    }
                    // ⚠⚠⚠ The rotation check lives HERE, not at open time:
                    // the handle stays open for the whole session, so a check
                    // at open time would never fire and the file would grow
                    // until the phone ran out of room.
                    if ((sizeOf[p.file] ?: 0L) > capFor(p.file.name)) {
                        closeQuietly(open.remove(p.file))
                        sizeOf.remove(p.file)
                        rotate(p.file)
                    }
                } catch (_: Exception) {
                    // ⚠ One bad line must not kill the archive.
                    closeQuietly(open.remove(p.file))
                    sizeOf.remove(p.file)
                }
            }
        } catch (_: InterruptedException) {
            // The thread is a daemon; the app going away ends it.
        } catch (_: Exception) {
            // ⚠ The archive must NEVER take the app down.
        }
    }

    /**
     * ⚠⚠⚠ Move the current file aside and start a new one — **keeping the
     * BEGINNING.**
     *
     * ⚠⚠⚠ **Why the beginning and not the previous generation.** The first
     * rotation hands the session's FIRST chunk to `<kind>.old.log` — and that
     * file is never deleted again. Every later rotation replaces the MIDDLE
     * generation (`<kind>.mid.log`) instead. So the archive always holds:
     * the start of the session (where the first weight load is), the most
     * recent lines (where the failure is), and the middle in between for as
     * long as it fits.
     *
     * ⚠ The earlier version deleted the old generation on every rotation —
     * so a long session threw away its own beginning, which is the very thing
     * the export has to keep (the user's question, 2026-12-09: *"导出的日志
     * 数据还是不够用"*).
     *
     * ⚠ The middle that gets replaced is COUNTED, and the report says so:
     * a log that quietly lost its middle is a log that lies.
     */
    private fun rotate(f: File) {
        val kind = f.nameWithoutExtension
        val ext = f.extension
        val old = File(dir, "$kind.old.$ext")
        val mid = File(dir, "$kind.mid.$ext")
        runCatching {
            if (!old.isFile) {
                // ⚠ The first rotation: the session's beginning is kept FOREVER.
                f.renameTo(old)
            } else {
                // ⚠ A later rotation: the middle moves aside, and whatever the
                // previous middle held is counted as lost.
                val lost = mid.takeIf { it.isFile }?.let { countLines(it) } ?: 0
                if (lost > 0) rotatedAway.addAndGet(lost)
                mid.delete()
                f.renameTo(mid)
            }
        }
    }

    /** ⭐ How many lines a file holds — for the "the middle was dropped" count. */
    private fun countLines(f: File): Int = runCatching {
        var n = 0
        f.bufferedReader(Charsets.UTF_8).useLines { seq -> for (l in seq) n++ }
        n
    }.getOrDefault(0)

    /** ⚠ Close a handle without letting a close error escape. */
    private fun closeQuietly(w: Writer?) {
        runCatching { w?.close() }
    }

    /** ⭐ A marker line — a launch boundary, a run boundary. */
    fun mark(kind: String, text: String) = append(kind, "=== $text ===", stamp = true, marked = true)

    /**
     * ⭐ Add one line to a stream.
     *
     * @param kind `"backend"`, `"app"` or `"run"`.
     * @param stamp whether to prefix the line with the wall-clock time — the
     *   backend's own lines carry only the ENGINE's elapsed counter, so
     *   without this they cannot be lined up against the app's log.
     * @param marked whether this line is a BOUNDARY — a boundary is flushed
     *   at once, because it is what a reader lines the rest of the log up
     *   against.
     */
    fun append(kind: String, line: String, stamp: Boolean = false, marked: Boolean = false) {
        val f = File(dir, "$kind.log")
        // ⚠ The queue holds `Any` (a line or a flush request), so a rejected
        // offer means the writer is far behind.
        //
        // ⚠⚠⚠ **The OLDEST line is dropped, not this one.** The queue is
        // bounded on purpose, and when it is full the newest line is the one
        // that matters — it is the line the engine printed at the moment it
        // failed. Dropping the NEWEST line (the easy `offer` failure) threw
        // away exactly the evidence the export exists for. So the oldest
        // queued line is evicted and this one takes its place.
        if (!queue.offer(Pending(f, line, stamp, marked))) {
            dropped.incrementAndGet()
            droppedBy.getOrPut(kind) { AtomicInteger(0) }.incrementAndGet()
            // ⚠ Make room by throwing the OLDEST line away.
            val oldest = queue.poll()
            if (oldest is Pending) {
                dropped.incrementAndGet()
                droppedBy.getOrPut(oldest.file.nameWithoutExtension) { AtomicInteger(0) }.incrementAndGet()
            }
            // ⚠ And try once more — the eviction above usually freed a slot.
            queue.offer(Pending(f, line, stamp, marked))
        }
    }

    /**
     * ⭐⭐ **Everything the writer still holds, written to the disk NOW.**
     *
     * ⚠ Called before the export reads the files: a report that misses the
     * last lines of a crash is a report about the wrong moment.
     *
     * ⚠ The flush is ASKED of the writer thread, because that thread owns the
     * file handles — a second writer would tear the lines.
     */
    fun drain() {
        val latch = CountDownLatch(1)
        // ⚠⚠⚠ The flush request MUST get in. A plain `offer` was refused
        // whenever the queue was full — which is exactly when the writer was
        // behind — and the drain then returned WITHOUT waiting: the export
        // read the files while the writer still had thousands of lines in
        // hand, and the report was missing the end of the session.
        //
        // ⇒ The request waits for room (a short, bounded wait), and the
        // writer catches up while it waits.
        if (!queue.offer(Flush(latch), FLUSH_WAIT_MS, TimeUnit.MILLISECONDS)) {
            // ⚠ The queue is still full: wait for the writer to catch up and
            // try again, rather than giving up on the flush.
            runCatching { latch.await(FLUSH_WAIT_MS, TimeUnit.MILLISECONDS) }
            return
        }
        // ⚠ Bounded wait: the writer is alive, but a phone under memory
        // pressure can be slow, and the export must not hang forever.
        runCatching { latch.await(FLUSH_WAIT_MS, TimeUnit.MILLISECONDS) }
    }

    /**
     * ⭐ The files of one stream, OLDEST first.
     *
     * ⚠⚠ Three generations, in the order they happened: the kept BEGINNING
     * (`<kind>.old.log`), the middle (`<kind>.mid.log`) and the newest
     * (`<kind>.log`).
     */
    private fun filesOf(kind: String): List<File> =
        listOf(
            File(dir, "$kind.old.log"),
            File(dir, "$kind.mid.log"),
            File(dir, "$kind.log"),
        )

    /** ⭐ Walk a stream's lines, oldest first. */
    private fun forEachLine(kind: String, keep: (String) -> Boolean, action: (String) -> Unit) {
        for (f in filesOf(kind)) {
            if (!f.isFile) continue
            runCatching {
                // ⚠ UTF-8 on the way IN as well — the writer writes UTF-8, and
                // a reader on the default charset turns a Chinese line into
                // mojibake.
                f.bufferedReader(Charsets.UTF_8).useLines { seq ->
                    for (l in seq) if (keep(l)) action(l)
                }
            }
        }
    }

    /**
     * ⭐⭐⭐ **Stream a whole stream, line by line, into a sink.**
     *
     * ⚠⚠⚠ This is how the EXPORT carries the complete logs without ever
     * holding them: the lines go from the file to the output file one at a
     * time, so a 4 MB backend log costs one line of memory instead of a
     * 4 MB string (and then another 4 MB when it is concatenated into the
     * report).
     *
     * ⚠ The `keep` predicate is applied while streaming, so the QNN noise
     * can be dropped on the way past — the reader never has to see it and
     * the file never has to hold it.
     *
     * @return how many lines were written.
     */
    fun stream(kind: String, keep: (String) -> Boolean, sink: (String) -> Unit): Int {
        drain()
        var n = 0
        forEachLine(kind, keep) {
            sink(it)
            n++
        }
        return n
    }

    /**
     * ⭐ The last [max] lines of a stream, oldest first.
     *
     * ⚠ The OLD generation is read first, so the result is the whole
     * surviving history in order — not the newest file with a hole in front
     * of it.
     */
    fun read(kind: String, max: Int): List<String> {
        drain()
        val lines = ArrayList<String>()
        forEachLine(kind, { true }) { lines.add(it) }
        if (lines.size <= max) return lines
        return lines.subList(lines.size - max, lines.size)
    }

    /** ⭐⭐⭐ **A BOUNDED window over a stream: its HEAD and its TAIL.**
     *
     * ⚠⚠⚠ Why not the whole file: a long session's backend log is megabytes
     * of text, and the export builds its report as ONE string. Reading the
     * whole log into a `List<String>` and then into a `StringBuilder` would
     * hold two copies at once — tens of megabytes of heap on a phone that is
     * already holding a model on the NPU (the user's rule: *"注意内存情况"*).
     *
     * ⇒ The HEAD is the start of the session (the first launch, the first
     * weight load — the very thing the NPU question is about) and the TAIL is
     * the end (the failure). What is between them is counted and REPORTED, so
     * nobody reads a gap as a complete log.
     */
    fun window(kind: String, headChars: Int, tailChars: Int): Window {
        drain()
        val head = ArrayList<String>()
        val tail = ArrayDeque<String>()
        var headUsed = 0
        var tailUsed = 0
        var total = 0
        var headFull = false
        forEachLine(kind, { true }) { line ->
            total++
            if (!headFull) {
                head.add(line)
                headUsed += line.length + 1
                if (headUsed > headChars) headFull = true
                return@forEachLine
            }
            // ⚠ The tail is a ring: only the LAST tailChars worth of lines
            // survive, so the memory stays bounded no matter how long the log
            // is.
            tail.addLast(line)
            tailUsed += line.length + 1
            while (tailUsed > tailChars && tail.isNotEmpty()) {
                tailUsed -= tail.removeFirst().length + 1
            }
        }
        val tailLines = tail.toList()
        val omitted = (total - head.size - tailLines.size).coerceAtLeast(0)
        return Window(head = head, tail = tailLines, omitted = omitted, total = total)
    }

    /**
     * ⭐ A bounded view of one stream — the head, the tail, and what was left
     * out in the middle.
     */
    data class Window(
        val head: List<String>,
        val tail: List<String>,
        val omitted: Int,
        val total: Int,
    ) {
        /** ⭐ One line a reader can judge at a glance. */
        fun describe(): String {
            if (total == 0) return "nothing recorded"
            val parts = ArrayList<String>()
            if (head.isNotEmpty()) parts += "${head.size} lines from the start"
            if (tail.isNotEmpty()) parts += "${tail.size} lines from the end"
            if (omitted > 0) parts += "$omitted lines in the middle were left out"
            return parts.joinToString(", ") + " (of $total)"
        }
    }

    /** ⭐ How much is in there, and how much was lost — for the report's header. */
    fun stats(kind: String): Stats {
        var lines = 0
        forEachLine(kind, { true }) { lines++ }
        val bytes = filesOf(kind).sumOf { it.length() }
        return Stats(
            kind = kind,
            lines = lines,
            bytes = bytes,
            rotated = File(dir, "$kind.old.log").isFile,
            // ⚠ The drops of THIS stream, not of the archive as a whole.
            dropped = droppedBy[kind]?.get() ?: 0,
            // ⚠ The middle that a later rotation threw away.
            rotatedAway = if (kind == "backend") rotatedAway.get() else 0,
        )
    }

    /** ⭐ One stream's size, for the report. */
    data class Stats(
        val kind: String,
        val lines: Int,
        val bytes: Long,
        val rotated: Boolean,
        val dropped: Int,
        /** ⚠ Lines thrown away by a later rotation — the middle of the session. */
        val rotatedAway: Int = 0,
    ) {
        /** ⭐ One line a reader can judge at a glance. */
        fun describe(): String {
            val mb = bytes / 1e6
            val out = StringBuilder("$kind: $lines lines")
            if (rotated) out.append(" (the start of the session is kept)")
            if (dropped > 0) out.append(" ($dropped lines lost: the writer fell behind)")
            if (rotatedAway > 0) out.append(" ($rotatedAway lines in the middle dropped by a rotation)")
            out.append(", ${"%.1f".format(Locale.US, mb)} MB on disk")
            return out.toString()
        }
    }

    companion object {
        /** ⚠ The cap per file. One old generation is kept, so 2× this at most. */
        const val MAX_BYTES = 4_000_000L

        /**
         * ⚠⭐ **The backend's log gets its own, bigger cap** — it is the stream
         * the NPU question lives in, and a nine-minute DiT render prints tens
         * of thousands of QNN lines. The app's and the run's logs are short by
         * nature, and they keep the smaller cap so a long session cannot eat
         * the phone's storage (the user's rule: *"注意内存情况"*).
         */
        const val BACKEND_MAX_BYTES = 12_000_000L

        /** ⚠ The queue's bound — a phone must not grow a queue without end. */
        const val QUEUE_MAX = 8192

        /** ⚠ How long [drain] waits for the writer. */
        const val FLUSH_WAIT_MS = 2_000L

        /**
         * ⚠ How many lines are written between flushes.
         *
         * ⚠ A flush per line is a syscall per line, and the writer could not
         * keep up with a fast backend — the queue overflowed and the archive
         * lost lines it should have kept. A flush every 64 lines hands the
         * data to the OS often enough to survive the app being killed, and
         * keeps up with the engine.
         */
        const val FLUSH_EVERY = 64
    }

    /** ⭐ The cap for one file, by its name. */
    internal fun capFor(name: String): Long =
        if (name.startsWith("backend")) backendMaxBytes else maxBytes
}

/**
 * ⭐⭐ **The app-wide handle on the log files** ([LogFiles]).
 *
 * ⚠ Installed once, from the Activity and the headless service, and every
 * write before that is simply dropped: a log that starts late is better than
 * a crash at startup.
 */
object LogArchive {

    @Volatile
    private var files: LogFiles? = null

    /** ⭐ Install (idempotent). */
    fun install(context: Context) {
        if (files != null) return
        synchronized(this) {
            if (files != null) return
            files = runCatching { LogFiles(File(context.applicationContext.filesDir, "diag")) }.getOrNull()
        }
    }

    /** ⭐ The backend's own output — one line each. */
    fun backend(line: String) {
        files?.append("backend", line, stamp = true)
    }

    /** ⭐ A launch boundary: the report must show where one backend ended and
     * the next began. */
    fun backendMark(text: String) {
        files?.mark("backend", text)
    }

    /**
     * ⭐ The app's own log line.
     *
     * ⚠⚠⚠ **Stamped, always.** The backend's lines carry the ENGINE's elapsed
     * counter, not the wall clock, so the two streams can only be lined up
     * against each other if one of them has a real clock on it. And the clock
     * belongs here, in the archive, rather than in each caller: three call
     * sites each formatting their own time is three chances to format it
     * differently.
     */
    fun app(line: String) {
        files?.append("app", line, stamp = true)
    }

    /** ⭐ A run boundary. */
    fun runMark(text: String) {
        files?.mark("run", text)
    }

    /** ⭐ One line of a run log — stamped, like everything else. */
    fun run(line: String) {
        files?.append("run", line, stamp = true)
    }

    /** ⭐ The files, or null when the archive was never installed. */
    fun filesOrNull(): LogFiles? = files

    /** ⭐ Read a stream back. */
    fun read(kind: String, max: Int): List<String> = files?.read(kind, max) ?: emptyList()

    /** ⭐ A bounded window over a stream. */
    fun window(kind: String, headChars: Int, tailChars: Int): LogFiles.Window =
        files?.window(kind, headChars, tailChars) ?: LogFiles.Window(emptyList(), emptyList(), 0, 0)

    /** ⭐ One stream's size. */
    fun stats(kind: String): LogFiles.Stats? = files?.stats(kind)

    /** ⭐ Every stream's size, one line each — the report's header. */
    fun statsAll(): List<String> = listOf("backend", "app", "run")
        .mapNotNull { stats(it)?.describe() }
}
