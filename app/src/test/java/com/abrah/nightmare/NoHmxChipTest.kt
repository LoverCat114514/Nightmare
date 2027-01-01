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
    fun irisKeepsHmxButIsOfferedTheTest() {
        // ⚠ Iris ABORTS with HMX off (BF16 rows, `dsp-rsp NO-SUPPORT`): it keeps HMX, and gets the test.
        val iris = ModelCatalog.byId("iris_3b_turbo")!!
        assertFalse(iris.noHmxOn(caps("SM8735")))
        assertTrue(iris.npuTestOn(caps("SM8735")))
        assertFalse(iris.npuTestOn(caps("SM8550")))
    }

    /**
     * ⭐ Wan 2.2 Turbo and Fun Control on the 8s chips since 1.6.471 (engine `wan212`): INT8 alone, decode on the NPU. The controls
     * stay as they were: the 8 Gen 2 and 7+ Gen 3 on INT8 products beside a right fp16 ([wanRunsOnThe8Gen2AsOnThe8Gen3AndNotAsOnAnSChip]),
     * the 8 Gen 3 on fp16, the other video models not offered on an 8s.
     */
    @Test
    fun wanRunsOnTheTwoSChipsOnInt8Alone() {
        for (wan in listOf(ModelCatalog.WAN22, ModelCatalog.WAN22_FUN)) for (soc in listOf("SM8735", "SM8635")) {
            val what = "${wan.id} on $soc"
            assertTrue(what, wan.buildFor(caps(soc)) != null)
            assertTrue(what, wan.i8HmxOn(caps(soc)))
            // ⚠ A real 8s Gen 3 has under 8 MB of VTCM: measured down to 2, so no floor of its own.
            assertTrue(what, wan.buildFor(DeviceProbe.Caps(arch = 73, vtcmMb = ModelCatalog.DIT_V73_MIN_VTCM_MB, measured = true, soc = soc)) != null)
            assertEquals(what, "NPU, INT8 HMX", BackendProcess.routeWhere(wan, false, caps(soc)))
        }
        fun chip(arch: Int, soc: String) = DeviceProbe.Caps(arch = arch, vtcmMb = 8, measured = true, soc = soc)
        assertNull("Fun Control has no runner there", ModelCatalog.WAN22_FUN.buildFor(chip(69, "SM8450")))
        for ((arch, soc) in listOf(69 to "SM8450")) {
            assertFalse("$soc says its arch, not that a check failed", ModelCatalog.WAN22_FUN.chipBlocked(chip(arch, soc)))
            assertFalse(soc, ModelCatalog.WAN22.noHmxOn(chip(arch, soc)))
        }
        for ((arch, soc) in listOf(75 to "SM8650", 79 to "SM8750")) {
            assertTrue(soc, ModelCatalog.WAN22.buildFor(chip(arch, soc)) != null)
            assertTrue(soc, BackendProcess.hmxEnv(ModelCatalog.WAN22, chip(arch, soc)).isEmpty())
        }
        for (other in ModelCatalog.video - ModelCatalog.WAN22 - ModelCatalog.WAN22_FUN) {
            assertNull(other.id, other.buildFor(caps("SM8735")))
            assertFalse(other.id, other.noHmxOn(caps("SM8735")))
        }
    }

    /**
     * ⭐ The 8 Gen 2 and 7+ Gen 3 share v73 with the 8s chips, but no self-test has called their fp16 wrong: Wan 2.2 Turbo and Fun Control run INT8
     * products beside it, and plain fp16 (no block) when the INT8 self-test failed, with their own plain line. ⚠ The 14B, NSFW 1.3B and H3 stay closed on all of them.
     * ⚠ The 7 Gen 4 is with the 8s chips since 2026-12-24 ([DeviceProbe.DIT_FP16_WRONG_SOCS]).
     */
    @Test
    fun wanRunsOnThe8Gen2AsOnThe8Gen3AndNotAsOnAnSChip() {
        val two = listOf(ModelCatalog.WAN22, ModelCatalog.WAN22_FUN)
        try {
            for (i8Bad in listOf(false, true)) {
                DeviceProbe.hmxI8BadForTest(i8Bad)
                for (soc in listOf("SM8550", "SM8550P", "QCS8550", "QCM8550", "SM7675")) for (vtcm in listOf(8, ModelCatalog.DIT_V73_MIN_VTCM_MB)) {
                    val c = DeviceProbe.Caps(arch = 73, vtcmMb = vtcm, measured = true, soc = soc)
                    for (wan in two) {
                        val what = "${wan.id} on $soc, $vtcm MB, INT8 failed: $i8Bad"
                        assertTrue(what, wan.buildFor(c) != null)
                        assertTrue(what, wan.v73ExperimentalOn(c))
                        assertFalse(what, wan.int8VideoOn(c))
                        assertFalse(what, wan.chipBlocked(c))
                        assertFalse(what, wan.noHmxOn(c))
                        val int8 = mapOf(BackendProcess.W8A8_KEY to "1", BackendProcess.W8A8_Q4_1_KEY to "1")
                        assertEquals(what, if (i8Bad) emptyMap() else int8, BackendProcess.hmxEnv(wan, c))
                        assertEquals(what, if (i8Bad) "NPU" else "NPU, INT8 HMX", BackendProcess.routeWhere(wan, false, c))
                    }
                    for (other in ModelCatalog.video - two.toSet()) {
                        assertNull("${other.id} on $soc", other.buildFor(c))
                        assertFalse("${other.id} on $soc", other.v73ExperimentalOn(c))
                    }
                }
                // ⚠ The control: the same failed self-test does block the chips whose fp16 is wrong.
                for (soc in listOf("SM8635", "SM8735", "SM7750")) for (wan in two) {
                    assertEquals("${wan.id} on $soc", i8Bad, wan.chipBlocked(caps(soc)))
                    assertFalse("${wan.id} on $soc", wan.v73ExperimentalOn(caps(soc)))
                }
            }
        } finally {
            DeviceProbe.hmxI8BadForTest(false)
        }
        val gen3 = DeviceProbe.Caps(arch = 75, vtcmMb = 8, measured = true, soc = "SM8650")
        for (wan in two) assertFalse("not experimental by this line on the 8 Gen 3", wan.v73ExperimentalOn(gen3))
    }

    /** ⭐ No INT8 (a failed self-test), no Wan there: fp16 is noise and HVX alone was never timed. Z-Image still runs without it. */
    @Test
    fun wanIsBlockedOnAnSChipWhoseInt8SelfTestFailed() {
        try {
            DeviceProbe.hmxI8BadForTest(true)
            assertTrue(ModelCatalog.WAN22.chipBlocked(caps("SM8635")))
            assertNull(ModelCatalog.WAN22.buildFor(caps("SM8635")))
            assertTrue(ModelCatalog.WAN22_FUN.chipBlocked(caps("SM8735")))
            assertTrue(ModelCatalog.byId("z_image_turbo")!!.buildFor(caps("SM8635")) != null)
            val gen3 = DeviceProbe.Caps(arch = 75, vtcmMb = 8, measured = true, soc = "SM8650")
            assertFalse("the 8 Gen 3 does not use it", ModelCatalog.WAN22.chipBlocked(gen3))
        } finally {
            DeviceProbe.hmxI8BadForTest(false)
        }
    }

    /**
     * ⚠⚠ Removed 2026-12-24 (GitHub #219): `wanKeepsItsRouteOnAnotherChipWhoseSelfTestFailed` pinned REG-4, a phone whose fp16
     * self-test failed keeping Wan on fp16 HMX, which is the flat clip of #219. The owner's call replaced it: the 8s chips' INT8
     * route there, refused when INT8 fails too ([Gh219WanRouteJvmTest.everyV73ToV81ChipWhoseFp16FailedTakesTheInt8Route]). The picture
     * models' control it carried is [Gh219WanRouteJvmTest.noPictureModelChangesRoute].
     */

    /** ⭐ The flows follow their model: Text to video, Image to video and Motion transfer open on every v73 chip, the 14B's and H3's do not. */
    @Test
    fun theWanFlowsOpenOnEveryV73Chip() {
        val open = setOf(com.abrah.nightmare.canvas.T2V, com.abrah.nightmare.canvas.I2V, com.abrah.nightmare.canvas.MOTION)
        val closed = setOf(com.abrah.nightmare.canvas.H3REF, com.abrah.nightmare.canvas.T2V14)
        for (r in com.abrah.nightmare.canvas.RECIPES.filter { it.id in open + closed }) {
            for (soc in listOf("SM8635", "SM8735", "SM8550", "SM7675", "SM7750")) assertEquals("${r.id} on $soc", r.id in open, r.runsOnDevice(caps(soc)))
            assertEquals("${r.id} asks an 8 Gen 3 what it did", r.minArch, r.floorOn(DeviceProbe.Caps(arch = 75, vtcmMb = 8, measured = true, soc = "SM8650")))
        }
    }

    /** ⭐ Wan and MOSS run on all of v73, so every phone reads "8 Gen 2+"; the 14B still reads "8 Gen 3+". */
    @Test
    fun theBadgeSays8Gen2WhereAllOfV73Runs() {
        val s = caps("SM8635")
        val gen3 = DeviceProbe.Caps(arch = 75, vtcmMb = 8, measured = true, soc = "SM8650")
        val wan = com.abrah.nightmare.canvas.RECIPES.first { it.id == com.abrah.nightmare.canvas.I2V }
        assertEquals("8 Gen 2+", com.abrah.nightmare.ui.flowChipLabel(wan, s))
        assertEquals("8 Gen 2+", com.abrah.nightmare.ui.flowChipLabel(wan, gen3))
        val moss = ModelCatalog.all.first { it.family == Family.MOSS && it.buildFor(s) != null }
        assertEquals("8 Gen 2+", com.abrah.nightmare.ui.modelChipLabel(moss, s))
        assertEquals("8 Gen 2+", com.abrah.nightmare.ui.modelChipLabel(moss, gen3))
    }

    /** ⭐ v73 maps less than v75, so a clip streams at 2.0 there, and the size a new flow opens on fits it. */
    @Test
    fun aWanClipStreamsAtTwoGibOnV73() {
        val wan = com.abrah.nightmare.npu.WanVideoNode
        val ram = 12L shl 30
        fun budget(arch: Int) = DitMemoryPlan.videoBudget(wan.pinnedBytes(832, 480, 49), ram, arch, false, wan.TURBO)
        assertEquals("2.0", budget(73))
        assertEquals("2.75", budget(75))
        assertNull(budget(79))
        assertTrue(wan.fitsPhone(832, 480, 49, 0, ram, 73))
        assertTrue("measured, x49", wan.fitsPhone(1280, 704, 49, 0, ram, 73))
        assertFalse("the control: 5 s at 704p does not", wan.fitsPhone(1280, 704, 121, 0, ram, 73))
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
            // ⚠ This row said "not offered, nothing set" until 1.6.471 (engine `wan212`).
            Case("Wan on an 8s Gen 4", ModelCatalog.WAN22, caps("SM8735"), false, i8All + (BackendProcess.W8A8_Q4_1_KEY to "1")),
            Case("Wan 14B on an 8s Gen 4 (not offered)", ModelCatalog.WAN22_A14B_I2V, caps("SM8735"), false, emptyMap()),
            Case("Iris on an 8s Gen 4 (blocked)", ModelCatalog.byId("iris_3b_turbo")!!, caps("SM8735"), false, emptyMap()),
        )
        try {
            for (c in cases) {
                DeviceProbe.hmxI8BadForTest(c.i8Bad)
                assertEquals(c.what, c.env, BackendProcess.hmxEnv(c.spec, c.caps))
                assertEquals(c.what, BackendProcess.I8ONLY_KEY in c.env, c.spec.i8HmxOn(c.caps))
                assertEquals(c.what, c.env - BackendProcess.W8A8_Q4_1_KEY == i8All, BackendProcess.int8Decode(c.spec, c.caps))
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
        // ⭐ Z-Image's the same (Telegram #9493: 295 s of 452 were the full VAE on the CPU); without the file, the full one as before.
        val zimage = ModelCatalog.byId("z_image_turbo")!!
        val z = BackendProcess.hmxEnv(zimage, caps("SM8635"), "/x/taef1.safetensors")
        assertEquals("/x/taef1.safetensors", z["NM_DIT_TAESD"])
        assertNull("the decode stays on the NPU", z["NM_DIT_BACKEND"])
        assertEquals(mapOf("NM_DIT_BACKEND" to BlankDiagnosis.CPU_VAE), BackendProcess.hmxEnv(zimage, caps("SM8635")).filterKeys { it.startsWith("NM_") })
        assertTrue("the 8 Gen 3 is left as it was", BackendProcess.hmxEnv(zimage, caps("SM8650"), "/x/t").isEmpty())
        assertEquals(DitGpu.TAEF1, DitGpu.int8Tae(zimage))
        assertNull(DitGpu.int8Tae(ModelCatalog.byId("moss_image")!!))
        assertTrue(BackendProcess.hmxEnv(anima, caps("SM8550"), "/x/t").isEmpty())
    }
}
