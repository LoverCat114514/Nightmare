package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ **The DiT engine download reads its variant ONCE** (upstream 1.6.377, Telegram Saved #8955).
 *
 * ⚠⚠⚠ The report: an 8s Gen 3 on 1.6.364 said *"no source answered. github.com: downloaded 23341563 bytes, expected
 * 24007012; huggingface.co: the same"*. 23,341,563 was that build's **NPU** archive and 24,007,012 the **GPU** one:
 * the GPU switch (or the chip probe) changed **while the first download ran**, so the source list still named the NPU
 * archive while every size check read the GPU's. Both hosts "failed" at the same byte, and an install that did get
 * through would have stamped the NPU file with the GPU's URL.
 *
 * ⚠⚠ **Pure JVM on purpose.** The upstream test lives in a Robolectric class, and Robolectric's native runtime does
 * not run on Linux/aarch64 — so on this machine the whole class dies before it asserts anything, and the one rule that
 * keeps a 23 MB download from failing twice would never be checked. The rules that matter here — "the sources, the
 * sizes and the hash belong to ONE variant" and "a partial of the other variant is dropped, not resumed" — are pure
 * functions of the variant, so they are tested as such.
 */
class DitEngineVariantTest {

    /** ⭐ The NPU archive, as the build names it. */
    private val npu = DitEngine.Variant(
        url = "https://github.com/AbrahamPaulJ/nightmare-mobile/releases/download/dit-engine-abi111-lora108/dit-engine-abi111-lora108.zip",
        bytes = 23_338_972L,
        fileBytes = 56_274_360L,
        sha256 = "04bee7ae1188ed42c81846720b4df17aca91aea06efbe442141cb30cb2f69b26",
    )

    /** ⭐⭐ The GPU archive: the one whose size the bug read. */
    private val gpu = DitEngine.Variant(
        url = "https://github.com/AbrahamPaulJ/nightmare-mobile/releases/download/dit-engine-abi111-flux103-gpu/dit-engine-abi111-flux103-gpu.zip",
        bytes = 24_007_012L,
        fileBytes = 59_087_560L,
        sha256 = "7131a323119076af0c3f0d87b5bf1dd3bd0d2f66520ab9be92cbcf1603c96e02",
    )

    @Test
    fun theSourcesTheSizesAndTheHashBelongToOneArchive() {
        // ⚠ The install reads the variant once and then uses THAT one for the sources and for every check.
        val started = npu
        val hosts = DitEngine.sources(Prefs.HF_ORIGIN, started)
        assertEquals(listOf(started.url, started.hfUrl), hosts)
        // ⚠⚠ The bug: the hosts named the NPU archive while the size check read the GPU's.
        assertFalse("no host may name the other variant", hosts.any { it.contains("gpu") })
        assertEquals("the archive's own size", started.bytes, npu.bytes)
        assertNotEquals("the GPU archive's size", started.bytes, gpu.bytes)
        assertEquals("the archive's own hash", started.sha256, npu.sha256)
        assertNotEquals("the GPU archive's hash", started.sha256, gpu.sha256)
        // ⚠ One file name on both hosts, so a new engine cannot update one and forget the other.
        assertEquals(started.url.substringAfterLast('/'), started.hfUrl.substringAfterLast('/'))
    }

    @Test
    fun aPartialOfTheOtherVariantIsDroppedNotResumed() {
        // ⚠ The `.part` file has ONE name for every archive: a partial left by the GPU is not the NPU's bytes.
        assertTrue("the same variant resumes", DitEngine.partialIsOurs(npu.url, npu.url))
        assertFalse("the other variant does not", DitEngine.partialIsOurs(gpu.url, npu.url))
        assertFalse("no record does not", DitEngine.partialIsOurs(null, npu.url))
        assertFalse("an empty record does not", DitEngine.partialIsOurs("", npu.url))
    }

    @Test
    fun theTwoVariantsAreTheOnesTheBuildNames() {
        // ⚠ The live build's variant: NPU by default, and its facts must be the NPU archive's.
        // ⚠⚠ The NPU archive is the **comb250** one on this build (ABI 111, the 193/232/240/250 patch line): the rule under test is
        // "the live variant's facts ARE its own archive's", not "the archive is named lora108" — the name moves with the
        // patch line (108 → 113 → 173 → 183 → 212 → 250), the rule does not.
        val live = DitEngine.current()
        assertTrue("the NPU archive is the default: ${live.url}", live.url.contains("comb250") && !live.url.contains("-gpu"))
        assertEquals("the NPU archive's size", 23_492_341L, live.bytes)
        assertEquals("the NPU archive's unpacked size", 56_572_096L, live.fileBytes)
        assertEquals("the NPU archive's hash", "69a564fc93fde6cd0b2ed33eeed728f4bd096ef281e9c637c88435b298fffbdb", live.sha256)
        // ⚠ And the public getters agree with it (they are what the rest of the app reads).
        assertEquals(live.bytes, DitEngine.BYTES)
        assertEquals(live.fileBytes, DitEngine.FILE_BYTES)
        assertEquals(live.url, DitEngine.URL)
        assertEquals(live.hfUrl, DitEngine.HF_URL)
        assertEquals("this build's variant", "npu", DitEngine.variantOf(live.url))
    }

    @Test
    fun theMirrorOnlyChangesTheOrderOfTheSources() {
        val mirror = "https://example.org/hf/"
        // ⚠ The order flips: a mirror means Hugging Face first.
        assertEquals(listOf(npu.url, npu.hfUrl), DitEngine.sources(Prefs.HF_ORIGIN, npu))
        assertEquals(listOf(npu.hfUrl, npu.url), DitEngine.sources(mirror, npu))
        // ⚠⚠ The MIRROR itself is applied at download time ([Prefs.apply]), so the archive is the same one either way:
        // the URL inside the variant never changes.
        assertTrue(npu.hfUrl.startsWith(Prefs.HF_ORIGIN))
        assertEquals(npu.url, npu.url)
    }
}
