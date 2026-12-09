package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * ⭐⭐⭐ **The diagnostic timeline has to answer the questions the prose could
 * not** (the user, 2026-12-09: *"the exported log is still not enough …
 * the NPU weight-loading problem this time, for one."*).
 *
 * ⚠ These tests are about WHAT THE REPORT SAYS, not about how it is
 * collected: the facts have to be readable by a person, and a fact that is
 * recorded but not summarised is a fact nobody reads.
 */
class DiagLogTest {

    @Before
    fun clean() {
        DiagLog.clear()
    }

    @Test
    fun `a launch is a row with the model and the instance number`() {
        DiagLog.record(DiagLog.TAG_LAUNCH_BEGIN, "launch" to 3, "model" to "anima_turbo", "ramGateMet" to true)
        val e = DiagLog.snapshot().single()
        assertEquals(DiagLog.TAG_LAUNCH_BEGIN, e.tag)
        assertEquals("anima_turbo", e.fields["model"])
        assertEquals("3", e.fields["launch"])
    }

    @Test
    fun `a blank field is dropped rather than printed empty`() {
        DiagLog.record(DiagLog.TAG_LAUNCH_ENV, "keepRunners" to "1", "spectrum" to null, "nhmx" to "")
        val f = DiagLog.snapshot().single().fields
        assertEquals("1", f["keepRunners"])
        assertTrue("a null field must not appear at all", !f.containsKey("spectrum"))
        assertTrue("a blank field must not appear at all", !f.containsKey("nhmx"))
    }

    @Test
    fun `the summary counts the launches and the renders`() {
        DiagLog.record(DiagLog.TAG_LAUNCH_BEGIN, "launch" to 1, "model" to "anima_turbo", "keepRunners" to "1")
        DiagLog.record(DiagLog.TAG_LAUNCH_SPAWNED, "launch" to 1, "model" to "anima_turbo")
        DiagLog.record(DiagLog.TAG_RENDER_BEGIN, "kind" to "generate", "model" to "anima_turbo")
        DiagLog.record(DiagLog.TAG_RENDER_END, "kind" to "generate", "result" to "ok", "serverMs" to 6100)
        val s = DiagLog.summary().joinToString("\n")
        assertTrue(s, s.contains("backend launches: 1"))
        assertTrue(s, s.contains("renders: 1 begun"))
        assertTrue(s, s.contains("1 finished ok"))
    }

    @Test
    fun `the summary says what NM_KEEP_RUNNERS was`() {
        // ⚠⚠⚠ `keepRunners` is an ENVIRONMENT value: it lives on the
        // **launch.env** row. A test that puts it on launch.begin would pass
        // against a summary that reads it from there — and the real app would
        // then always report "never set".
        DiagLog.record(DiagLog.TAG_LAUNCH_ENV, "launch" to 1, "keepRunners" to "1")
        val s = DiagLog.summary().joinToString("\n")
        assertTrue(s, s.contains("NM_KEEP_RUNNERS seen: 1"))
    }

    @Test
    fun `NM_KEEP_RUNNERS on a launch begin row alone is not reported as seen`() {
        // ⚠ The launch.begin row is recorded BEFORE the environment exists,
        // so a value there is not evidence that the child process got it.
        DiagLog.record(DiagLog.TAG_LAUNCH_BEGIN, "launch" to 1, "model" to "anima_turbo", "keepRunners" to "1")
        val s = DiagLog.summary().joinToString("\n")
        assertTrue(s, s.contains("NM_KEEP_RUNNERS seen: never set"))
    }

    @Test
    fun `the summary says the engine cannot read a switch the app set`() {
        DiagLog.record(DiagLog.TAG_LAUNCH_ENV, "launch" to 1, "keepRunners" to "1", "engineReads" to "no")
        val s = DiagLog.summary().joinToString("\n")
        assertTrue(s, s.contains("does NOT read NM_KEEP_RUNNERS"))
    }

    @Test
    fun `the summary says the engine can read a switch the app set`() {
        DiagLog.record(DiagLog.TAG_LAUNCH_ENV, "launch" to 1, "keepRunners" to "1", "engineReads" to "yes")
        val s = DiagLog.summary().joinToString("\n")
        assertTrue(s, s.contains("does read NM_KEEP_RUNNERS"))
        assertTrue(s, !s.contains("does NOT read"))
    }

    @Test
    fun `an undetermined engine scan is not reported as a no`() {
        // ⚠ "unknown" is a THIRD value: the scan can fail (no file, no
        // permission). Collapsing it into "no" would send the reader after a
        // bug that is not there.
        DiagLog.record(DiagLog.TAG_LAUNCH_ENV, "launch" to 1, "keepRunners" to "1", "engineReads" to "unknown")
        val s = DiagLog.summary().joinToString("\n")
        assertTrue(s, s.contains("not determined"))
        assertTrue(s, !s.contains("does NOT read"))
    }

    @Test
    fun `the summary says in one line whether the weights were re-read`() {
        DiagLog.record(DiagLog.TAG_RENDER_BEGIN, "kind" to "generate")
        DiagLog.record(DiagLog.TAG_RENDER_BEGIN, "kind" to "generate")
        DiagLog.record(DiagLog.TAG_ENGINE_WEIGHT, "event" to "load", "what" to "unet")
        DiagLog.record(DiagLog.TAG_ENGINE_WEIGHT, "event" to "load", "what" to "unet")
        val s = DiagLog.summary().joinToString("\n")
        assertTrue(s, s.contains("VERDICT"))
        assertTrue(s, s.contains("loaded the weights 2 time(s) for 2 render(s)"))
        assertTrue(s, s.contains("re-read on every render"))
    }

    @Test
    fun `one load for many renders says the weights were kept`() {
        DiagLog.record(DiagLog.TAG_RENDER_BEGIN, "kind" to "generate")
        DiagLog.record(DiagLog.TAG_RENDER_BEGIN, "kind" to "generate")
        DiagLog.record(DiagLog.TAG_RENDER_BEGIN, "kind" to "generate")
        DiagLog.record(DiagLog.TAG_ENGINE_WEIGHT, "event" to "load", "what" to "unet")
        val s = DiagLog.summary().joinToString("\n")
        assertTrue(s, s.contains("loaded the weights 1 time(s) for 3 render(s)"))
        assertTrue(s, s.contains("NOT re-read on every render"))
    }

    @Test
    fun `a relaunch is counted as one`() {
        DiagLog.record(DiagLog.TAG_ENSURE, "reused" to false, "why" to "the running backend serves a different key")
        DiagLog.record(DiagLog.TAG_ENSURE, "reused" to true)
        val s = DiagLog.summary().joinToString("\n")
        assertTrue(s, s.contains("backend relaunches"))
        assertTrue(s, s.contains("1"))
    }

    @Test
    fun `the engine's weight lines become facts`() {
        EngineTrace.onLine("   4001.2ms [ INFO  ] [dit] [lowram] Anima CLIP loaded")
        val e = DiagLog.snapshot().single()
        assertEquals(DiagLog.TAG_ENGINE_WEIGHT, e.tag)
        assertEquals("load", e.fields["event"])
        assertEquals("clip", e.fields["what"])
        assertEquals("4001.2", e.fields["engineMs"])
    }

    @Test
    fun `a weight release is a fact too`() {
        EngineTrace.onLine("   4102.7ms [ INFO  ] [dit] [lowram] Anima CLIP released")
        val e = DiagLog.snapshot().single()
        assertEquals("release", e.fields["event"])
        assertEquals("clip", e.fields["what"])
    }

    @Test
    fun `a request ends the previous one's stage totals`() {
        EngineTrace.onLine("   4001.2ms [ INFO  ] [dit] CLIP dur: 1234ms")
        EngineTrace.onLine("Req Rcvd: P:x NP:y S:8 Seed:1 Size:768x1344")
        val stages = DiagLog.snapshot().filter { it.tag == DiagLog.TAG_ENGINE_STAGES }.single()
        assertTrue(stages.fields.getValue("stages").contains("clip=1234ms"))
    }

    @Test
    fun `the stage name drops the per-step counter`() {
        assertEquals("unet-step", EngineTrace.stageName("UNET step 3"))
        assertEquals("clip", EngineTrace.stageName("CLIP"))
        assertEquals("vae-encode", EngineTrace.stageName("VAE Enc"))
        assertEquals("safety-check", EngineTrace.stageName("Safety check"))
    }

    @Test
    fun `an engine error is kept`() {
        EngineTrace.onLine("   912.4ms [ ERROR ] [dit] ggml.c:123  - GGML_ASSERT failed")
        val e = DiagLog.snapshot().single()
        assertEquals(DiagLog.TAG_ENGINE_ERROR, e.tag)
        assertTrue(e.fields.getValue("detail").contains("GGML_ASSERT"))
    }

    @Test
    fun `a stop says why`() {
        DiagLog.record(DiagLog.TAG_STOP, "launch" to 2, "reason" to "the phone was starved")
        val s = DiagLog.summary().joinToString("\n")
        assertTrue(s, s.contains("the phone was starved"))
    }

    @Test
    fun `a residency decision is recorded even when nothing is released`() {
        DiagLog.record(
            DiagLog.TAG_RELEASE,
            "model" to "anima_turbo", "bytes" to 2_600_000_000L, "totalMem" to 12_000_000_000L,
            "availMem" to 5_000_000_000L, "tooBig" to false, "starved" to false,
            "decision" to "kept resident",
        )
        val s = DiagLog.summary().joinToString("\n")
        assertTrue(s, s.contains("kept resident"))
        assertTrue(s, s.contains("residency decisions: 1"))
    }

    @Test
    fun `the summary names the switches that had no reader`() {
        // ⭐⭐⭐ This is the list that ENDS a hunt: a switch set on purpose
        // that no binary on the phone can act on.
        DiagLog.record(
            DiagLog.TAG_LAUNCH_ENV,
            "launch" to 1,
            "keepRunners" to "1",
            "engineReads" to "yes",
            "deadSwitches" to "NM_SPECTRUM, NM_WAN_LOW_LORA",
        )
        val s = DiagLog.summary().joinToString("\n")
        assertTrue(s, s.contains("switches set with NO reader"))
        assertTrue(s, s.contains("NM_SPECTRUM"))
        assertTrue(s, s.contains("NM_WAN_LOW_LORA"))
    }

    @Test
    fun `no dead switches means no such line`() {
        DiagLog.record(DiagLog.TAG_LAUNCH_ENV, "launch" to 1, "engineReads" to "yes")
        val s = DiagLog.summary().joinToString("\n")
        assertTrue(s, !s.contains("NO reader"))
    }

    @Test
    fun `the timeline is oldest first`() {
        DiagLog.record(DiagLog.TAG_LAUNCH_BEGIN, "launch" to 1)
        Thread.sleep(5)
        DiagLog.record(DiagLog.TAG_RENDER_BEGIN, "kind" to "generate")
        val lines = DiagLog.renderLines()
        assertEquals(2, lines.size)
        assertTrue(lines[0].contains("launch.begin"))
        assertTrue(lines[1].contains("render.begin"))
        assertTrue(lines[0].contains("+"))
    }

    @Test
    fun `the timeline never grows without bound`() {
        repeat(2000) { DiagLog.record(DiagLog.TAG_ENGINE_PHASE, "stage" to "unet-step", "ms" to it) }
        assertTrue("the timeline must be capped", DiagLog.snapshot().size <= 1200)
    }

    @Test
    fun `an empty timeline says so instead of failing`() {
        assertTrue(DiagLog.summary().single().contains("no diagnostic events"))
    }

    // ---- the engine's own switches: the scan that decides the question ----

    @Test
    fun `the scan finds a switch in a file`() {
        val f = writeBytes("hello NM_KEEP_RUNNERS world".toByteArray())
        val found = DiagLog.scanFileFor(f, listOf("NM_KEEP_RUNNERS", "NM_SPECTRUM"))
        assertEquals(listOf("NM_KEEP_RUNNERS"), found)
    }

    @Test
    fun `the scan finds a switch that straddles a chunk boundary`() {
        // ⚠⚠⚠ The scan reads the 56 MB engine in 1 MB windows. A name that
        // sits ON a boundary must still be found — the overlap is what makes
        // that true, and a scan without it would answer "no" for a switch
        // that is there.
        val chunk = 1 shl 18
        val pad = ByteArray(chunk - 6)
        val bytes = pad + "NM_KEEP_RUNNERS".toByteArray() + "tail".toByteArray()
        val f = writeBytes(bytes)
        val found = DiagLog.scanFileFor(f, listOf("NM_KEEP_RUNNERS"))
        assertEquals(listOf("NM_KEEP_RUNNERS"), found)
    }

    @Test
    fun `the scan reports a switch it does not find`() {
        val f = writeBytes("nothing to see here".toByteArray())
        assertEquals(emptyList<String>(), DiagLog.scanFileFor(f, listOf("NM_KEEP_RUNNERS")))
    }

    @Test
    fun `the scan does not mistake a longer name for a shorter one`() {
        // ⚠ `NM_KEEP_RUNNERS_X` must NOT be reported as `NM_KEEP_RUNNERS`:
        // the identifier is read whole, so a longer name is a different
        // switch.
        val f = writeBytes("NM_KEEP_RUNNERS_X".toByteArray())
        assertEquals(emptyList<String>(), DiagLog.scanFileFor(f, listOf("NM_KEEP_RUNNERS")))
    }

    @Test
    fun `the scan handles a file with no names at all`() {
        val f = writeBytes(ByteArray(100) { 'x'.code.toByte() })
        assertEquals(emptyList<String>(), DiagLog.scanFileFor(f, listOf("NM_KEEP_RUNNERS")))
    }

    private fun writeBytes(bytes: ByteArray): java.io.File {
        val f = java.io.File.createTempFile("scan", ".so")
        f.deleteOnExit()
        f.writeBytes(bytes)
        return f
    }
}
