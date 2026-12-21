package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ The 8s Gen 4 / 8s Gen 3 grey (then noisy) picture: HMX off there since 1.6.193 (the CPU decode of 1.6.185 gave
 * noise), a way to test the NPU on demand, and the engine's own reading of the NPU kept for the report.
 */
class NoHmxChipTest {

    private fun caps(soc: String) = DeviceProbe.Caps(arch = 73, vtcmMb = 8, measured = false, soc = soc)

    @Test
    fun theTwoSChipsRunWithHmxOffAndThe8Gen2DoesNot() {
        assertTrue(caps("SM8735").ditNoHmx)
        assertTrue(caps("SM8635").ditNoHmx)
        // ⚠ The control: the 8 Gen 2 runs the same v73 skel clean.
        assertFalse(caps("SM8550").ditNoHmx)
        val zit = ModelCatalog.byId("z_image_turbo")!!
        assertTrue(zit.noHmxOn(caps("SM8735")))
        assertFalse(zit.noHmxOn(caps("SM8550")))
    }

    @Test
    fun irisKeepsHmxButIsOfferedTheTestAndWanIsNotOffered() {
        // ⚠ Iris ABORTS with HMX off (BF16 rows, `dsp-rsp NO-SUPPORT`): it keeps HMX, and gets the test.
        val iris = ModelCatalog.byId("iris_3b_turbo")!!
        assertFalse(iris.noHmxOn(caps("SM8735")))
        assertTrue(iris.npuTestOn(caps("SM8735")))
        assertFalse(iris.npuTestOn(caps("SM8550")))
        assertFalse(ModelCatalog.WAN22.noHmxOn(caps("SM8635")))
    }

    @Test
    fun irisIsNotOfferedOnTheTwoSChips() {
        // ⭐ Noise in every leg of an 8s Gen 4's ⋮ Test the NPU, and an abort with HMX off: no build there.
        val iris = ModelCatalog.byId("iris_3b_turbo")!!
        assertTrue(iris.chipBlocked(caps("SM8735")))
        assertTrue(iris.chipBlocked(caps("SM8635")))
        assertNull(iris.buildFor(caps("SM8735")))
        // ⚠ The controls: the 8 Gen 2 keeps it, and the other DiT models stay offered on the two chips.
        assertFalse(iris.chipBlocked(caps("SM8550")))
        assertTrue(iris.buildFor(caps("SM8550")) != null)
        val zit = ModelCatalog.byId("z_image_turbo")!!
        assertFalse(zit.chipBlocked(caps("SM8735")))
        assertTrue(zit.buildFor(caps("SM8735")) != null)
    }

    /** ⭐ The 8 Gen 1 (v69, engine `dit/034`): HVX only by design, so the HMX-off launch, and no NPU test to offer. */
    @Test
    fun theEightGenOneRunsHvxOnlyWithNoNpuTest() {
        fun v69(soc: String) = DeviceProbe.Caps(arch = 69, vtcmMb = 8, measured = false, soc = soc)
        for (soc in listOf("SM8450", "SM8475")) {
            assertTrue(soc, v69(soc).ditNoHmx)
            assertTrue(soc, ModelCatalog.byId("anima_turbo_1_1")!!.noHmxOn(v69(soc)))
            assertFalse(soc, ModelCatalog.byId("anima_turbo_1_1")!!.npuTestOn(v69(soc)))
            assertTrue(soc, ModelCatalog.byId("iris_3b_turbo")!!.chipBlocked(v69(soc)))
        }
    }

    /**
     * ⭐ Item 68d: any v69, not only the two in the table. A 7+ Gen 2 measures v69 with 4 MB of VTCM; an unlisted v69
     * part number that was measured gets the same launch. An unknown chip at the v68 floor does not.
     */
    @Test
    fun everyV69RunsWithHmxOffWhateverItsName() {
        assertTrue(DeviceProbe.Caps(arch = 69, vtcmMb = 4, measured = true, soc = "SM7475").ditNoHmx)
        assertTrue(DeviceProbe.Caps(arch = 69, vtcmMb = 4, measured = true, soc = "SM7999").ditNoHmx)
        assertTrue(ModelCatalog.byId("anima_turbo_1_1")!!.noHmxOn(DeviceProbe.Caps(arch = 69, vtcmMb = 4, measured = true, soc = "SM7999")))
        assertFalse(DeviceProbe.Caps(arch = 68, vtcmMb = 2, measured = false, soc = "unknown").ditNoHmx)
        assertFalse(DeviceProbe.Caps(arch = 73, vtcmMb = 8, measured = true, soc = "SM8550").ditNoHmx)
        assertFalse(DeviceProbe.Caps(arch = 79, vtcmMb = 8, measured = true, soc = "SM8750").ditNoHmx)
    }

    @Test
    fun theLaunchTurnsHmxOffByGgmlsOwnSwitch() {
        // ⚠ The leg that came back with a picture on both chips set exactly this ([BlankDiagnosis.LEGS] `no_hmx`).
        val leg = BlankDiagnosis.LEGS.first { it.id == "no_hmx" }
        assertEquals(mapOf(BackendProcess.NO_HMX_KEY to "0"), leg.env)
    }

    @Test
    fun theDecodeLegsKeepTheDecodeOnTheNpu() {
        // ⭐ Every leg after the parts tests the NPU decode, so none may set the device spec.
        val decode = listOf("no_hmx", "cpu_conv", "cpu_group_norm", "cpu_pad")
        val legs = BlankDiagnosis.LEGS.associateBy { it.id }
        for (id in decode) {
            val leg = legs[id] ?: error("missing leg $id")
            assertNull(id, leg.env["NM_DIT_BACKEND"])
        }
        assertEquals("CONV_2D.*|IM2COL", legs.getValue("cpu_conv").env[BlankDiagnosis.OPFILTER_ADD])
    }

    @Test
    fun theEnginesNpuLinesAreKept() {
        // ⚠ The real lines, from a v75 report (1.6.175).
        assertEquals(
            "arch" to "v75",
            BackendProcess.engineNpuLine("   784.7ms [  INFO ] [dit] util.cpp:628  - ggml-hex: Hexagon Arch version v75"),
        )
        assertEquals(
            "hwinfo" to "threads 4, hvx 4, hmx 1, vtcm 8 MB",
            BackendProcess.engineNpuLine("   821.3ms [  INFO ] [dit] util.cpp:628  - ggml-hex: HTP0 hwinfo: threads 4, hvx 4, hmx 1, vtcm 8 MB"),
        )
        assertNull(BackendProcess.engineNpuLine("   784.7ms [  INFO ] [dit] util.cpp:628  - ggml-hex: device 0: HTP0 (phys=0, virt=0, domain=cdsp:3)"))
        // ⭐ Engine `dit/030`'s self-test line (its format, `ggml-hexagon.cpp`).
        assertEquals(
            "hmx" to "HMX self-test WRONG (zeros), rel-err 1.0000, out/ref 0.000, max-err 41.2",
            BackendProcess.engineNpuLine("   830.0ms [  INFO ] [dit] util.cpp:628  - ggml-hex: HTP0 HMX self-test: WRONG (zeros), rel-err 1.0000, out/ref 0.000, max-err 41.2"),
        )
    }

    /**
     * ⭐ The user's call (2026-10-19): a WRONG or FAILED self-test turns HMX off on this phone; ok and "skipped"
     * (a launch with HMX already off) do not. The two SM8735 reports' line is the first case.
     */
    @Test
    fun aFailedSelfTestTurnsHmxOff() {
        assertTrue(DeviceProbe.hmxSelfTestFailed("HMX self-test WRONG (zeros), rel-err 1.0000, out/ref 0.000, max-err 22"))
        assertTrue(DeviceProbe.hmxSelfTestFailed("HMX self-test WRONG, rel-err 0.4100"))
        assertTrue(DeviceProbe.hmxSelfTestFailed("HMX self-test FAILED"))
        assertFalse(DeviceProbe.hmxSelfTestFailed("HMX self-test ok, rel-err 0.0003"))
        assertFalse(DeviceProbe.hmxSelfTestFailed("HMX self-test skipped (HMX off)"))
    }

    /**
     * ⭐ Engine `dit/115` + `dit/178` (1.6.429): the 8s Gen 3 / 8s Gen 4 keep the INT8 matrix unit; MOSS and FLUX.2 decode on it
     * too, Z-Image and Anima still on the CPU without the tiny decoder ([BackendProcess.int8Decode]); back to HMX off on a
     * failed int8 self-test, and always below v73 and where the chip has fp16 HMX.
     */
    @Test
    fun theSChipsLaunchOnInt8HmxUntilItsSelfTestFails() {
        val i8 = mapOf(
            BackendProcess.W8A8_KEY to "1", BackendProcess.I8ONLY_KEY to "1", "NM_DIT_BACKEND" to BlankDiagnosis.CPU_VAE,
        )
        // ⭐ The FLUX.2 decoder runs on the INT8 unit too (engine dit/178): nothing sends it to the CPU.
        val i8All = mapOf(BackendProcess.W8A8_KEY to "1", BackendProcess.I8ONLY_KEY to "1")
        val off = mapOf(BackendProcess.NO_HMX_KEY to "0", "NM_DIT_BACKEND" to BlankDiagnosis.CPU_VAE)
        val anima = ModelCatalog.byId("anima_turbo_1_1")!!
        val moss = ModelCatalog.byId("moss_image")!!
        val zit = ModelCatalog.byId("z_image_turbo")!!
        data class Case(val what: String, val spec: ModelSpec, val caps: DeviceProbe.Caps, val i8Bad: Boolean, val env: Map<String, String>)
        val cases = listOf(
            Case("8s Gen 4, Anima", anima, caps("SM8735"), false, i8),
            Case("8s Gen 3, MOSS (TG-037)", moss, caps("SM8635"), false, i8All),
            Case("8s Gen 4, Klein 4B (the same decoder)", ModelCatalog.byId("flux2_klein_4b")!!, caps("SM8735"), false, i8All),
            Case("8s Gen 4, Z-Image", zit, caps("SM8735"), false, i8),
            Case("8s Gen 3 after a failed int8 self-test", moss, caps("SM8635"), true, off),
            Case("8 Gen 1 (v69: no HMX at all)", anima, DeviceProbe.Caps(arch = 69, vtcmMb = 8, measured = false, soc = "SM8450"), false, off),
            Case("7+ Gen 2 (v69, measured)", anima, DeviceProbe.Caps(arch = 69, vtcmMb = 4, measured = true, soc = "SM7475"), false, off),
            Case("8 Gen 2 (fp16 HMX right)", anima, caps("SM8550"), false, emptyMap()),
            Case("S25 (v79)", moss, DeviceProbe.Caps(arch = 79, vtcmMb = 8, measured = true, soc = "SM8750"), false, mapOf(BackendProcess.W8A8_KEY to "1")),
            Case("Wan on an 8s Gen 4 (not offered)", ModelCatalog.WAN22, caps("SM8735"), false, emptyMap()),
            Case("Iris on an 8s Gen 4 (blocked)", ModelCatalog.byId("iris_3b_turbo")!!, caps("SM8735"), false, emptyMap()),
        )
        try {
            for (c in cases) {
                DeviceProbe.hmxI8BadForTest(c.i8Bad)
                assertEquals(c.what, c.env, BackendProcess.hmxEnv(c.spec, c.caps))
                assertEquals(c.what, BackendProcess.I8ONLY_KEY in c.env, c.spec.i8HmxOn(c.caps))
                assertEquals(c.what, c.env == i8All, BackendProcess.int8Decode(c.spec, c.caps))
            }
        } finally {
            DeviceProbe.hmxI8BadForTest(false)
        }
    }

    /** ⭐ Anima's tiny decoder goes to the NPU on an INT8-only chip where the phone has the file, and nowhere else. */
    @Test
    fun animaDecodesWithTheTinyDecoderOnTheSChipsOnly() {
        val anima = ModelCatalog.byId("anima_turbo_1_1")!!
        val with = BackendProcess.hmxEnv(anima, caps("SM8735"), tinyDecoder = "/x/taew2_1.safetensors")
        assertEquals("/x/taew2_1.safetensors", with["NM_DIT_TAESD"])
        assertNull("the decode stays on the NPU", with["NM_DIT_BACKEND"])
        // ⚠ The controls: without the file the CPU decodes; another family never gets it; the 8 Gen 2 is left as it was.
        assertEquals(BlankDiagnosis.CPU_VAE, BackendProcess.hmxEnv(anima, caps("SM8735"))["NM_DIT_BACKEND"])
        assertNull(BackendProcess.hmxEnv(ModelCatalog.byId("moss_image")!!, caps("SM8735"), "/x/t")["NM_DIT_TAESD"])
        assertNull(BackendProcess.hmxEnv(ModelCatalog.byId("z_image_turbo")!!, caps("SM8735"), "/x/t")["NM_DIT_TAESD"])
        assertTrue(BackendProcess.hmxEnv(anima, caps("SM8550"), "/x/t").isEmpty())
    }
}
