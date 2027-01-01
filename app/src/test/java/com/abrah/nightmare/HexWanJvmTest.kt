package com.abrah.nightmare

import com.abrah.nightmare.canvas.RECIPES
import com.abrah.nightmare.canvas.T2V
import com.abrah.nightmare.npu.WanVideoNode
import com.abrah.nightmare.ui.GEN1_LABEL
import com.abrah.nightmare.ui.flowChipLabel
import com.abrah.nightmare.ui.modelChipLabel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ Wan 2.2 Turbo on an 8 Gen 1 through HexAnima's kernels ([HexAnima.wantsWan]): who gets it, what it offers, its pack.
 *
 * ⚠ Pure JVM: the route is decided by the chip and the switch, so nothing here needs a device.
 */
class HexWanJvmTest {

    private val gb = 1L shl 30
    private fun caps(soc: String, arch: Int, ram: Long = 12 * gb) =
        DeviceProbe.Caps(arch = arch, vtcmMb = 8, measured = false, soc = soc, ramBytes = ram)

    private val gen1 = caps("SM8450", 69)
    private val wan = ModelCatalog.WAN22

    @After
    fun reset() {
        Prefs.hexAnimaForce = false
        Prefs.v69Npu = true
    }

    @Test
    fun onlyWanTurboOnAnEightGenOneWhileTheSwitchIsOn() {
        assertEquals("the id is the catalogue's", wan, ModelCatalog.byId(HexAnima.WAN_ID))
        for (soc in listOf("SM8450", "SM8475")) {
            assertTrue(soc, HexAnima.wants(wan, caps(soc, 69)))
            assertNotNull(soc, wan.buildFor(caps(soc, 69)))
            assertEquals(soc, "NPU", com.abrah.nightmare.ui.routeOf(wan, caps(soc, 69)))
            for (other in ModelCatalog.video - wan) assertNull("${other.id} on $soc", other.buildFor(caps(soc, 69)))
        }
        // The controls: v69 without HexAnima's kernels, and chips that run our own engine.
        assertNull("the 7+ Gen 2", wan.buildFor(caps("SM7475", 69)))
        assertFalse("the 8 Gen 2 runs it on our own engine", HexAnima.wants(wan, caps("SM8550", 73)))
        assertFalse(HexAnima.wants(wan, caps("SM8750", 79)))
        Prefs.v69Npu = false
        assertNull("the switch off: our own engine hangs there", wan.buildFor(gen1))
    }

    @Test
    fun itsTwoFlowsOpenThereAndNowhereNew() {
        val t2v = RECIPES.first { it.id == T2V }
        assertTrue(t2v.runsOnDevice(gen1))
        assertEquals(GEN1_LABEL, flowChipLabel(t2v, gen1))
        // The 8 Gen 2 opens them on our own engine, under its own badge.
        assertTrue("the 8 Gen 2", t2v.runsOnDevice(caps("SM8550", 73)) && !t2v.gen1RunsOn(caps("SM8550", 73)))
        Prefs.v69Npu = false
        assertFalse(t2v.runsOnDevice(gen1))
    }

    /** ⭐ Every size and length it lets through fits `wanrun`'s 6,016 rows. */
    @Test
    fun everyClipItOffersFitsTheRunner() {
        val p = WanVideoNode.turboHere(gen1)
        assertEquals(mapOf("0.4" to 9, "1" to 25, "2" to 49), WanVideoNode.gen1Lengths(gen1))
        assertEquals("8 GB stops at 1 s", listOf(9, 25), WanVideoNode.gen1Lengths(caps("SM8450", 69, 8 * gb)).values.toList())
        for ((asked, frames) in listOf("0.4" to 9, "1" to 25, "2" to 49, "5" to 49, "0" to 9, null to 25, "x" to 25)) {
            assertEquals("$asked s", frames, WanVideoNode.gen1Frames(asked, gen1))
        }
        assertEquals(832 to 480, WanVideoNode.fitArea(832, 480, widthMoved = true, p))
        assertEquals(5_070L, WanVideoNode.tokens(832, 480, 49, p))
        for (w in 320..1280 step 32) {
            val (fw, fh) = WanVideoNode.fitArea(w, 1280, widthMoved = true, p)
            assertTrue("$fw x $fh", WanVideoNode.tokens(fw, fh, 49, p) <= 6_016L)
        }
        assertEquals("elsewhere nothing changes", WanVideoNode.TURBO, WanVideoNode.turboHere(caps("SM8750", 79)))
    }

    @Test
    fun anEightGigabytePhoneDecodesInTiles() {
        assertEquals(0, WanVideoNode.vaeTileFor(832, 480, WanVideoNode.turboHere(gen1)))
        // The CPU decode there: 1 s (7 latent frames) in one tile in time; a phone with less RAM, and every other route, keep tiles of 6.
        assertTrue("temporal_tile_frames=8," in WanVideoNode.turboHere(gen1).tiling)
        assertEquals(WanVideoNode.TILING, WanVideoNode.turboHere(caps("SM8450", 69, 8 * gb)).tiling)
        assertEquals(WanVideoNode.TILING, WanVideoNode.TURBO.tiling)
        assertTrue(WanVideoNode.vaeTileFor(832, 480, WanVideoNode.turboHere(caps("SM8450", 69, 8 * gb))) > 0)
    }

    /** ⭐ Wan's NPU decoder (engine `dit/232`): the chip's own context, offered to the engine only when both files are whole. */
    @Test
    fun theNpuDecoderIsOfferedOnlyWhole() {
        assertEquals(HexAnima.WAN_VAE, HexAnima.wanVaeFor(gen1))
        assertEquals(HexAnima.WAN_VAE_V79, HexAnima.wanVaeFor(caps("SM8750", 79)))
        assertNull("no context for its arch", HexAnima.wanVaeFor(caps("SM8550", 73)))
        for (f in listOf(HexAnima.WAN_VAE, HexAnima.WAN_VAE_V79, HexAnima.WAN_VAERUN)) {
            assertTrue(f.file, f.bytes > 100_000 && Regex("[0-9a-f]{64}").matches(f.sha256))
        }
        val dir = java.io.File(System.getProperty("java.io.tmpdir"), "route-${System.nanoTime()}").apply { mkdirs() }
        val lib = java.io.File(dir, "lib").apply { mkdirs() }
        fun put(f: HexAnima.WanFile, short: Long = 0) {
            val out = java.io.File(dir, f.file)
            java.io.RandomAccessFile(out, "rw").use { raf -> raf.setLength(f.bytes - short) }
        }
        try {
            assertTrue("nothing here: the CPU", HexAnima.wanVaeEnv(dir, lib, gen1).isEmpty())
            put(HexAnima.WAN_VAE)
            assertTrue("no runner", HexAnima.wanVaeEnv(dir, lib, gen1).isEmpty())
            put(HexAnima.WAN_VAERUN, short = 1)
            assertTrue("half a runner", HexAnima.wanVaeEnv(dir, lib, gen1).isEmpty())
            put(HexAnima.WAN_VAERUN)
            assertEquals(
                mapOf(
                    "NM_WAN_VAERUN" to java.io.File(dir, HexAnima.WAN_VAERUN.file).absolutePath,
                    "NM_WAN_VAE_CTX" to java.io.File(dir, HexAnima.WAN_VAE.file).absolutePath,
                    "NM_WAN_QNN_DIR" to lib.absolutePath,
                ),
                HexAnima.wanVaeEnv(dir, lib, gen1),
            )
            assertTrue("another chip's context", HexAnima.wanVaeEnv(dir, lib, caps("SM8750", 79)).isEmpty())
            try {
                HexAnima.animaVaeOff = true
                assertTrue("switched off for an A/B", HexAnima.wanVaeEnv(dir, lib, gen1).isEmpty())
            } finally {
                HexAnima.animaVaeOff = false
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    /** ⭐ The engine lives on after a runner failed: an older clip's failure is not this one's. */
    @Test
    fun onlyTheNewestClipsFailureIsRead() {
        val failed = "[ ERROR ] [dit] wan extern: a step failed (silent); its log: x"
        assertEquals("a step failed (silent)", HexAnima.wanFailure(listOf("Video Rcvd: P:a", failed)))
        assertNull(HexAnima.wanFailure(listOf("Video Rcvd: P:a", failed, "Video Rcvd: P:b", "generate_video failed")))
    }

    @Test
    fun everyFamilyHasItsOwnKernelFolder() {
        val ids = listOf(HexAnima.WAN_ID, HexAnima.MOSS_ID, "anima_turbo_1_1")
        assertEquals(listOf("wan", "moss", "anima"), ids.map { HexAnima.skelFamily(ModelCatalog.byId(it)) })
        assertTrue("an asset without them is fetched again", HexAnima.RUNNERS.containsAll(listOf("wanrun", "wanconv")))
    }

    /**
     * ⭐ A model row's chip badge says "8 Gen 1" where only that route runs it, like its flow's ([flowChipLabel]):
     * MOSS-Image SFT and Wan Turbo read "8 Gen 2+" on the 8 Gen 1 that ran them.
     */
    @Test
    fun aModelOnlyTheEightGenOneRouteRunsReadsEightGenOne() {
        val moss = ModelCatalog.byId(HexAnima.MOSS_ID)!!
        for (spec in listOf(moss, wan)) {
            assertNotNull(spec.id, spec.buildFor(gen1))
            assertEquals(spec.id, GEN1_LABEL, modelChipLabel(spec, gen1))
        }
        Prefs.v69Npu = false
        assertEquals("the switch off: no route", "8 Gen 2+", modelChipLabel(moss, gen1))
    }
}
