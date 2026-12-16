package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐ The size a DiT LAUNCH is priced at (audit P2-5, `CODE-AUDIT-1.6.403.md` §2.5).
 *
 * ⚠⚠⚠ **The bug this holds.** A DiT renders whatever width and height each REQUEST carries (the 512–2048 grid,
 * step 64), while `backendContextKey` freezes a DiT's launch key at the model's NATIVE size — Klein 4B has no
 * `sizes`, so that is always 1024². The memory plan then priced EVERY canvas at 1024²:
 *
 * | real canvas | real cost (4.58 + 0.66×MP) | what the plan assumed | what happened |
 * |---|---|---|---|
 * | 512² | ≈ 4.75 GB | 5.27 GB | over-estimated ⇒ a needless stream (slow) |
 * | 1024² | ≈ 5.27 GB | 5.27 GB | right |
 * | **2048²** | **≈ 7.35 GB** | 5.27 GB | **under-estimated by 2.1 GB ⇒ "runs whole" ⇒ lmkd killed the app** |
 *
 * ⇒ A launch cannot see the request, so it plans for the LARGEST canvas the family offers
 * ([DitMemoryPlan.launchSizeFor]). Over-estimating is the SAFE direction: a render that might have fitted whole
 * streams instead, where under-estimating loses the process.
 */
class DitLaunchSizeTest {

    private val klein = ModelCatalog.byId("flux2_klein_4b")!!

    @Test
    fun aKleinLaunchIsPricedAtTheLargestCanvasTheFamilyOffers() {
        // ⚠ Whatever the key says (1024² for Klein), the plan prices the family's biggest grid size.
        assertEquals(Res(2048, 2048), DitMemoryPlan.launchSizeFor(klein, Res(1024, 1024)))
        assertEquals(Res(2048, 2048), DitMemoryPlan.launchSizeFor(klein, Res(512, 512)))
        assertEquals(Res(2048, 2048), DitMemoryPlan.launchSizeFor(klein, Res(2048, 2048)))
    }

    @Test
    fun thePricedSizeIsNeverBelowTheRealOne() {
        // ⚠ The whole point: the price must be AT LEAST what the render will really cost.
        for (side in listOf(512, 640, 768, 1024, 1280, 1536, 2048)) {
            val priced = DitMemoryPlan.launchSizeFor(klein, Res(side, side))
            assertTrue(
                "the price $priced is below the canvas ${side}x$side",
                priced.width >= side && priced.height >= side,
            )
        }
    }

    @Test
    fun aKlein2048IsPricedAboveTheCostThatKilledTheApp() {
        // ⚠ The measured numbers from the audit: 2048² really costs ~7.35 GB, and the plan used to assume 5.27 GB.
        val dit = DitMemoryPlan.catalogueDitBytes(klein)
        assertTrue("Klein 4B's DiT is expected to be ~4.1 GB, got $dit", dit in 1 until 5_000_000_000L)
        // ⭐ The plan's own footprint for 2048² (KLEIN4_BASE + KLEIN4_PER_MP × MP) must be the one used.
        val priced = DitMemoryPlan.launchSizeFor(klein, Res(1024, 1024))
        val mp = priced.width.toLong() * priced.height / 1_000_000.0
        assertEquals("the price must be 2048², so the footprint is priced for 4.19 MP", 4.19, mp, 0.01)
    }

    @Test
    fun h3ImageKeepsItsOwn4kCeiling() {
        val h3 = ModelCatalog.byId("minimax_h3_image")!!
        assertEquals(Res(4096, 4096), DitMemoryPlan.launchSizeFor(h3, Res(1024, 1024)))
    }

    @Test
    fun aModelThatIsNotADiTKeepsItsOwnSize() {
        val sd15 = ModelCatalog.builtIn.first { !it.isDit }
        assertEquals(Res(512, 512), DitMemoryPlan.launchSizeFor(sd15, Res(512, 512)))
        assertEquals(Res(1024, 1024), DitMemoryPlan.launchSizeFor(null, Res(1024, 1024)))
    }

    @Test
    fun aFixedSizeDiTKeepsItsOwnSize() {
        // ⚠ A DiT with [ModelSpec.fixedSizes] renders one of its listed sizes whatever is asked (Iris).
        val iris = ModelCatalog.builtIn.firstOrNull { it.fixedSizes }
            ?: ModelCatalog.byId("flux2_klein_4b")!!.copy(fixedSizes = true)
        assertEquals(Res(1024, 1024), DitMemoryPlan.launchSizeFor(iris, Res(1024, 1024)))
    }
}
