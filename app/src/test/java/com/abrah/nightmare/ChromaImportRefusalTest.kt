package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ GitHub #201: Chroma1-HD-Flash carries FLUX.2's four names and read as Klein 4B, so it is refused at the
 * header instead of copied and failed at Run. Klein itself still imports.
 *
 * ⚠ A PLAIN-JVM test on purpose: the header reading is pure string work, and Robolectric's NATIVE runtime does not
 * run on Linux/aarch64 (the phone this fork is built on), so a Robolectric runner would leave this file unrunnable
 * there. The same assertions live in [DitImportTest] for the desktop/CI runner.
 */
class ChromaImportRefusalTest {

    private val chroma = """{"double_blocks.0.img_attn.qkv.weight":{},"single_blocks.0.linear1.weight":{},"img_in.weight":{},""" +
        """"txt_in.weight":{},"distilled_guidance_layer.in_proj.weight":{},"distilled_guidance_layer.layers.0.in_layer.weight":{}}"""

    private val klein = """{"double_blocks.0.img_attn.qkv.weight":{},"single_blocks.0.linear1.weight":{},"img_in.weight":{},"txt_in.weight":{}}"""

    @Test
    fun chromaIsRefusedAndKleinStillImports() {
        assertEquals(CustomModels.ImportKind.Chroma, CustomModels.kindOfHeader(chroma))
        assertNull(CustomModels.ditFamilyOf(chroma))
        assertTrue(CustomModels.chromaProblem(chroma).orEmpty().contains("Chroma"))
        assertEquals(CustomModels.ImportKind.Checkpoint(Family.FLUX2), CustomModels.kindOfHeader(klein))
        assertNull(CustomModels.chromaProblem(klein))
    }

    /** ⚠ The refusal is a header read, so it must not cost a copy of a multi-GB file. */
    @Test
    fun aChromaHeaderIsRefusedBeforeAnythingIsCopied() {
        val e = runCatching {
            CustomModels.checkDit(CustomModels.DitHead(chroma, false, emptySet()), null)
        }.exceptionOrNull()
        assertTrue(e?.message.orEmpty().contains("Chroma"))
    }
}
