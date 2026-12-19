package com.abrah.nightmare

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐ GitHub #189: the model behind each upscale button ([UpscalerChoice]). The default is the built-in, each
 * button lists only what fits it, and a chosen model that is missing falls back to the built-in instead of failing.
 *
 * ⚠⚠ **Pure JVM on purpose.** Upstream's version of this file is a Robolectric test, and Robolectric's native
 * runtime does not run on Linux/aarch64 — so on this machine every Robolectric test in the suite dies before it
 * asserts anything, and a rule this important would never be checked. The two questions the rule really turns on
 * — "is this model installed?" and "is this model on this phone?" — are therefore handed in as a lambda
 * ([UpscalerChoice.resolveWith] / [missingWith]), which is the SAME code the Context versions call.
 */
class UpscalerChoiceTest {

    @After
    fun tearDown() {
        for (s in UpscaleSlot.entries) Prefs.setUpscalerForTest(s, null)
    }

    /** ⭐ The phone's disk, as the rule asks about it: the ids that are on it. */
    private fun onPhone(vararg ids: String): (UpscalerSpec) -> Boolean {
        val set = ids.toSet()
        return { it.id in set }
    }

    @Test
    fun theDefaultIsTheBuiltInAndNothingChanges() {
        assertEquals("upscaler_realistic", UpscalerChoice.chosen(UpscaleSlot.REALISTIC))
        assertEquals("upscaler_anime", UpscalerChoice.chosen(UpscaleSlot.ANIME))
        assertEquals("upscaler_realistic", UpscalerChoice.wanted(UpscaleSlot.REALISTIC).id)
        // ⚠ The button ids ARE the built-ins' ids: every flow saved before #189 still names them.
        assertEquals(listOf("upscaler_anime", "upscaler_realistic"), UpscalerChoice.nodeOptions)
        assertEquals("upscaler_realistic", UpscalerChoice.resolveWith(onPhone(), "upscaler_realistic")?.id)
    }

    @Test
    fun eachButtonListsWhatFitsIt() {
        val realistic = UpscalerChoice.options(UpscaleSlot.REALISTIC).map { it.id }
        val anime = UpscalerChoice.options(UpscaleSlot.ANIME).map { it.id }
        assertEquals(listOf("upscaler_realistic", "upscaler_remacri", "upscaler_ultrasharp"), realistic)
        assertEquals(listOf("upscaler_anime", "upscaler_ultrasharp"), anime)
        // ⭐ An import fits both: nothing says what it was trained on.
        assertEquals(
            "an import fits both buttons",
            UpscaleSlot.entries.toSet(),
            UpscalerCatalog.ALL.first().slots + setOf(UpscaleSlot.REALISTIC, UpscaleSlot.ANIME),
        )
    }

    @Test
    fun theHostedEsrgansRunOnAnyChipAndArePinned() {
        for (id in listOf("upscaler_remacri", "upscaler_ultrasharp")) {
            val spec = UpscalerCatalog.byId(id)!!
            assertTrue(spec.ggml)
            val b = spec.builds.single()
            assertTrue(b.anyChip && b.sha256!!.length == 64 && b.url!!.startsWith(UpscalerCatalog.HOSTED))
        }
    }

    @Test
    fun aMissingChosenModelFallsBackToTheBuiltIn() {
        Prefs.setUpscalerForTest(UpscaleSlot.REALISTIC, "upscaler_remacri")
        // Not downloaded yet: the button runs UltraSharp V2 Lite, and Remacri is what a download offers.
        assertEquals("upscaler_realistic", UpscalerChoice.resolveWith(onPhone(), "upscaler_realistic")?.id)
        assertEquals("upscaler_remacri", UpscalerChoice.missingWith(onPhone(), "upscaler_realistic")?.id)
        // ⚠ Once it IS on the phone, it runs.
        assertEquals("upscaler_remacri", UpscalerChoice.resolveWith(onPhone("upscaler_remacri"), "upscaler_realistic")?.id)
        assertNull(UpscalerChoice.missingWith(onPhone("upscaler_remacri"), "upscaler_realistic"))
        // An import that was chosen, then deleted: the built-in again, never a failure.
        Prefs.setUpscalerForTest(UpscaleSlot.ANIME, "gone_import")
        assertEquals("upscaler_anime", UpscalerChoice.wanted(UpscaleSlot.ANIME).id)
        assertEquals("upscaler_anime", UpscalerChoice.resolveWith(onPhone(), "upscaler_anime")?.id)
        // ⚠ A model that does not fit the button is not run behind it, even if stored.
        Prefs.setUpscalerForTest(UpscaleSlot.ANIME, "upscaler_remacri")
        assertEquals("upscaler_anime", UpscalerChoice.resolveWith(onPhone("upscaler_remacri"), "upscaler_anime")?.id)
        // Other ids run as themselves.
        assertEquals("upscaler_remacri", UpscalerChoice.resolveWith(onPhone(), "upscaler_remacri")?.id)
    }

    @Test
    fun hiresAndEnlargeKeepTheFirstInstalledRule() {
        assertNull("nothing installed", UpscalerChoice.auto())
        // ⚠ Only an import: it runs.
        assertEquals("my_esrgan", UpscalerChoice.autoWith(setOf("my_esrgan")))
        // ⚠ Catalogue order, as before #189: the anime button comes first.
        assertEquals("upscaler_anime", UpscalerChoice.autoWith(setOf("upscaler_realistic", "upscaler_anime")))
        assertEquals("upscaler_realistic", UpscalerChoice.autoWith(setOf("upscaler_realistic")))
        assertFalse(UpscalerChoice.nodeDefault().isBlank())
    }

    /**
     * ⭐⭐ 2026-12-18 (bug ②): the 超分放大 mode sends its picked model as the
     * `upscaler` param of `core.output`; a widget only offers [UpscalerChoice.knownOptions]
     * and an id outside that list is a 400. So the list holds every known upscaler,
     * and [workbenchModel] answers a known id or the first button for anything else.
     */
    @Test
    fun workbenchUpscaleModelIsAlwaysAWidgedOption() {
        val opts = UpscalerChoice.knownOptions
        assertTrue(opts.containsAll(UpscalerChoice.nodeOptions))
        assertEquals(listOf("upscaler_anime", "upscaler_realistic", "upscaler_remacri", "upscaler_ultrasharp"), opts)
        for (id in opts) {
            assertEquals(id, UpscalerChoice.workbenchModel(id))
            assertEquals("chosen id $id must pass through", UpscalerChoice.workbenchModel(id), opts.first { it == id })
            assertTrue(opts.contains(UpscalerChoice.workbenchModel(id)))
        }
        // blank / unknown → the first button (the built-in anime), still an option
        assertEquals("upscaler_anime", UpscalerChoice.workbenchModel(""))
        assertEquals("upscaler_anime", UpscalerChoice.workbenchModel("  "))
        assertEquals("upscaler_anime", UpscalerChoice.workbenchModel("no_such_model"))
        assertTrue(opts.contains(UpscalerChoice.workbenchModel("no_such_model")))
    }
}
