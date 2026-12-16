package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐ FLUX.1 Fill dev (GitHub #183) — the inpainting FLUX.1 — and the mask PICTURE on every inpaint node
 * (GitHub #179).
 *
 * ⚠⚠ **Pure JVM on purpose.** Upstream's version of this file is a Robolectric test, and Robolectric's native
 * runtime does not run on Linux/aarch64 — on this machine every Robolectric test in the suite dies before it
 * asserts anything, so a rule this important would never be checked. Everything asserted here is a pure
 * function of the catalogue, the sampler registry and a header string: nothing here needs a device.
 */
class FluxFillTest {

    /** A FLUX.1 Fill header: `img_in` 384 wide (the masked picture's again, plus the 8x8 mask as 256). */
    private val fillHeader = """{"double_blocks.0.img_attn.qkv.weight":{},"vector_in.in_layer.weight":{},""" +
        """"time_in.in_layer.weight":{},"img_in.weight":{"dtype":"F32","shape":[3072,384]},""" +
        """"guidance_in.in_layer.weight":{}}"""

    /**
     * ⭐ FLUX.1 Fill is told apart by its `img_in` (384 wide), in either dimension order; FLUX.1 dev's 64 is
     * not Fill, and a prefixed tensor name counts.
     */
    @Test
    fun fluxFillIsToldApartByItsImgIn() {
        assertTrue(CustomModels.isFluxFill(fillHeader))
        assertTrue("either dimension order", CustomModels.isFluxFill(fillHeader.replace("[3072,384]", "[384, 3072]")))
        assertFalse("FLUX.1 dev is not Fill", CustomModels.isFluxFill(fillHeader.replace("384", "64")))
        assertFalse(
            "prefixed names count, other numbers do not",
            CustomModels.isFluxFill(
                fillHeader.replace("\"img_in.weight\"", "\"model.diffusion_model.img_in.weight\"").replace("384", "128"),
            ),
        )
        assertTrue(
            "a prefixed name still counts",
            CustomModels.isFluxFill(fillHeader.replace("\"img_in.weight\"", "\"model.diffusion_model.img_in.weight\"")),
        )
    }

    /** ⭐⭐ The catalogue entry: Fill is inpaint only, borrows FLUX.1 dev's parts, and launches at guidance 30. */
    @Test
    fun theCatalogueEntryIsAFillModel() {
        val fill = ModelCatalog.byId(ModelCatalog.FLUX1_FILL)
        assertTrue("FLUX.1 Fill dev is in the catalogue", fill != null)
        fill!!
        assertTrue("Fill is a FILL model", fill.fill)
        assertEquals(Family.FLUX1, fill.family)
        assertEquals("Fill borrows FLUX.1 dev's parts", "flux1_dev", fill.partsFrom)
        // ⭐ Fill launches at BFL's guidance 30 (`dit/114`); FLUX.1 dev keeps the backend's 3.5.
        assertEquals("30", BackendProcess.ditGuidance(fill))
        assertEquals(null, BackendProcess.ditGuidance(ModelCatalog.byId("flux1_dev")))
        assertEquals(null, BackendProcess.ditGuidance(null))
    }

    /**
     * ⭐⭐ The registry: FLUX.1 has an inpaint type, Fibo 2.0's is built but HELD.
     *
     * ⚠ Fibo 2.0's inpaint stays out of [SdSampler.ALL] until its S25 legs show an edit that lands inside the
     * mask (GitHub #179): the first leg drew the edit OUTSIDE the mask.
     */
    @Test
    fun theInpaintRegistry() {
        assertTrue("FLUX.1 lost its inpaint type", SdSampler.canInpaint(Family.FLUX1))
        assertTrue("FLUX.1's inpaint type is registered", SdSampler.ALL.any { it.name == "flux1.inpaint" })
        assertFalse("Fibo 2.0's inpaint is offered before its S25 legs", SdSampler.canInpaint(Family.FIBO2))
        assertFalse("Fibo 2.0's inpaint is not in the registry", SdSampler.ALL.any { it.name == "fibo2.inpaint" })
        assertTrue("Fibo 2.0's inpaint is built", SdSampler.HELD.any { it.name == "fibo2.inpaint" })
        // ⭐ The families that EDIT the cut whole rather than redraw inside the mask.
        assertTrue(Family.FLUX2 in SdSampler.EDITS_THE_CUT)
        assertTrue(Family.FIBO2 in SdSampler.EDITS_THE_CUT)
        assertFalse(Family.FLUX1 in SdSampler.EDITS_THE_CUT)
    }

    /**
     * ⭐⭐ The mask PICTURE's wiring: every inpaint sampler takes a `mask` picture, and no ordinary sampler does.
     *
     * ⚠ White = repaint, black = keep ([SdSampler.MASK_PORT]).
     */
    @Test
    fun everyInpaintSamplerTakesAMaskPicture() {
        for (s in SdSampler.ALL) {
            val has = s.inputs.any { it.name == SdSampler.MASK_PORT }
            assertEquals("${s.name} mask port", s.inpaint, has)
        }
        assertEquals("mask", SdSampler.MASK_PORT)
        assertEquals("mask_image", SdSampler.MASK_IMAGE)
    }

    /**
     * ⭐⭐ The mask picture's own rules — the two constants and the mask port's name.
     *
     * ⚠ Bria's grey is what Fibo's pipeline paints over the area to edit.
     */
    @Test
    fun theMaskPictureConstants() {
        assertEquals(128, InpaintPixels.BRIA_GREY)
    }
}
