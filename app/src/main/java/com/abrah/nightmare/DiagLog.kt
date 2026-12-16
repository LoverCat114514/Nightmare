package com.abrah.nightmare

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * ⭐⭐⭐ **The structured diagnostic timeline** — what the exported log was
 * missing.
 *
 * ⚠⚠⚠ Why this exists (the user's own words, 2026-12-09): *"the exported log
 * is still not enough. Plenty of places cannot be judged quickly — the NPU
 * weight-loading problem this time, for one."* The old export carried the
 * backend's last 400 lines, the app's last 80 lines and the run log. All three
 * are **chronological prose**: the reader has to reconstruct "was the backend
 * restarted? was the weight loaded again? who stopped it and why?" by reading
 * lines and hoping.
 *
 * ⇒ A second, **structured** record, with one row per FACT and no prose:
 * every launch, every render, every stop (with its reason), every residency
 * decision (with the numbers it was made from), and the engine's own
 * weight-load / weight-release lines turned into rows.
 *
 * ⚠ **The prompt NEVER goes in here.** A report is sent to strangers; the
 * backend's own log already prints the prompt on every request and
 * [ErrorReport.redact] removes it there. This object never sees a prompt at
 * all — [render] has nothing to remove — and it is why the rows below carry a
 * model id, a seed and a size, never the words.
 *
 * ⚠ **Separate buffers, separate caps.** The backend's log holds 400 lines and
 * the app's 200; a nine-minute render fills both with QNN chatter and the
 * facts that matter scroll away. This one keeps [MAX_EVENTS] rows and only
 * facts.
 */
object DiagLog {

    /** One row: when, what, and the fields that make the "what" unambiguous. */
    data class Event(val atMs: Long, val tag: String, val fields: Map<String, String>)

    // ---- the tags, in one place so the summary can count them -------------

    const val TAG_LAUNCH_BEGIN = "launch.begin"
    const val TAG_LAUNCH_ENV = "launch.env"
    const val TAG_LAUNCH_SPAWNED = "launch.spawned"
    const val TAG_LAUNCH_READY = "launch.ready"
    const val TAG_LAUNCH_FAILED = "launch.failed"
    const val TAG_ENSURE = "backend.ensure"
    const val TAG_STOP = "backend.stop"
    const val TAG_RENDER_BEGIN = "render.begin"
    const val TAG_RENDER_END = "render.end"
    const val TAG_RELEASE = "release.decision"
    const val TAG_ENGINE_INIT = "engine.init"
    const val TAG_ENGINE_WEIGHT = "engine.weight"
    const val TAG_ENGINE_PHASE = "engine.phase"
    const val TAG_ENGINE_STAGES = "engine.stages"
    const val TAG_ENGINE_ERROR = "engine.error"

    /**
     * ⭐ A LoRA that could not be prepared for the engine (audit P2-2).
     *
     * ⚠⚠ The kohya rename used to fail silently: its error was swallowed and the count came back as
     * `0`, which reads exactly like "there was nothing to rename". ⇒ A LoRA that did NOT bind looked
     * like a LoRA that was not asked for — and the user saw "the LoRA does nothing" with no reason.
     * ⇒ Every failure is recorded here, with the reason, so the report says WHY.
     */
    const val TAG_LORA = "lora.prepare"

    /** ⭐ How many rows are kept. A long session must not lose the launch that started it. */
    private const val MAX_EVENTS = 1200

    private val events = ArrayDeque<Event>()

    /** When the app started — every row's `+Nms` is measured from here. */
    private val startedAtMs = System.currentTimeMillis()

    // ---- the engine's own switches: can it even read them? ---------------

    /**
     * ⚠ The engine's switches this app sets — the union over BOTH binaries.
     *
     * ⚠⚠⚠ MEASURED 2026-12-09 on the two binaries a phone runs:
     *
     * | switch | `libdit_engine.so` (56 MB, downloaded) | `libstable_diffusion_core.so` (11 MB, packaged) |
     * |---|---|---|
     * | `NM_KEEP_RUNNERS` | **yes** | no |
     * | `NM_SPECTRUM` | **yes** | no |
     * | `NM_DIT_FLOW_SHIFT`, `DIT_MAX_VRAM`, `GGML_HEXAGON_*` | yes | no |
     * | `NM_DIT_BACKEND`, `NM_DIT_THREADS`, `NM_REF_CAP_PIXELS`, `NM_VAE_TILE_LATENT`, `NM_DIT_NATIVE_EDIT`, `NM_DIT_LORA_MODE`, `NM_DIT_TAESD`, `NM_DIT_VAE_DIRECT`, `NM_BACKEND_TOKEN` | no | yes |
     * | `NM_H3_CLIPPROJ` | yes | yes |
     *
     * ⇒ `NM_KEEP_RUNNERS` lives in the **DiT engine** (the patch `dit/095`
     * edits `src/core/ggml_runner.cpp`, which is the engine's code), NOT in
     * the packaged backend. ⚠ Scanning only the packaged binary would have
     * said "the switch does not exist" — a wrong answer, and the kind of
     * wrong answer that sends a reader after a bug that is not there.
     */
    val KNOWN_ENGINE_ENV = listOf(
        "NM_KEEP_RUNNERS",
        "NM_SPECTRUM",
        "NM_DIT_BACKEND",
        "NM_DIT_THREADS",
        "NM_REF_CAP_PIXELS",
        "NM_VAE_TILE_LATENT",
        "NM_DIT_NATIVE_EDIT",
        "NM_DIT_LORA_MODE",
        "NM_DIT_TAESD",
        "NM_DIT_VAE_DIRECT",
        "NM_H3_CLIPPROJ",
        "NM_BACKEND_TOKEN",
        "NM_DIT_FLOW_SHIFT",
        "NM_DIT_CLIP_L",
        "DIT_MAX_VRAM",
        "GGML_HEXAGON_ARCH",
        "GGML_HEXAGON_NHVX",
        "GGML_HEXAGON_NHMX",
        "GGML_HEXAGON_OPFUSION",
        "GGML_HEXAGON_OPFILTER",
        "NM_WAN_HIGH_NOISE_MODEL",
        "NM_WAN_HIGH_LORA",
        "NM_WAN_LOW_LORA",
        "NM_WAN_MOE_BOUNDARY",
    )

    /**
     * ⭐⭐⭐ **The one fact about `NM_KEEP_RUNNERS` the app CANNOT see on its
     * own: whether the engine on THIS phone reads it at all.**
     *
     * ⚠⚠⚠ **WHICH BINARY MATTERS, and it is NOT the packaged one.** The
     * switch is implemented by the patch `dit/095`, which edits
     * `src/core/ggml_runner.cpp` — and `ggml_runner.cpp` belongs to the **DiT
     * engine** (`libdit_engine.so`), NOT to the packaged backend
     * (`libstable_diffusion_core.so`). The packaged binary holds no
     * `GGMLRunner`/`StableDiffusionGGML` symbol at all; it only *references*
     * `libdit_engine.so` (through `dit_engine_get_api`).
     *
     * ⚠ The DiT engine is DOWNLOADED and its version depends on the release
     * the phone fetched, and the switch is in a **spike** patch upstream
     * (`backend-patches/dit/095-keep-runners-spike.sdcpp.patch`) — so
     * whether the switch is live is a **per-phone, per-engine-version** fact
     * and must be measured, never assumed from the app's side.
     *
     * ⚠⚠⚠ **A STATIC fact about a binary, not a runtime one.** A report must
     * not claim the switch is dead on a phone whose engine differs — so it
     * is measured ON THE PHONE, by reading the binaries the phone actually
     * has, and it is reported as "this engine's binary contains / does not
     * contain the name", never as a conclusion about behaviour.
     *
     * ⚠ The read happens ONCE and is cached. The engine is ~56 MB and the
     * phone's RAM is the scarce resource, so the scan is **streamed in
     * chunks** and never holds the whole file: it looks for the names in
     * turn, over a sliding window.
     */
    @Volatile
    private var engineEnvScan: List<String>? = null

    /**
     * ⚠ Every switch name found in EITHER binary on this phone.
     *
     * ⚠ The two binaries split the switches between them (see
     * [KNOWN_ENGINE_ENV]'s table), so "can any code on this phone read this
     * name?" is a question about **both**.
     */
    @Volatile
    private var readableEnvScan: Set<String>? = null

    /**
     * ⭐ Which of the engine's switches the **DiT engine on this phone** can
     * read — the binary where `ggml_runner.cpp` lives, and so where
     * `NM_KEEP_RUNNERS` lives.
     *
     * @return the names found in the DiT engine's bytes; **null** when the
     *   scan could not run (file missing, unreadable) — which is NOT the
     *   same as "it reads none", and the caller must say "unknown" then.
     */
    fun ditEngineReads(context: android.content.Context): List<String>? {
        engineEnvScan?.let { return it }
        val engine = runCatching { DitEngine.file(context) }.getOrNull()
        if (engine == null || !engine.isFile || !engine.canRead()) return null
        val found = runCatching { scanFileFor(engine, KNOWN_ENGINE_ENV) }.getOrNull() ?: return null
        engineEnvScan = found
        return found
    }

    /**
     * ⭐⭐⭐ **Every switch name ANY binary on this phone can read** — the
     * engine's and the packaged backend's together.
     *
     * ⚠ This is what answers "the app set it — did anything read it?". A
     * name that is in neither binary is a switch that **nobody** on this
     * phone can act on, and the report must say so by name.
     *
     * @return the names, or **null** when neither binary could be read.
     */
    fun readableEnvNames(context: android.content.Context): Set<String>? {
        readableEnvScan?.let { return it }
        val engine = runCatching { DitEngine.file(context) }.getOrNull()
            ?.takeIf { it.isFile && it.canRead() }
        val backend = runCatching {
            java.io.File(context.applicationInfo.nativeLibraryDir, "libstable_diffusion_core.so")
        }.getOrNull()?.takeIf { it.isFile && it.canRead() }
        if (engine == null && backend == null) return null
        val names = HashSet<String>()
        engine?.let { f -> runCatching { scanFileFor(f, KNOWN_ENGINE_ENV) }.getOrNull()?.let { names.addAll(it) } }
        backend?.let { f -> runCatching { scanFileFor(f, KNOWN_ENGINE_ENV) }.getOrNull()?.let { names.addAll(it) } }
        readableEnvScan = names
        return names
    }

    /**
     * ⭐⭐⭐ **The tri-state the report needs**: can the DiT engine on this
     * phone read `NM_KEEP_RUNNERS`?
     *
     * ⚠ "unknown" is a real third value and must never be collapsed into
     * "no": the scan can fail (engine not downloaded yet, no permission),
     * and a report that said "the engine does not read it" on a phone where
     * the scan simply failed would send the reader after a bug that is not
     * there.
     *
     * @return `"yes"`, `"no"`, or `"unknown"`.
     */
    fun engineReadsKeepRunners(context: android.content.Context): String {
        val found = ditEngineReads(context) ?: return "unknown"
        return if (found.contains("NM_KEEP_RUNNERS")) "yes" else "no"
    }

    /**
     * ⭐ A byte-substring search over a FILE, in chunks.
     *
     * ⚠⚠⚠ Three traps this avoids:
     * 1. `ByteArray.contains(Byte)` does **NOT** do what it looks like: it
     *    takes a **single byte**, so `data.contains("NM_KEEP_RUNNERS".toByteArray())`
     *    does not compile — and a naive `indexOf(firstByte)` scan would match
     *    a stray `N` anywhere in 56 MB. This walks the needle properly.
     * 2. ⭐ The engine is ~56 MB and the phone's RAM is the scarce resource
     *    (the user's own rule: "注意内存情况…可能会导致手机卡死"). Reading it
     *    whole would cost 56 MB of heap for one answer, so the file is read
     *    in 256 KB windows with a small overlap, and only the NAMES are kept.
     * 3. ⚠⚠⚠ **One pass, not one pass per name.** Comparing every byte
     *    against every needle is 12 × 56 M comparisons in the interpreter —
     *    seconds on a phone, and this runs at launch. Instead the window is
     *    searched ONCE for the `NM_` prefix with the platform's own
     *    (native) `String.indexOf`, and the identifier after it is read out.
     */
    internal fun scanFileFor(file: java.io.File, names: List<String>): List<String> {
        val wanted = names.toHashSet()
        val found = HashSet<String>()
        val buf = ByteArray(CHUNK)
        // ⚠ The overlap must cover the longest name, or a name split across
        // two windows would be missed.
        val overlap = names.maxOf { it.length } + PREFIX.length
        var carry = ""
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                val window = carry + String(buf, 0, read, Charsets.ISO_8859_1)
                var at = window.indexOf(PREFIX)
                while (at >= 0) {
                    var end = at + PREFIX.length
                    while (end < window.length && isNameChar(window[end])) end++
                    val name = window.substring(at, end)
                    if (name in wanted) found.add(name)
                    at = window.indexOf(PREFIX, at + 1)
                }
                carry = if (window.length > overlap) window.substring(window.length - overlap) else window
            }
        }
        return names.filter { it in found }
    }

    /** ⭐ Every engine switch this app sets begins with this. */
    private const val PREFIX = "NM_"

    /** ⭐ The characters an identifier is made of. */
    private fun isNameChar(c: Char): Boolean =
        c in 'A'..'Z' || c in '0'..'9' || c == '_'

    private const val CHUNK = 1 shl 18

    /**
     * ⭐ One fact. Blank and null fields are DROPPED rather than printed empty:
     * a row that says `lora=none` is a fact, and a row that says `lora=` is
     * noise.
     */
    fun record(tag: String, vararg fields: Pair<String, Any?>) {
        val f = LinkedHashMap<String, String>(fields.size)
        for ((k, v) in fields) {
            if (v == null) continue
            val s = v.toString()
            if (s.isBlank()) continue
            f[k] = s
        }
        synchronized(events) {
            events.addLast(Event(System.currentTimeMillis(), tag, f))
            while (events.size > MAX_EVENTS) events.removeFirst()
        }
    }

    /** The whole timeline, oldest first. */
    fun snapshot(): List<Event> = synchronized(events) { events.toList() }

    fun clear() {
        synchronized(events) { events.clear() }
    }

    /** One printable line per row — the report's "diagnostic timeline" section. */
    fun renderLines(): List<String> = snapshot().map { e ->
        val t = CLOCK.format(Date(e.atMs))
        val plus = e.atMs - startedAtMs
        val head = "$t +${plus}ms ${e.tag}"
        if (e.fields.isEmpty()) head
        else head + "  " + e.fields.entries.joinToString("  ") { "${it.key}=${it.value}" }
    }

    /**
     * ⭐⭐ **The five questions, answered.** The reader should not have to
     * read a thousand rows to learn whether the backend restarted, whether the
     * weights were loaded again, who stopped it, whether the model was too
     * big, and what `NM_KEEP_RUNNERS` was.
     */
    fun summary(): List<String> {
        val evs = snapshot()
        val out = ArrayList<String>()
        if (evs.isEmpty()) return listOf("no diagnostic events recorded")

        val launches = evs.filter { it.tag == TAG_LAUNCH_BEGIN }
        val spawned = evs.filter { it.tag == TAG_LAUNCH_SPAWNED }
        val renders = evs.filter { it.tag == TAG_RENDER_BEGIN }
        val renderEnds = evs.filter { it.tag == TAG_RENDER_END }
        val stops = evs.filter { it.tag == TAG_STOP }
        val releases = evs.filter { it.tag == TAG_RELEASE }
        val weights = evs.filter { it.tag == TAG_ENGINE_WEIGHT }
        val loads = weights.filter { it.fields["event"]?.startsWith("load") == true }
        val releasesOfWeights = weights.filter { it.fields["event"]?.startsWith("release") == true }

        out += "backend launches: ${launches.size} (${launches.map { it.fields["launch"] }.filterNotNull().joinToString(", ")})"
        out += "backend instances started: ${spawned.size}"
        out += "renders: ${renders.size} begun, ${renderEnds.count { it.fields["result"] == "ok" }} finished ok, " +
            "${renderEnds.count { it.fields["result"] != "ok" }} failed"

        // ⭐ The restart count: a launch while a previous instance was up is a
        // RELAUNCH, and it is the single fact the NPU-weight question turns on.
        val relaunches = evs.count { it.tag == TAG_ENSURE && it.fields["reused"] == "false" }
        out += "backend relaunches (a render needed a different backend): $relaunches"

        // ⚠⚠⚠ `keepRunners` is on the **launch.env** row (it is an
        // ENVIRONMENT value, and launch.begin is recorded before the
        // environment exists). Reading it off launch.begin made this line
        // always say "never set" — the summary would have hidden the very
        // fact it exists to show.
        val envs = evs.filter { it.tag == TAG_LAUNCH_ENV }
        val keep = envs.mapNotNull { it.fields["keepRunners"] }.distinct()
        out += "NM_KEEP_RUNNERS seen: ${if (keep.isEmpty()) "never set" else keep.joinToString(", ")}"

        // ⭐⭐⭐ **The switch the app sets and the engine may not read.** The
        // two facts are on opposite sides of a process boundary, and only the
        // app's side was ever visible — so a report that says "NM_KEEP_RUNNERS
        // was 1" and stops there reads as "the weights were kept", which is
        // exactly the false conclusion this log exists to prevent.
        val engineCanRead = envs.mapNotNull { it.fields["engineReads"] }.distinct()
        if (keep.isNotEmpty()) {
            out += when (engineCanRead.firstOrNull()) {
                "yes" -> "the engine's binary does read NM_KEEP_RUNNERS"
                "no" -> "the engine's binary does NOT read NM_KEEP_RUNNERS: the app set it, no engine code uses it"
                else -> "whether the engine's binary reads NM_KEEP_RUNNERS: not determined"
            }
        }

        // ⭐⭐⭐ **The switches that were set and that NOTHING could read.**
        // This is the list that ends a hunt.
        val dead = envs.mapNotNull { it.fields["deadSwitches"] }.distinct().filter { it.isNotBlank() }
        if (dead.isNotEmpty()) {
            out += "switches set with NO reader in any binary on this phone: ${dead.joinToString(", ")}"
        }

        val loaded = loads.groupingBy { it.fields["what"] ?: "?" }.eachCount()
        val released = releasesOfWeights.groupingBy { it.fields["what"] ?: "?" }.eachCount()
        out += "engine weight loads: ${if (loaded.isEmpty()) "none seen" else loaded.entries.joinToString(", ") { "${it.key}=${it.value}" }}"
        out += "engine weight releases: ${if (released.isEmpty()) "none seen" else released.entries.joinToString(", ") { "${it.key}=${it.value}" }}"

        // ⭐⭐⭐ **THE ANSWER to the weight question, in one line.** If the
        // engine loaded the weights as many times as it rendered, the weights
        // were re-read every time; if it loaded them once, they stayed. The
        // old report made the reader count `[lowram] … loaded` lines in a
        // 400-line tail by eye.
        val renderCount = renders.size
        if (renderCount > 0 && loads.isNotEmpty()) {
            val loadCount = loads.size
            out += if (loadCount >= renderCount) {
                "VERDICT: the engine loaded the weights $loadCount time(s) for $renderCount render(s) — the weights were re-read on every render"
            } else {
                "VERDICT: the engine loaded the weights $loadCount time(s) for $renderCount render(s) — the weights were NOT re-read on every render"
            }
        }

        out += "backend stops: ${stops.size}"
        stops.takeLast(12).forEach { s ->
            out += "  stop ${s.fields["launch"] ?: "?"}: ${s.fields["reason"] ?: "no reason recorded"}"
        }

        out += "residency decisions: ${releases.size}"
        releases.takeLast(8).forEach { r ->
            out += "  ${r.fields["model"] ?: "?"}: ${r.fields["decision"] ?: "?"}" +
                " (bytes=${r.fields["bytes"] ?: "?"} total=${r.fields["totalMem"] ?: "?"} avail=${r.fields["availMem"] ?: "?"})"
        }
        return out
    }

    private val CLOCK = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
}

/**
 * ⭐⭐ **The engine's own lines, turned into facts.**
 *
 * ⚠⚠⚠ The engine prints what it does — but only as prose, and only in the
 * middle of thousands of QNN lines:
 *
 * ```
 *    912.4ms [ ERROR ] [dit] ...
 *    4001.2ms [ INFO  ] [dit] [lowram] Anima CLIP loaded
 *    4102.7ms [ INFO  ] [dit] [lowram] Anima CLIP released
 *    9001.5ms [ INFO  ] [dit] UNET step 3 dur: 210ms
 * ```
 *
 * ⇒ `[lowram] Anima CLIP loaded` IS the weight-load event the NPU question
 * asks about, and `Anima CLIP released` is the release. Nobody could see them
 * in the old export: they were one line among 400, and the engine's own
 * millisecond counter (the `4001.2ms` prefix) is the only timestamp they ever
 * had.
 *
 * ⚠ The upstream engine has **no** line for "a runner hit its cache" — the
 * `NM_KEEP_RUNNERS` path is silent in `ggml_runner.cpp`. So this cannot report
 * a cache HIT; what it can report, and does, is the load/release pair, which
 * is the same question asked from the other side: if there is no second
 * `loaded` line, the weights were NOT loaded again.
 */
object EngineTrace {

    /** The engine's own elapsed-time prefix: `   912.4ms [ ERROR ]`. */
    private val ENGINE_MS = Regex("""^\s*([0-9]+(?:\.[0-9]+)?)ms\b""")

    /** A phase's own duration: `CLIP dur: 1234ms`, `UNET step 3 dur: 210ms`. */
    private val DUR = Regex("""^(.*?)\s+dur:\s*([0-9]+(?:\.[0-9]+)?)ms""")

    /** The engine's elapsed-time prefix, which is not part of the phase's name. */
    private val ENGINE_PREFIX = Regex("""^[0-9]+(?:\.[0-9]+)?ms\s*""")

    /** The engine's decorations: `[ INFO  ]`, `[dit]`, `[lowram]`. */
    private val BRACKET = Regex("""\[[^\]]*\]""")

    /** The request marker — the engine's own "a render starts here" line. */
    private const val REQ = "Req Rcvd"

    /** The weight lifecycle, as the engine words it. */
    private val WEIGHT = mapOf(
        "[lowram] Anima CLIP loaded" to "load|clip",
        "[lowram] Anima CLIP released" to "release|clip",
        "[lowram] Anima UNet parts loaded" to "load|unet",
        "[lowram] Anima UNet parts released" to "release|unet",
        "[lowram] Anima VAE Encoder loaded" to "load|vae-enc",
        "[lowram] Anima VAE Encoder released" to "release|vae-enc",
        "[lowram] Anima VAE Decoder loaded" to "load|vae-dec",
        "[lowram] Anima VAE Decoder released" to "release|vae-dec",
    )

    /** Per-request stage totals, flushed as one row when the request ends. */
    private val stages = LinkedHashMap<String, Double>()
    private var stageCount = 0
    private var requestSeen = false

    /**
     * ⭐ One engine line in, the facts it carries out.
     *
     * ⚠ Called from the backend's monitor thread ([BackendProcess.say]); every
     * state here is therefore under a lock.
     */
    @Synchronized
    fun onLine(line: String) {
        val engineMs = ENGINE_MS.find(line)?.groupValues?.get(1)

        // ⭐ A new request ends the previous one's stage accounting: the
        // engine prints `Req Rcvd` before every one of them.
        if (REQ in line) {
            flush()
            requestSeen = true
            return
        }

        for ((marker, kind) in WEIGHT) {
            if (marker in line) {
                val (event, what) = kind.split('|')
                DiagLog.record(
                    DiagLog.TAG_ENGINE_WEIGHT,
                    "event" to event,
                    "what" to what,
                    "engineMs" to engineMs,
                    "detail" to line.trim().take(160),
                )
                return
            }
        }

        if ("Anima QNN pipeline initialized" in line || "DiT engine loaded from" in line) {
            DiagLog.record(DiagLog.TAG_ENGINE_INIT, "engineMs" to engineMs, "detail" to line.trim().take(160))
            return
        }

        if ("QnnDsp <E>" in line || "[ ERROR ]" in line) {
            DiagLog.record(DiagLog.TAG_ENGINE_ERROR, "engineMs" to engineMs, "detail" to line.trim().take(200))
            return
        }

        val m = DUR.find(line) ?: return
        val stage = stageName(m.groupValues[1])
        val ms = m.groupValues[2].toDoubleOrNull() ?: return
        stages.merge(stage, ms, Double::plus)
        stageCount++
        DiagLog.record(
            DiagLog.TAG_ENGINE_PHASE,
            "stage" to stage,
            "ms" to ms.toLong(),
            "engineMs" to engineMs,
        )
    }

    /** ⭐ The phase name, without the per-step counter. */
    internal fun stageName(raw: String): String {
        // ⚠⚠⚠ The raw text is the WHOLE engine line up to "dur:", and it
        // carries the engine's own decorations: the elapsed-time prefix
        // (`   4001.2ms`), the level (`[ INFO  ]`) and the component tag
        // (`[dit]`). Left in, the "stage" of a CLIP phase would be
        // `4001.2ms [ INFO  ] [dit] CLIP` — one key per line, so the totals
        // would never add up.
        var t = raw.trim()
        t = ENGINE_PREFIX.replace(t, "").trim()
        t = BRACKET.replace(t, " ").trim()
        return when {
            t.startsWith("CLIP") -> "clip"
            t.startsWith("VAE Enc") -> "vae-encode"
            t.startsWith("VAE Dec") -> "vae-decode"
            t.startsWith("UNET step") -> "unet-step"
            t.startsWith("Safety check") -> "safety-check"
            t.startsWith("Ultrafix inversion") -> "ultrafix-inversion"
            else -> t.replace(Regex("\\s*\\d+\\s*$"), "").ifBlank { "other" }
        }
    }

    /**
     * ⭐ The stage totals of the request that just ended, as ONE row.
     *
     * ⚠ Called before a report is built and when the backend stops, so the
     * LAST request's numbers are never the ones missing.
     */
    @Synchronized
    fun flush() {
        if (stages.isEmpty()) return
        val total = stages.values.sum()
        DiagLog.record(
            DiagLog.TAG_ENGINE_STAGES,
            "stages" to stages.entries.joinToString(", ") { "${it.key}=${it.value.toLong()}ms" },
            "totalMs" to total.toLong(),
            "phases" to stageCount,
            "request" to if (requestSeen) "seen" else "not seen",
        )
        stages.clear()
        stageCount = 0
        requestSeen = false
    }
}
