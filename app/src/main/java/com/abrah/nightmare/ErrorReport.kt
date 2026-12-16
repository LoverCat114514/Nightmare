package com.abrah.nightmare

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * ⭐⭐⭐ **What a person sends us when something failed** — the text behind the
 * share icon on an [com.abrah.nightmare.ui.ErrorNotice].
 *
 * ⚠⚠⚠ Reported 2026-10-01: four failures from users' phones (FLUX.2 9B and Z-Image
 * imports, a Krea `dit.gguf` swap, an SDXL checkpoint) arrived as screenshots of
 * one red line, `generate failed http -1 — EOFException: no message`. The
 * backend had written why in its own log, which never leaves the phone. ⇒ One
 * report, shown in full BEFORE it is shared: the message, the last recorded
 * exception's stack, the backend's log and how it exited, and the phone.
 *
 * ⚠⚠ **No prompt text** — the user's call, 2026-10-01. Reports go to strangers
 * and group chats, and a prompt can be explicit. The backend prints the prompt
 * on every request (`Req Rcvd: P:… NP:…`), so [redact] removes that AND every
 * line of every prompt on the canvas wherever else it turns up.
 *
 * ⚠ Everything but [build] is pure, so `ErrorReportTest` reaches it on the JVM.
 */
object ErrorReport {

    /** The newest exception anything [record]ed, with when. */
    data class Failure(val atMs: Long, val trace: String)

    @Volatile
    var last: Failure? = null
        private set

    /**
     * ⭐ Call where a failure is CAUGHT and turned into a message — the message
     * survives to the screen, the stack does not, unless it is kept here.
     */
    fun record(t: Throwable) {
        last = Failure(System.currentTimeMillis(), t.stackTraceToString().take(TRACE_MAX))
    }

    private const val TRACE_MAX = 16_000
    private const val PROMPT = "[prompt removed]"

    /** Everything the text is made of — gathered by [build], rendered by [render]. */
    data class Facts(
        val message: String,
        val nowMs: Long,
        val version: String,
        val device: String,
        val android: String,
        val chip: String,
        val ramTotal: Long,
        val ramAvailable: Long,
        val storageFree: Long,
        val model: String?,
        val modelFiles: List<Pair<String, Long>>,
        val backendRunning: Boolean,
        val backendExit: BackendProcess.Exit?,
        val backendTail: List<String>,
        val appLog: List<String>,
        val failure: Failure?,
        /**
         * ⭐ The QNN runtime folder (`filesDir/qnnruntime`), name and size, when the backend failed in QNN: a v85
         * phone runs QAIRT 2.51's core libraries over 2.50's, and two SM8975 reports (`Failed to load skel, 1002`)
         * said nothing about which files the DSP was handed (`docs/DEVICES.md` §4b).
         */
        val qnnRuntime: List<Pair<String, Long>> = emptyList(),
        /**
         * ⭐⭐⭐ **The structured diagnostic timeline** ([DiagLog]).
         *
         * ⚠⚠⚠ Why the report needed it (the user, 2026-12-09): *"the exported
         * log is still not enough. Plenty of places cannot be judged quickly —
         * the NPU weight-loading problem this time, for one."* The backend's
         * tail, the app's log and the run log are all CHRONOLOGICAL PROSE: a
         * reader has to reconstruct "was the backend restarted? were the
         * weights loaded again? who stopped it and why?" by reading lines and
         * hoping. ⇒ A second, structured record: one row per FACT, with the
         * numbers each decision was made from.
         *
         * ⚠ A DEFAULT, so every existing [Facts] construction (the tests)
         * still compiles and an old caller gets an empty timeline rather than
         * a crash.
         */
        val diagSummary: List<String> = emptyList(),
        val diagTimeline: List<String> = emptyList(),
        /**
         * ⭐⭐⭐ **The archived logs, whole** ([LogArchive]) — the backend's
         * output, the app's own lines and every run's log, read back from
         * the disk instead of from the in-memory windows.
         *
         * ⚠⚠⚠ Why this field exists (the user, 2026-12-09): *"the exported
         * log is still not enough. Plenty of places cannot be judged quickly —
         * the NPU weight-loading problem this time, for one."* The old report
         * carried the backend's last 400 lines, the app's last 80 and ONE
         * run's log: three windows, each small enough to lose the answer. The
         * first weight load of the session can be thousands of lines before
         * the failure — so it was never in the report.
         *
         * ⚠ A DEFAULT, so the tests and any old caller still compile.
         */
        val archiveBackend: LogFiles.Window = LogFiles.Window(emptyList(), emptyList(), 0, 0),
        val archiveApp: LogFiles.Window = LogFiles.Window(emptyList(), emptyList(), 0, 0),
        val archiveRun: LogFiles.Window = LogFiles.Window(emptyList(), emptyList(), 0, 0),
        /** ⭐ The archive's sizes, one line each — the report's own header. */
        val archiveStats: List<String> = emptyList(),
    )

    /**
     * ⭐⭐ Strip the prompt out of one log line.
     *
     * ⚠ Two passes, because neither alone is enough: the backend's request line
     * is recognisable but a prompt with a newline in it spills onto lines that
     * are not, and the canvas's prompts are known but the backend may have
     * received an older one. Fragments under 4 characters are left alone —
     * redacting "a" would shred every line.
     */
    fun redact(line: String, prompts: Collection<String>): String {
        var out = line
        val req = out.indexOf("Req Rcvd: P:")
        if (req >= 0) {
            val head = out.substring(0, req) + "Req Rcvd: P:$PROMPT NP:$PROMPT"
            val rest = Regex(""" S:-?\d""").find(out, req)
            out = if (rest != null) head + out.substring(rest.range.first) else head
        }
        out = redactTokens(out)
        val pieces = prompts.flatMap { p -> listOf(p.trim()) + p.lines().map { it.trim() } }
            .filter { it.length >= 4 }
            .distinct()
            .sortedByDescending { it.length }
        for (piece in pieces) {
            out = if (piece.length < CLIP_SEED) out.replace(piece, PROMPT) else redactClipped(out, piece)
        }
        return out
    }

    /**
     * ⭐⭐ The engine's tokenizer lines (GitHub #88): `split prompt "…" to 89 tokens ["1", "Ġgirl", …]`, the T5 form with
     * no count, and `parse '…' to [['…', 1], ]`. Replacing the prompt left the token list, and byte-level BPE tokens ARE
     * the text, so a report people are asked to post publicly carried the prompt verbatim. ⇒ Everything after the
     * marker goes, known prompt or not; the count stays. ⚠ The spill-over forms are for a prompt with a newline in it,
     * whose tail lands on a line of its own.
     */
    private fun redactTokens(line: String): String {
        TOKENIZER_LINE.find(line)?.let { m ->
            val count = TOKEN_COUNT.findAll(m.value).lastOrNull()?.groupValues?.get(1)
            return line.substring(0, m.range.first) + m.groupValues[1] + " " + PROMPT + (count?.let { " to $it tokens $TOKENS" } ?: " $TOKENS")
        }
        return TOKEN_SPILL.replace(line) { it.groupValues[1] + it.groupValues[2] + TOKENS }
    }

    private const val TOKENS = "[***]"
    private val TOKENIZER_LINE = Regex("""(split prompt|[ch]pp:\d+\s+- parse) ["'].*""")
    private val TOKEN_COUNT = Regex(""" to (\d+) tokens """)
    private val TOKEN_SPILL = Regex("""( to (?:\d+ )?tokens )\[.*|( to )\[\[.*""")

    /** A prompt's first this-many characters identify it in a clipped preview. */
    private const val CLIP_SEED = 12

    /**
     * ⚠⚠ The run log shows a prompt CLIPPED (`一张充满生活电影感的…`), which an
     * exact match never finds. ⇒ Anchor on the first [CLIP_SEED] characters,
     * then take as much of the prompt as matches, and the ellipsis after it.
     */
    private fun redactClipped(line: String, piece: String): String {
        val seed = piece.take(CLIP_SEED)
        val sb = StringBuilder()
        var from = 0
        while (true) {
            val at = line.indexOf(seed, from)
            if (at < 0) break
            var end = at
            while (end < line.length && end - at < piece.length && line[end] == piece[end - at]) end++
            if (end < line.length && line[end] == '…') end++
            sb.append(line, from, at).append(PROMPT)
            from = end
        }
        return sb.append(line, from, line.length).toString()
    }

    /**
     * ⚠ The QNN runtime narrates every context it opens — `QnnDsp <I>` lines,
     * power-config chatter and blank lines — ~85% of a 400-line log, the same
     * on every launch (a user's report, 2026-10-01). Its `<W>`/`<E>` lines and
     * everything the engine says stay.
     */
    internal fun routine(line: String): Boolean {
        val t = line.trim()
        // ⚠ Except an `<I>` line naming a VERSION, a skel or stub, or a library: what loaded is the evidence a
        // QNN failure needs, and it was all being left out (the SM8975 report, 2026-10-23).
        if ("QnnDsp <I>" in t && KEEP_INFO.any { it in t }) return false
        return t.isEmpty() || "QnnDsp <I>" in t || "htpPerfInfrastructure" in t ||
            "m_CFBCallbackInfoObj" in t || "setInferenceBufferForHtpExtensionSkel" in t
    }

    private val KEEP_INFO = listOf("ersion", "kel", "tub", ".so", "rch", "SoC", "soc")

    private fun gb(bytes: Long) = if (bytes <= 0) "?" else String.format(Locale.US, "%.2f GB", bytes / 1e9)

    private fun mb(bytes: Long) = String.format(Locale.US, "%.1f MB", bytes / 1e6)

    /** ⭐ The report's text — what the dialog shows and what Share sends, byte for byte. */
    fun render(f: Facts, prompts: Collection<String>): String {
        val sb = StringBuilder()
        writeReport(sb, f, prompts, archiveWindows = true)
        return sb.toString()
    }

    /**
     * ⭐⭐⭐ **The report, written into a sink** — so the export can put the
     * WHOLE log into a FILE without ever holding it in memory.
     *
     * ⚠⚠⚠ Why this exists (the user, 2026-12-09): *"the exported log is still
     * not enough. Plenty of places cannot be judged quickly — the NPU
     * weight-loading problem this time, for one."* The exported report carried
     * the backend's last **400** lines, the app's last **80** and **one**
     * run's log. The session's FIRST weight load — the very thing the NPU
     * question is about — can be thousands of lines before the failure, so it
     * was never in the file.
     *
     * ⇒ The export writes the whole archive to the file, line by line, and
     * the phone's heap never sees more than one line at a time (the user's
     * rule: *"注意内存情况…可能会导致手机卡死"*).
     */
    private fun writeReport(
        out: Appendable,
        f: Facts,
        prompts: Collection<String>,
        /** ⚠ The in-dialog report shows a BOUNDED window; the file gets all of it. */
        archiveWindows: Boolean,
        /**
         * ⚠ The in-memory windows (the backend's last 400 lines, the app's last
         * 200) are in the dialog's report. In the EXPORT they would be a copy of
         * what the archive below already holds, in full — so they are left out
         * and the file does not carry the same lines twice.
         */
        inlineWindows: Boolean = true,
    ) {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        out.appendLine("Nightmare error report")
        out.appendLine("time: ${time.format(Date(f.nowMs))}")
        out.appendLine()
        out.appendLine("error: ${redact(f.message, prompts)}")
        out.appendLine()
        out.appendLine("app: ${f.version}")
        out.appendLine("phone: ${f.device} · Android ${f.android}")
        out.appendLine("chip: ${f.chip}")
        out.appendLine("RAM: ${gb(f.ramTotal)} total, ${gb(f.ramAvailable)} available now")
        out.appendLine("storage free: ${gb(f.storageFree)}")
        out.appendLine("model: ${f.model ?: "none"}")
        f.modelFiles.forEach { (name, bytes) -> out.appendLine("  $name  ${mb(bytes)}") }
        if (f.qnnRuntime.isNotEmpty()) {
            out.appendLine("qnn runtime:")
            f.qnnRuntime.forEach { (name, bytes) -> out.appendLine("  $name  ${mb(bytes)}") }
        }
        if (f.archiveStats.isNotEmpty()) {
            out.appendLine()
            out.appendLine("archived logs:")
            f.archiveStats.forEach { out.appendLine("  $it") }
        }
        out.appendLine()
        out.append("backend: ").appendLine(
            when {
                f.backendRunning -> "running"
                f.backendExit == null -> "not started"
                else -> {
                    val e = f.backendExit
                    val ago = (f.nowMs - e.atMs) / 1000
                    "exited ${e.code} ${ago}s ago" +
                        (if (e.byApp) " (stopped by the app)" else "") +
                        (BackendProcess.exitMeaning(e)?.let { ". $it" } ?: "")
                }
            },
        )
        f.failure?.let {
            out.appendLine()
            out.appendLine("last recorded exception (${time.format(Date(it.atMs))}):")
            out.appendLine(redact(it.trace, prompts).trimEnd())
        }
        if (inlineWindows && f.backendTail.isNotEmpty()) {
            val kept = f.backendTail.filterNot(::routine)
            out.appendLine()
            out.appendLine(
                "backend log (oldest first, ${kept.size} lines" +
                    (f.backendTail.size - kept.size).let { if (it > 0) "; $it routine QNN lines left out" else "" } +
                    "):",
            )
            kept.forEach { out.appendLine(redact(it, prompts)) }
        }
        if (inlineWindows && f.appLog.isNotEmpty()) {
            out.appendLine()
            out.appendLine("app log (oldest first):")
            f.appLog.forEach { out.appendLine(redact(it, prompts)) }
        }
        // ⭐⭐⭐ **The diagnostic timeline — the section that answers the
        // questions the prose cannot.** It goes LAST so a reader who wants
        // the facts scrolls straight to it, and it is BEFORE nothing else
        // because the prose above it is the raw material.
        if (f.diagSummary.isNotEmpty() || f.diagTimeline.isNotEmpty()) {
            out.appendLine()
            out.appendLine("diagnostic summary:")
            f.diagSummary.forEach { out.appendLine(redact(it, prompts)) }
            if (f.diagTimeline.isNotEmpty()) {
                out.appendLine()
                out.appendLine("diagnostic timeline (${f.diagTimeline.size} facts):")
                f.diagTimeline.forEach { out.appendLine(redact(it, prompts)) }
            }
        }
        // ⭐⭐⭐ **The archive's BOUNDED windows** — what the dialog shows. The
        // export writes the whole thing instead; these sections are what a
        // reader sees on the phone without sharing anything.
        if (archiveWindows) {
            writeWindow(out, "backend log (archived)", f.archiveBackend, prompts)
            writeWindow(out, "app log (archived)", f.archiveApp, prompts)
            writeWindow(out, "run log (archived, every run of this session)", f.archiveRun, prompts)
        }
    }

    /** ⭐ One archive window, written out — the head, the tail and the gap. */
    private fun writeWindow(
        out: Appendable,
        title: String,
        w: LogFiles.Window,
        prompts: Collection<String>,
    ) {
        if (w.total == 0) return
        out.appendLine()
        out.appendLine("$title — ${w.describe()}:")
        w.head.forEach { out.appendLine(redact(it, prompts)) }
        if (w.omitted > 0) {
            out.appendLine("--- $w.omitted lines in the middle are not shown here; the exported file has them ---")
        }
        w.tail.forEach { out.appendLine(redact(it, prompts)) }
    }

    /** `MemAvailable` from `/proc/meminfo`; 0 when unreadable. */
    internal fun availableRamBytes(): Long = runCatching {
        File("/proc/meminfo").useLines { lines ->
            lines.first { it.startsWith("MemAvailable:") }.filter { it.isDigit() }.toLong() * 1024L
        }
    }.getOrDefault(0L)

    /**
     * ⭐ Gather and render. [appLog] is the run bar's own log, oldest first;
     * [prompts] every prompt on the canvas, which is what [redact] removes.
     */
    fun build(
        context: Context,
        message: String,
        appLog: List<String>,
        prompts: Collection<String>,
    ): String = render(gather(context, message, appLog, withWindows = true), prompts)

    /**
     * ⭐⭐⭐ **Gather the facts** — everything the report is made of.
     *
     * ⚠ One place, so the on-screen report and the exported file can never
     * disagree about what happened (the user, 2026-12-09: *"导出的日志数据
     * 还是不够用"* — an export that differs from what was on screen is
     * exactly the kind of gap that hides a bug).
     *
     * @param withWindows whether to read the archive's head/tail windows. The
     *   EXPORT does not need them — it streams the whole archive below — and
     *   each window is a full scan of a multi-megabyte file, so the export
     *   skips the work it would throw away.
     */
    private fun gather(
        context: Context,
        message: String,
        appLog: List<String>,
        withWindows: Boolean,
    ): Facts {
        val caps = DeviceProbe.caps()
        // ⚠⚠ The model the backend last ran, not the app-wide selection: each node runs its own, and
        // two reports of a Klein and a Qwen failure both named Krea 2, the selection (GitHub #35).
        val modelId = BackendProcess.lastModelId ?: runCatching { SelectedModel.id }.getOrNull()
        val spec = modelId?.let { ModelCatalog.byId(it) }
        val files = spec?.let { s ->
            runCatching {
                s.dir(context).listFiles().orEmpty()
                    .filter { it.isFile }
                    .sortedByDescending { it.length() }
                    .take(16)
                    .map { it.name to it.length() }
            }.getOrNull()
        }.orEmpty()
        return Facts(
            message = message,
            nowMs = System.currentTimeMillis(),
            version = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            device = "${Build.MANUFACTURER} ${Build.MODEL}",
            android = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            // ⚠ Not "HTP v68 (from the chip table)" on a chip with no Hexagon at all (GitHub #92).
            chip = if (!caps.qualcomm) "${caps.soc.ifBlank { Build.HARDWARE }} · not a Snapdragon, no Hexagon NPU" else "${caps.soc.ifBlank { Build.HARDWARE }} · HTP v${caps.arch}" +
                when {
                    caps.measured -> " (measured)"
                    // ⭐ [DeviceProbe.learnPackFallback]: the guessed v85 runtime would not load here.
                    DeviceProbe.packFallback != null -> " (the v85 runtime would not load; running as v${caps.arch})"
                    caps.known -> " (from the chip table)"
                    else -> " (unknown chip, the floor)"
                } + " · VTCM ${caps.vtcmMb} MB" +
                // ⭐ The engine's own reading of the NPU, when a DiT launch has printed it ([BackendProcess.engineNpu]).
                BackendProcess.engineNpu.let { e ->
                    if (e.isEmpty()) "" else " · engine says ${listOfNotNull(e["arch"], e["hwinfo"], e["hmx"]).joinToString(", ")}"
                } +
                // ⭐ The budget this phone's NPU taught us (GitHub #97), so a report shows why its DiT streams.
                (DeviceProbe.ditMapCap?.let { " · NPU budget learned: $it GiB" } ?: ""),
            ramTotal = DeviceProbe.totalRamBytes(),
            ramAvailable = availableRamBytes(),
            storageFree = runCatching { ModelStorage.root(context).usableSpace }.getOrDefault(0L),
            model = spec?.let { "${it.label} [${it.id}] · ${it.family} · ${it.backendType}" } ?: modelId,
            modelFiles = files,
            backendRunning = BackendProcess.isRunning,
            backendExit = BackendProcess.lastExit,
            backendTail = BackendProcess.tail() + (if (BackendProcess.launchedHexAnima) HexAnima.runnerLogs(context) else emptyList()),
            appLog = appLog,
            failure = last,
            qnnRuntime = if (BackendProcess.tail().none { "QnnDsp <E>" in it }) emptyList() else runCatching {
                BackendProcess.runtimeDir(context).listFiles().orEmpty().filter { it.isFile }
                    .sortedBy { it.name }.map { it.name to it.length() }
            }.getOrDefault(emptyList()),
            // ⭐⭐⭐ The structured facts. ⠀ The engine's stage totals are
            // flushed FIRST, so the last request's numbers are in the report
            // even when nothing else happened afterwards.
            diagSummary = runCatching {
                EngineTrace.flush()
                DiagLog.summary()
            }.getOrDefault(emptyList()),
            diagTimeline = runCatching { DiagLog.renderLines() }.getOrDefault(emptyList()),
            // ⭐⭐⭐ The archive's windows — what the on-screen dialog shows.
            archiveBackend = if (withWindows) LogArchive.window("backend", DIALOG_HEAD_CHARS, DIALOG_TAIL_CHARS) else LogFiles.Window(emptyList(), emptyList(), 0, 0),
            archiveApp = if (withWindows) LogArchive.window("app", DIALOG_HEAD_CHARS, DIALOG_TAIL_CHARS) else LogFiles.Window(emptyList(), emptyList(), 0, 0),
            archiveRun = if (withWindows) LogArchive.window("run", DIALOG_HEAD_CHARS, DIALOG_TAIL_CHARS) else LogFiles.Window(emptyList(), emptyList(), 0, 0),
            archiveStats = LogArchive.statsAll(),
        )
    }

    /**
     * ⭐⭐⭐ **The report, written into a FILE — with the WHOLE archive.**
     *
     * ⚠⚠⚠ This is what "export log" now produces (the user, 2026-12-09:
     * *"导出的日志数据还是不够用，很多地方没法快速判断问题"*). The old export
     * was a `String` holding the last 400 backend lines, the last 80 app
     * lines and one run's log. This one streams every archived line into the
     * file, so:
     *
     * - the session's FIRST weight load is in the file, not just the last
     *   render's;
     * - every run of the session is in the file, not just the last one;
     * - the phone's heap holds ONE line at a time.
     *
     * ⚠ The QNN routine chatter is still filtered out — it is ~85% of a
     * backend log and says nothing (the user's call, 2026-10-01) — but every
     * line that says ANYTHING is kept, including the ones that scrolled out
     * of the 400-line window.
     */
    fun writeTo(
        context: Context,
        file: File,
        message: String,
        appLog: List<String>,
        prompts: Collection<String>,
    ) {
        val facts = gather(context, message, appLog, withWindows = false)
        // ⚠⚠⚠ UTF-8, always: the report is read on somebody else's machine,
        // and the default charset is the phone's locale. A Chinese line that
        // arrives as mojibake is a line nobody can read.
        java.io.OutputStreamWriter(
            java.io.FileOutputStream(file, false),
            Charsets.UTF_8,
        ).use { w ->
            // ⭐⭐⭐ The archive FIRST: if it is there, it IS the log, and the
            // in-memory windows below would be the same lines twice.
            val archive = LogArchive.filesOrNull()
            writeReport(
                w, facts, prompts,
                archiveWindows = false,
                inlineWindows = archive == null,
            )
            if (archive != null) {
                w.appendLine()
                w.appendLine("=== archived backend log (every line of this session) ===")
                archive.stream("backend", { !routine(it) }) { w.appendLine(redact(it, prompts)) }
                w.appendLine()
                w.appendLine("=== archived app log (every line of this session) ===")
                archive.stream("app", { true }) { w.appendLine(redact(it, prompts)) }
                w.appendLine()
                w.appendLine("=== archived run log (every run of this session) ===")
                archive.stream("run", { true }) { w.appendLine(redact(it, prompts)) }
            }
        }
    }

    /** ⭐ How much of a stream the on-screen dialog shows. */
    private const val DIALOG_HEAD_CHARS = 16_000
    private const val DIALOG_TAIL_CHARS = 16_000
}
