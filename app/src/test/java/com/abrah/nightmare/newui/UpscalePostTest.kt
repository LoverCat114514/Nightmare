package com.abrah.nightmare.newui

import com.abrah.nightmare.newui.core.PostUpscale
import com.abrah.nightmare.newui.core.WbParams
import com.abrah.nightmare.newui.core.UpscaleJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ 2026-12-17 (#28): the workbench post-upscale rule — WHICH real upscaler
 * model and scale runs after a render. Pure JVM (no Android/org.json).
 *
 * Covers:
 *  - both switches on → ×4 wins (never an 8× blow-up);
 *  - the engine-upscale mode already enlarged the picture → no post upscale;
 *  - a blank model id falls back to the built-in default;
 *  - the scale is refused when it would pass UpscaleNode.MAX_OUT_EDGE (4096);
 *  - the manual "apply now" tool ids (0 = ×4, 3 = ×2) pick the right job.
 */
class UpscalePostTest {

    @Test
    fun fourXWinsOverTwoX() {
        assertEquals(
            UpscaleJob(4, "upscaler_realistic"),
            PostUpscale.job(
                pUps = true, pUps2 = true,
                pUpsModel = "upscaler_realistic", pUps2Model = "upscaler_anime",
                engineUpscaled = false,
            ),
        )
    }

    @Test
    fun twoXOnlyUsesItsOwnModel() {
        assertEquals(
            UpscaleJob(2, "upscaler_anime"),
            PostUpscale.job(
                pUps = false, pUps2 = true,
                pUpsModel = "upscaler_realistic", pUps2Model = "upscaler_anime",
                engineUpscaled = false,
            ),
        )
    }

    @Test
    fun engineUpscaleSuppressesPost() {
        assertNull(
            PostUpscale.job(
                pUps = true, pUps2 = true,
                pUpsModel = "upscaler_anime", pUps2Model = "upscaler_anime",
                engineUpscaled = true,
            ),
        )
    }

    @Test
    fun noSwitchMeansNoJob() {
        assertNull(PostUpscale.job(false, false, "", "", false))
    }

    @Test
    fun blankModelFallsBackToTheBuiltIn() {
        assertEquals(UpscaleJob(4, PostUpscale.DEFAULT_MODEL), PostUpscale.job(true, false, "", "", false))
        assertEquals(UpscaleJob(2, PostUpscale.DEFAULT_MODEL), PostUpscale.job(false, true, "", " ", false))
    }

    @Test
    fun manualToolsMapToTheRightScale() {
        assertEquals(UpscaleJob(4, "m4"), PostUpscale.jobForTool(0, "m4", "m2"))
        assertEquals(UpscaleJob(2, "m2"), PostUpscale.jobForTool(3, "m4", "m2"))
        // tools 1 (auto colour) and 2 (adjust) are not upscales at all
        assertNull(PostUpscale.jobForTool(1, "m4", "m2"))
        assertNull(PostUpscale.jobForTool(2, "m4", "m2"))
        assertNull(PostUpscale.jobForTool(9, "m4", "m2"))
    }

    @Test
    fun scaleMustFitWithinTheOutputCap() {
        // 1024 × 4 = 4096, exactly the cap
        assertTrue(PostUpscale.fits(1024, 1024, 4))
        // would be 4100 — the node would silently run 3x instead
        assertFalse(PostUpscale.fits(1025, 768, 4))
        // 2049 × 2 = 4098 — not even 2x fits
        assertFalse(PostUpscale.fits(2049, 1000, 2))
        assertTrue(PostUpscale.fits(2048, 1000, 2))
    }

    /**
     * ⭐⭐ 2026-12-18 (bug ②): the 超分放大 mode runs the engine upscale with the
     * chosen model at ×4 — never the post ×2/×4 switches (which are hidden there).
     */
    @Test
    fun engineUpscaleModeRunsTheChosenModelAt4x() {
        assertEquals(UpscaleJob(4, "upscaler_remacri"), PostUpscale.engineJob(WbParams.MODE_UPSCALE, "upscaler_remacri"))
        assertEquals(UpscaleJob(4, "upscaler_anime"), PostUpscale.engineJob(WbParams.MODE_UPSCALE, ""))
        assertEquals(UpscaleJob(4, "upscaler_anime"), PostUpscale.engineJob(WbParams.MODE_UPSCALE, "unknown"))
        assertNull(PostUpscale.engineJob(WbParams.MODE_TXT2IMG, "upscaler_remacri"))
        // the mode ignores the post switches entirely, even when both are ticked
        assertNull(PostUpscale.job(true, true, "m", "m", engineUpscaled = true))
    }
}
