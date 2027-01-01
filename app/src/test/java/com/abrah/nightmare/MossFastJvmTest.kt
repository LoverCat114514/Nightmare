package com.abrah.nightmare

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ MOSS-Image SFT Fast ([ModelSpec.fasterOf]): the 4-step model with its LoRA in the file. A new download on the 8 Elite gets
 * it; every other chip keeps the 4-step entry; the pair's other member is what a flow runs on when only that one is here.
 *
 * ⚠⚠ **Pure JVM on purpose.** Every rule here is a function of plain values ([DeviceProbe.Caps]) and the catalogue, so no
 * phone and no Context is needed — the upstream test is Robolectric, and this machine cannot run those.
 */
class MossFastJvmTest {

    private val fast get() = ModelCatalog.byId(ModelCatalog.MOSS_FAST)!!
    private val four get() = ModelCatalog.byId("moss_image_4step")!!
    private val sft get() = ModelCatalog.byId("moss_image")!!
    private val elite = DeviceProbe.Caps(79, 8, true, "SM8750", ramBytes = 11L shl 30)
    private val others = listOf("SM8650", "SM8850", "SM8550", "SM8635", "SM8735").map {
        DeviceProbe.Caps(DeviceProbe.SOC_TO_ARCH.getValue(it), 8, true, it, ramBytes = 11L shl 30)
    }

    @After
    fun reset() {
        ModelCatalog.forgetNotOnServer()
        DeviceProbe.measuredForTest(null)
    }

    /** ⭐ The entry itself: no run-time LoRA, and a file of the 4-step's size that only its checksum can tell apart. */
    @Test
    fun itRunsWithoutARunTimeLora() {
        assertNull(fast.ownLora)
        assertEquals(four.steps, fast.steps)
        assertTrue("a file of the 4-step's size must be checked by its bytes", fast.files.first { it.name == "dit.gguf" }.sha256?.length == 64)
        assertEquals("the trap this entry exists for", four.files.first().bytes, fast.files.first().bytes)
    }

    /** ⭐ Only the chip the file was timed on is offered it; everywhere else the 4-step model is the one to download. */
    @Test
    fun onlyTheMeasuredChipIsOfferedIt() {
        assertNotNull(fast.buildFor(elite))
        assertFalse(fast.hiddenHere(elite, here = false))
        assertEquals("8 Elite", com.abrah.nightmare.ui.modelChipLabel(fast, elite))
        assertTrue("one of the two for a new download", four.hiddenHere(elite, here = false))
        assertFalse("an installed one keeps its card", four.hiddenHere(elite, here = true))
        for (c in others + elite.copy(soc = "SM9999", arch = 81)) {
            assertNull(c.soc, fast.buildFor(c))
            assertTrue(c.soc, fast.hiddenHere(c, here = false))
            assertFalse(c.soc, four.hiddenHere(c, here = false))
            assertSame(c.soc, four, ModelCatalog.toDownload(fast, c))
            assertSame(c.soc, four, ModelCatalog.toDownload(four, c))
        }
        assertSame(fast, ModelCatalog.toDownload(four, elite))
        assertSame("no pair", sft, ModelCatalog.toDownload(sft, elite))
    }

    /** ⭐ The faster file is offered before the 4-step model where it is measured ([Recommended]). */
    @Test
    fun theRecommendationTakesTheFasterFileWhereItIsOffered() {
        assertTrue(ModelCatalog.offersFaster(fast, elite))
        DeviceProbe.measuredForTest(elite)
        assertEquals("the merged file first", ModelCatalog.MOSS_FAST, Recommended.picks(elite).first { it.role == Recommended.Role.QUALITY }.spec.id)
    }

    /** ⭐ The pair's other member, when the model a flow names is not here but its pair is ([ModelCatalog.hereInstead]). */
    @Test
    fun aFlowNamingEitherRunsOnTheOneThatIsHere() {
        // ⚠ [hereInstead] asks the disk, so it needs a Context: the pair itself is checked here, and the
        // disk half is the upstream Robolectric test's job (this machine cannot run those).
        assertSame("the pair's other member", fast, ModelCatalog.fasterFileOf(four.id))
        assertNull("no pair", ModelCatalog.fasterFileOf(sft.id))
        assertNull("no pair", ModelCatalog.fasterFileOf("z_image_turbo"))
    }

    /** ⚠ The server without the merged file: the 4-step model is downloaded in its place, and offered again ([olderInstead]). */
    @Test
    fun withoutTheFileOnTheServerTheOldOneIsDownloaded() {
        val older = ModelCatalog.olderInstead(fast)
        assertSame(four, older)
        assertFalse("offered again", four.hiddenHere(elite, here = false))
        assertTrue("the file the server does not have is not offered", fast.hiddenHere(elite, here = false))
        assertSame(four, ModelCatalog.toDownload(fast, elite))
        assertNull("any other model has no pair", ModelCatalog.olderInstead(sft))
    }
}
