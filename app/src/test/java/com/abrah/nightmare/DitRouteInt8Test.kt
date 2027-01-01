package com.abrah.nightmare

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐ [DitRoute]'s INT8 route (the user, 2026-12-19): Auto runs an approved family in INT8 wherever the INT8 row could
 * be picked, and the plain NPU pick is the way back to 16-bit.
 *
 * ⚠⚠ **Pure JVM on purpose.** The pick is a plain map ([DitRoute.setForTest]) and the phone is a plain value
 * ([DeviceProbe.Caps]); nothing here needs a Context. ⚠ A Robolectric test of this file could not run on an arm64
 * build machine (`DefaultNativeRuntimeLoader.ensureLoaded`: "The Robolectric native runtime is not supported on
 * Linux (aarch64)"), and a rule that only ever runs on a desktop is a rule nobody checks.
 */
class DitRouteInt8Test {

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
        DitRoute.int8ForTest = null
        Prefs.setDitGpuForTest(false)
        Prefs.setDitInt8HmxForTest(true)
        DeviceProbe.hmxBadForTest(false)
        DeviceProbe.hmxI8BadForTest(false)
    }

    /** ⭐ INT8 is offered per approved family, on a chip with fp16 HMX at v75-v81, and it sets the engine's switch. */
    @Test
    fun int8IsAPickForAnApprovedFamily() {
        val moss = ModelCatalog.byId("moss_image_4step")!!
        DitRoute.setForTest(mapOf(moss.id to RunOn.NPU_INT8))
        DitRoute.int8ForTest = emptySet()
        assertFalse("no row before the family is approved", RunOn.NPU_INT8 in DitRoute.rows(moss))
        assertFalse("and a stored pick is not applied", DitRoute.int8(moss, s25))
        DitRoute.int8ForTest = null
        for (f in listOf(Family.MOSS, Family.KREA2, Family.ANIMA_DIT, Family.FLUX2, Family.ZIMAGE)) {
            val all = ModelCatalog.all.filter { it.family == f }
            assertTrue("$f has a model", all.isNotEmpty())
            assertTrue("approved 2026-12-19: $f", all.all { RunOn.NPU_INT8 in DitRoute.rows(it) })
        }
        assertTrue(
            "nobody else",
            ModelCatalog.all.filter { it.family !in DitRoute.INT8_FAMILIES && it.id !in DitRoute.INT8_MODELS }.none { RunOn.NPU_INT8 in DitRoute.rows(it) },
        )
        assertEquals(mapOf(BackendProcess.W8A8_KEY to "1"), BackendProcess.hmxEnv(moss, s25))
        assertTrue("INT8" in BackendProcess.routeLine(moss, false, s25))
        assertFalse("the NPU, not the GPU", DitGpu.runs(moss, s25))
        val gen2 = s25.copy(arch = 73, soc = "SM8550")
        assertEquals(DitRoute.No.INT8_CHIP, DitRoute.whyNot(moss, RunOn.NPU_INT8, gen2))
        assertEquals("its NPU runs INT8 whatever is picked", DitRoute.No.INT8_ALWAYS, DitRoute.whyNot(moss, RunOn.NPU_INT8, s8g4))
        assertFalse(DitRoute.int8(moss, gen2))
    }

    /**
     * ⭐⭐ The user, 2026-12-19: Auto means INT8 wherever INT8 could be picked, 16-bit everywhere else; the NPU pick is the
     * way back to 16-bit. ⚠ Append-only: one row per model and chip.
     */
    @Test
    fun autoIsInt8WhereverInt8CouldBePicked() {
        DitGpu.openClForTest = true
        val fp8 = import(ModelSpec.DIT_WEIGHTS)
        val g3 = s25.copy(arch = 75, soc = "SM8650")
        val g5 = s25.copy(arch = 81, soc = "SM8850")
        val g6 = s25.copy(arch = 85, soc = "SM8975")
        data class Case(val what: String, val spec: ModelSpec, val caps: DeviceProbe.Caps, val int8: Boolean)
        val cases = listOf("moss_image_4step", "flux2_klein_4b", "flux2_klein_9b", "z_image_turbo", "anima_turbo_1_1")
            .map { Case("$it on an 8 Elite", ModelCatalog.byId(it)!!, s25, true) } +
            ModelCatalog.all.filter { it.family == Family.KREA2 }.map { Case("${it.id} on an 8 Elite", it, s25, true) } +
            listOf(
                Case("MOSS on an 8 Gen 3", ModelCatalog.byId("moss_image_4step")!!, g3, true),
                Case("MOSS on an 8 Elite Gen 5", ModelCatalog.byId("moss_image_4step")!!, g5, true),
                Case("MOSS on a v85, whose skel has no INT8", ModelCatalog.byId("moss_image_4step")!!, g6, false),
                Case("MOSS on an 8 Gen 2", ModelCatalog.byId("moss_image_4step")!!, s25.copy(arch = 73, soc = "SM8550"), false),
                Case("Klein on an 8s Gen 4 (its own INT8 route or the GPU)", klein4, s8g4, false),
                Case("Anima on an 8 Gen 1 (HexAnima)", ModelCatalog.byId("anima_turbo_1_1")!!, v69, false),
                Case("MOSS on a MediaTek", ModelCatalog.byId("moss_image_4step")!!, s25.copy(qualcomm = false), false),
                Case("an fp8 import", fp8, s25, true),
                Case("a Q4_0 import", import(CustomModels.DIT_GGUF), s25, true),
                Case("a 16-bit or K-quant import", fp8.copy(int8Helps = false), s25, false),
                Case("Iris, not approved", ModelCatalog.byId("iris_3b_turbo")!!, s25, false),
                Case("Wan, no Run on", ModelCatalog.WAN22, s25, false),
            )
        for (c in cases) {
            assertEquals(c.what, c.int8, DitRoute.autoInt8(c.spec, c.caps))
            assertEquals(c.what, c.int8, DitRoute.int8(c.spec, c.caps))
            // ⭐ The card, the popup and the live log name one mode.
            if (c.int8) assertEquals(c.what, "NPU INT8", com.abrah.nightmare.ui.routeOf(c.spec, c.caps))
            assertEquals(c.what, c.int8, BackendProcess.hmxEnv(c.spec, c.caps) == mapOf(BackendProcess.W8A8_KEY to "1"))
            if (c.int8) {
                assertEquals(c.what, "route: NPU, INT8 HMX (Auto)", BackendProcess.routeLine(c.spec, false, c.caps))
                // ⭐ The NPU pick is 16-bit again, and the CPU pick is no INT8 either.
                for (on in listOf(RunOn.NPU, RunOn.CPU)) assertFalse("${c.what}, ${on.name}", DitRoute.int8(c.spec, c.caps, on))
                assertEquals(c.what, "NPU", com.abrah.nightmare.ui.routeOf(c.spec, c.caps, RunOn.NPU))
            }
        }
    }

    /** ⭐ An import whose weights the INT8 products do not take (16-bit, a K-quant): the row is there, dimmed, and a pick is Auto. */
    @Test
    fun int8IsDimmedForAFileItCannotSpeedUp() {
        val fp8 = import(ModelSpec.DIT_WEIGHTS)
        assertNull(DitRoute.whyNot(fp8, RunOn.NPU_INT8, s25))
        val bf16 = fp8.copy(int8Helps = false)
        assertTrue(RunOn.NPU_INT8 in DitRoute.rows(bf16))
        assertEquals(DitRoute.No.INT8_WEIGHTS, DitRoute.whyNot(bf16, RunOn.NPU_INT8, s25))
        assertEquals(RunOn.AUTO, DitRoute.effective(bf16, s25, RunOn.NPU_INT8))
        assertFalse("…and Auto is 16-bit for it", DitRoute.int8(bf16, s25, RunOn.NPU_INT8))
        assertNull("the plain NPU is still offered", DitRoute.whyNot(bf16, RunOn.NPU, s25))
    }

    /** ⭐ The INT8 HMX choice is bound at launch but is not in the ContextKey: a changed one makes the running backend stale. */
    @Test
    fun aChangedInt8HmxChoiceMakesTheRunningBackendStale() {
        val gguf = import(CustomModels.DIT_GGUF)
        assertTrue(gguf.i8HmxOn(s8g4))
        assertFalse("launched on INT8, still wanted", BackendProcess.i8HmxStale(true, gguf, s8g4))
        Prefs.setDitInt8HmxForTest(false)
        assertTrue("switched off after the launch: relaunch", BackendProcess.i8HmxStale(true, gguf, s8g4))
        assertFalse("launched with it off, still off", BackendProcess.i8HmxStale(false, gguf, s8g4))
        Prefs.setDitInt8HmxForTest(true)
        assertTrue("switched on after an HMX-off launch: relaunch", BackendProcess.i8HmxStale(false, gguf, s8g4))
        assertFalse("the S25 never uses it", BackendProcess.i8HmxStale(false, gguf, s25))
    }
}
