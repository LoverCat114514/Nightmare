package com.abrah.nightmare

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * ⭐ GitHub #104: which renders take HexAnima's v69 route ([HexAnima.wants]) and when a model's converted tiles count as
 * there ([HexAnima.animaTiles]). The route is the 8 Gen 1's only (HexAnima's chips), Anima only.
 *
 * ⭐ Ported from upstream 1.6.382 (`app/src/test/java/com/abrah/nightmare/HexAnimaTest.kt`); the MOSS-SFT cases (#11) are
 * not here — that part of the route (the `mossconv` pack) is not ported.
 */
class HexAnimaTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun caps(soc: String, arch: Int) = DeviceProbe.Caps(arch = arch, vtcmMb = 8, measured = false, soc = soc)

    @After
    fun reset() {
        Prefs.hexAnimaForce = false
    }

    @Test
    fun onlyAnEightGenOneTakesTheRouteForAnima() {
        val anima = ModelCatalog.byId("anima_turbo_1_1")
        val klein = ModelCatalog.all.first { it.family == Family.FLUX2 }
        for (soc in listOf("SM8450", "SM8475")) {
            assertTrue(soc, HexAnima.wants(anima, caps(soc, 69)))
            assertFalse("other DiT families stay on the GPU or CPU: $soc", HexAnima.wants(klein, caps(soc, 69)))
        }
        // ⚠ The 7+ Gen 2 measures v69 too, but HexAnima lists only the two (design §8 Q9).
        assertFalse(HexAnima.wants(anima, caps("SM7475", 69)))
        assertFalse(HexAnima.wants(anima, caps("SM8750", 79)))
    }

    /**
     * ⭐ Round 2 (a tester's 8 Gen 1, 2026-12-13): the route counts as the NPU everywhere "CPU only" is decided, the run
     * log's warning and the card's badge; with the switch off they say CPU again.
     */
    @Test
    fun theRouteIsTheNpuNotTheCpu() {
        val anima = ModelCatalog.byId("anima_turbo_1_1")!!
        val gen1 = caps("SM8450", 69)
        try {
            assertFalse("no 'its NPU cannot run this model'", SdSampler.FLUX2.ditAllOnCpu(anima, gen1))
            assertEquals("NPU", com.abrah.nightmare.ui.routeOf(anima, gen1))
            Prefs.v69Npu = false
            assertEquals("CPU", com.abrah.nightmare.ui.routeOf(anima, gen1))
        } finally {
            Prefs.v69Npu = true
        }
    }

    @Test
    fun theHarnessForceIsHowTheS25TestsIt() {
        Prefs.hexAnimaForce = true
        assertTrue(HexAnima.wants(ModelCatalog.byId("anima_turbo_1_1"), caps("SM8750", 79)))
    }

    @Test
    fun tilesCountOnlyWhenWholeAndFinished() {
        val model = tmp.newFolder("anima_turbo_1_1")
        val t = File(model, HexAnima.ANIMA_TILES).apply { mkdirs() }
        File(t, "small.bin").writeText("x")
        for (i in 0 until 28) File(t, "blk%02d.bin".format(i)).writeText("x")
        assertNull("no .done: a conversion that died half way", HexAnima.animaTiles(model))
        File(t, ".done").writeText("dit.gguf")
        assertEquals(t, HexAnima.animaTiles(model))
        File(t, "blk27.bin").delete()
        assertNull("27 blocks is neither 2B nor 2.9B", HexAnima.animaTiles(model))
    }

    /**
     * ⭐ The route's own rules, as pure functions of the chip: HexAnima lists two chips, and the switch is on by
     * default (a failure turns it off, not the other way round).
     */
    @Test
    fun theRouteListsTwoChipsAndIsOnByDefault() {
        assertEquals(setOf("SM8450", "SM8475"), HexAnima.SOCS)
        assertTrue(HexAnima.chip(caps("SM8450", 69)))
        assertTrue(HexAnima.chip(caps("sm8475", 69)))
        assertFalse(HexAnima.chip(caps("SM8550", 75)))
        assertTrue("the switch is on until a failure turns it off", Prefs.v69Npu)
    }

    /**
     * ⭐⭐ Round 2: MOSS-Image SFT is offered on an 8 Gen 1 while the route is on (it was dimmed: "cannot download it"),
     * and the 4-step entry only under the harness's force (it holds the same SFT files).
     */
    @Test
    fun mossSftTakesTheRouteAndTheFourStepOnlyUnderForce() {
        val moss = ModelCatalog.byId(HexAnima.MOSS_ID)!!
        val four = ModelCatalog.byId("moss_image_4step")!!
        val gen1 = caps("SM8450", 69)
        assertTrue("MOSS SFT is the route's own", HexAnima.wantsMossSpec(moss))
        assertFalse("the 4-step entry is not, without the force", HexAnima.wantsMossSpec(four))
        assertTrue(HexAnima.wants(moss, gen1))
        assertFalse("the 4-step entry stays on the GPU or CPU", HexAnima.wants(four, gen1))
        // ⚠ Under the harness's force the 4-step entry takes it too (the S25's test).
        Prefs.hexAnimaForce = true
        assertTrue(HexAnima.wantsMossSpec(four))
        assertTrue(HexAnima.wants(four, gen1))
    }

    /**
     * ⭐⭐ Round 2: Anima's NPU decoder context per chip: v69 for the route, v79 only for the S25's tests, else the CPU.
     *
     * ⚠⚠ MOSS's context is v69 only: on the S25 it ran and returned zeros (a grey picture), so only the 8 Gen 1 uses it.
     */
    @Test
    fun theDecoderContextFollowsTheChip() {
        assertEquals(HexAnima.ANIMA_VAE, HexAnima.animaVaeFor(caps("SM8450", 69)))
        assertEquals(HexAnima.ANIMA_VAE, HexAnima.animaVaeFor(caps("SM8475", 69)))
        assertEquals(HexAnima.ANIMA_VAE_V79, HexAnima.animaVaeFor(DeviceProbe.Caps(arch = 79, vtcmMb = 8, measured = true, soc = "SM8750")))
        assertNull(HexAnima.animaVaeFor(DeviceProbe.Caps(arch = 73, vtcmMb = 8, measured = true, soc = "SM8550")))
        // ⚠ MOSS's context is v69 only: on the S25 it ran and returned zeros (a grey picture), so only the 8 Gen 1 uses it.
        assertTrue(HexAnima.mossVaeOn(caps("SM8450", 69)))
        assertFalse(HexAnima.mossVaeOn(DeviceProbe.Caps(arch = 79, vtcmMb = 8, measured = true, soc = "SM8750")))
    }

    /**
     * ⭐⭐ Round 2: the MOSS pack's own room, said before minutes of work: 12.2 GB written, plus the decoder context.
     *
     * ⚠ The originals stay (the user's rule, 2026-12-13): the pack is a COPY, so the phone needs the room twice.
     */
    @Test
    fun theMossPackAsksForItsOwnRoom() {
        assertEquals(12_800_000_000L, HexAnima.MOSS_PACK_ROOM)
        // ⚠ The originals are NOT replaced (the user turned that off until a tester confirms a clean picture).
        assertFalse(HexAnima.SLIM_MOSS)
        assertEquals("the pack lives beside the model's own files", "v69moss", HexAnima.MOSS_PACK)
    }

    /**
     * ⭐ Round 2: every runner the asset holds is checked, not just `animad` — a Round 1 sideload had no `vaerun`, so
     * the NPU decoder was never offered and the CPU decoded with no word why.
     */
    @Test
    fun everyRunnerIsChecked() {
        assertTrue("the NPU decoder's runner is one of them", HexAnima.RUNNERS.contains("vaerun"))
        assertTrue(HexAnima.RUNNERS.contains("animad"))
        assertTrue(HexAnima.RUNNERS.contains("mossconv"))
    }
}
