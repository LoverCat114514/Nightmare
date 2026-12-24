package com.abrah.nightmare

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐ [DitRoute] (TG-028, TG-037, the user 2026-12-13): on a chip whose NPU runs DiTs without HMX, every model of a
 * family measured on the GPU takes it by default, imports included; and a per-model Run on pick that this phone can do
 * wins, while one it cannot is never applied.
 *
 * ⚠⚠ **Pure JVM on purpose.** The pick is a plain map ([DitRoute.setForTest]) and the phone is a plain value
 * ([DeviceProbe.Caps]); nothing here needs a Context. ⚠ A Robolectric test of this file could not run on an arm64
 * build machine (`DefaultNativeRuntimeLoader.ensureLoaded`: "The Robolectric native runtime is not supported on
 * Linux (aarch64)"), and a rule that only ever runs on a desktop is a rule nobody checks.
 */
class DitRouteTest {

    private val s8g4 = DeviceProbe.Caps(arch = 73, vtcmMb = 8, measured = true, soc = "SM8735", ramBytes = 11L shl 30)
    private val s25 = DeviceProbe.Caps(arch = 79, vtcmMb = 8, measured = true, soc = "SM8750", ramBytes = 11L shl 30)
    private val v69 = DeviceProbe.Caps(arch = 69, vtcmMb = 8, measured = true, soc = "SM8450", ramBytes = 11L shl 30)
    private val klein4 = ModelCatalog.byId("flux2_klein_4b")!!

    /** A FLUX.2 import, as [CustomModels] builds one: no builds, its weights first in [ModelSpec.requiredFiles]. */
    private fun import(weights: String, family: Family = Family.FLUX2) = ModelSpec(
        id = "my_import", label = "My import", family = family, backendType = ModelCatalog.KLEIN,
        builds = emptyList(), prompt = "", negative = "", isCustom = true,
        requiredFiles = listOf(weights, "llm.gguf", "vae.safetensors", "tokenizer.json"),
    )

    @After
    fun reset() {
        DitGpu.openClForTest = null
        DitRoute.setForTest(emptyMap())
        DitRoute.trialFamilies = emptySet()
        Prefs.setDitGpuForTest(false)
        Prefs.setDitInt8HmxForTest(true)
        DeviceProbe.hmxBadForTest(false)
        DeviceProbe.hmxI8BadForTest(false)
    }

    /** ⭐ TG-028: an imported or Mr.J Klein (a GGUF) on an 8s Gen 4 renders on the GPU, as the catalogue Klein does. */
    @Test
    fun anImportOfAMeasuredFamilyTakesTheGpuWhereHmxIsOff() {
        DitGpu.openClForTest = true
        // ⚠ The 8s Gen 4 and 8s Gen 3 turn the GPU switch ON by default ([Prefs.ditGpuDefault]): with HMX off there,
        // the NPU is 25 to 45 times slower for big matmuls (GitHub #105).
        // ⚠ Set by hand here: since 1.6.471 Klein 4B and its imports take the NPU's INT8 unit on an 8s chip under Auto ([DitRoute.npuFirst]).
        Prefs.setDitGpuForTest(true, setByHand = true)
        val gguf = import(CustomModels.DIT_GGUF)
        assertTrue("the 8s Gen 4 runs DiTs without HMX", s8g4.ditNoHmx)
        assertTrue(DitGpu.runs(gguf, s8g4))
        assertFalse("an fp8 safetensors: the Adreno has no FP8", DitGpu.runs(import(ModelSpec.DIT_WEIGHTS), s8g4))
        assertFalse("the S25's HMX works: the NPU as before", DitGpu.runs(gguf, s25))
        assertFalse("a family not measured on the GPU stays on the NPU", DitGpu.runs(import(CustomModels.DIT_GGUF, Family.MOSS), s8g4))
        // ⚠ A family tried by the diagnostic file is treated as measured, for measuring it.
        DitRoute.trialFamilies = setOf(Family.MOSS)
        assertTrue(DitGpu.runs(import(CustomModels.DIT_GGUF, Family.MOSS), s8g4))
    }

    /**
     * ⭐ GitHub #212 (the user, 2026-12-22): Klein on an 8s chip runs on the NPU's INT8 unit by default. A GPU chosen by hand
     * stays, and so does the GPU default where INT8 does not work, or for a model that is not Klein 4B.
     */
    @Test
    fun kleinOnAn8sChipTakesTheNpuUnlessTheGpuWasChosen() {
        DitGpu.openClForTest = true
        Prefs.ditGpuForTest(on = true, byHand = false)
        val s8g3 = s8g4.copy(soc = "SM8635", vtcmMb = 4)
        val gguf = import(CustomModels.DIT_GGUF)
        val k9 = ModelCatalog.byId("flux2_klein_9b")!!
        for (c in listOf(s8g4, s8g3)) for (m in listOf(klein4, gguf)) {
            assertFalse("${m.id} on ${c.soc}", DitGpu.runs(m, c))
            assertEquals("NPU INT8", com.abrah.nightmare.ui.autoRouteOf(m, c))
        }
        assertTrue("Klein 9B is not measured on INT8: the GPU (#105)", DitGpu.runs(k9, s8g4))
        assertTrue("an imported 9B too", DitGpu.runs(gguf.copy(ownDitParts = true), s8g4))
        assertTrue("the GPU engine stays installed", DitGpu.wanted(s8g4))
        assertTrue("the S25 with the switch on, as before", DitGpu.runs(klein4, s25))
        DitRoute.setForTest(mapOf(klein4.id to RunOn.GPU))
        assertTrue("picked under Run on", DitGpu.runs(klein4, s8g4))
        DitRoute.setForTest(emptyMap())
        DeviceProbe.hmxI8BadForTest(true)
        assertTrue("its INT8 self-test failed: the GPU, not the NPU without HMX", DitGpu.runs(klein4, s8g4))
        DeviceProbe.hmxI8BadForTest(false)
        Prefs.ditGpuForTest(on = true, byHand = true)
        assertTrue("the switch set by hand", DitGpu.runs(klein4, s8g4))
    }

    /** ⭐ A Run on pick this phone can do wins over Auto; one it cannot (with the reason) is never applied. */
    @Test
    fun aPickWinsWhenThePhoneCanDoIt() {
        DitGpu.openClForTest = true
        val gguf = import(CustomModels.DIT_GGUF)
        assertFalse("Auto on the S25, switch off: the NPU", DitGpu.runs(gguf, s25))
        DitRoute.setForTest(mapOf(gguf.id to RunOn.GPU))
        assertTrue("picked GPU", DitGpu.runs(gguf, s25))
        assertTrue("one model on the GPU fetches the GPU engine", DitGpu.wanted(s25))
        assertFalse("…but does not move another model's Auto there", DitGpu.runs(klein4, s25))
        DitRoute.setForTest(mapOf(gguf.id to RunOn.CPU))
        assertTrue(DitRoute.cpu(gguf, s25))
        assertFalse(DitGpu.runs(gguf, s25))
        assertEquals("CPU", com.abrah.nightmare.ui.routeOf(gguf, s25))
        // ⚠ An NPU pick on an 8s Gen 4 with the GPU on: the NPU, as the person asked.
        Prefs.setDitGpuForTest(true, setByHand = true)
        DitRoute.setForTest(mapOf(gguf.id to RunOn.NPU))
        assertFalse(DitGpu.runs(gguf, s8g4))
        // ⭐ 2026-12-19: the 8s chips' NPU runs INT8 as its only matrix unit ([ModelSpec.i8HmxOn]), so the pill says so.
        assertEquals("NPU INT8", com.abrah.nightmare.ui.routeOf(gguf, s8g4))
        // ⚠ Auto on that chip: the GPU, for a model of a family measured there (TG-028).
        DitRoute.setForTest(mapOf(gguf.id to RunOn.AUTO))
        assertEquals("Auto would take the GPU", "GPU", com.abrah.nightmare.ui.autoRouteOf(gguf, s8g4))
    }

    /** ⭐ What cannot be done is said, and falls back to Auto. */
    @Test
    fun anImpossiblePickSaysWhyAndIsIgnored() {
        DitGpu.openClForTest = false
        val gguf = import(CustomModels.DIT_GGUF)
        assertEquals(DitRoute.No.NO_OPENCL, DitRoute.whyNot(gguf, RunOn.GPU, s25))
        DitRoute.setForTest(mapOf(gguf.id to RunOn.GPU))
        assertEquals(RunOn.AUTO, DitRoute.effective(gguf, s25))
        DitGpu.openClForTest = true
        assertEquals(DitRoute.No.NOT_GGUF, DitRoute.whyNot(import(ModelSpec.DIT_WEIGHTS), RunOn.GPU, s25))
        assertEquals(DitRoute.No.UNTESTED, DitRoute.whyNot(import(CustomModels.DIT_GGUF, Family.MOSS), RunOn.GPU, s25))
        assertEquals(DitRoute.No.NPU_HANGS, DitRoute.whyNot(gguf, RunOn.NPU, v69))
        assertEquals(DitRoute.No.NO_NPU, DitRoute.whyNot(gguf, RunOn.NPU, s25.copy(qualcomm = false)))
        assertNull("the CPU runs anything", DitRoute.whyNot(gguf, RunOn.CPU, v69))
        assertNull(DitRoute.whyNot(gguf, RunOn.GPU, s25))
        assertFalse("video is not offered", DitRoute.offered(ModelCatalog.WAN22))
    }

    /** ⭐ The pick is kept per model, and Auto is the absence of one. */
    @Test
    fun aPickIsKeptPerModel() {
        assertEquals(RunOn.AUTO, DitRoute.choice("my_import"))
        DitRoute.setForTest(mapOf("my_import" to RunOn.CPU))
        assertEquals(RunOn.CPU, DitRoute.choice("my_import"))
        assertEquals("another model is untouched", RunOn.AUTO, DitRoute.choice("other_model"))
        DitRoute.setForTest(emptyMap())
        assertEquals(RunOn.AUTO, DitRoute.choice("my_import"))
    }

    /** ⭐ The run log's route line names the route and whether it was picked. */
    @Test
    fun theRouteLineSaysWhichRouteRan() {
        DitGpu.openClForTest = true
        val gguf = import(CustomModels.DIT_GGUF)
        assertEquals("route: GPU (Auto)", BackendProcess.routeLine(gguf, gpuRoute = true, s8g4))
        // ⭐ 2026-12-19: INT8 HMX on the 8s Gen 4 (its NPU has no other way); HMX off once its int8 self-test failed.
        assertEquals("route: NPU, INT8 HMX (Auto)", BackendProcess.routeLine(gguf, gpuRoute = false, s8g4))
        DeviceProbe.hmxI8BadForTest(true)
        assertEquals("route: NPU without HMX (Auto)", BackendProcess.routeLine(gguf, gpuRoute = false, s8g4))
        DeviceProbe.hmxI8BadForTest(false)
        DitRoute.setForTest(mapOf(gguf.id to RunOn.CPU))
        assertEquals("route: CPU (Run on: CPU)", BackendProcess.routeLine(gguf, gpuRoute = false, s25))
    }

    /** ⭐ The GPU route's free-RAM gate (GitHub #105's rule): Klein 9B's 4.5 GB + the 2 GB floor; unmeasured, no gate. */
    @Test
    fun theGpuGateIsTheFootprintPlusTheFloor() {
        val k9 = ModelCatalog.byId("flux2_klein_9b")!!
        assertEquals(6_500_000_000L, DitMemoryPlan.gpuNeed(DitMemoryPlan.Request(k9, gpu = true)))
        assertNull(DitMemoryPlan.gpuNeed(DitMemoryPlan.Request(klein4, gpu = true)))
        assertNull("not on the GPU, no gate", DitMemoryPlan.gpuNeed(DitMemoryPlan.Request(k9, gpu = false)))
    }
}
