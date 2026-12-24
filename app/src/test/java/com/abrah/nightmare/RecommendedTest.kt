package com.abrah.nightmare

import com.abrah.nightmare.Recommended.Role
import com.abrah.nightmare.ui.ModelRow
import com.abrah.nightmare.ui.recommendedRows
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * ⭐ The Recommended section's table on every known chip (upstream 1.6.464 / 1.6.476).
 * ⚠ Pure JVM on purpose: every pick is a function of [DeviceProbe.Caps] and the tables, so all chips are asked
 * without a phone (a Robolectric test cannot start on an arm64 build machine).
 */
class RecommendedTest {

    @Before
    fun setUp() {
        DitGpu.openClForTest = true
        Prefs.ditGpuForTest(false, false)
        Prefs.v69Npu = true
        Prefs.setDitInt8HmxForTest(true)
        DeviceProbe.hmxBadForTest(false)
        DeviceProbe.hmxI8BadForTest(false)
        DitRoute.setForTest(emptyMap())
        DitRoute.trialFamilies = emptySet()
    }

    @After
    fun reset() {
        DitGpu.openClForTest = null
        Prefs.ditGpuForTest(false, false)
        Prefs.v69Npu = true
        Prefs.setDitInt8HmxForTest(true)
        DeviceProbe.hmxBadForTest(false)
        DeviceProbe.hmxI8BadForTest(false)
        DitRoute.setForTest(emptyMap())
        DitRoute.trialFamilies = emptySet()
    }

    private val eightMb = setOf("SM8450", "SM8475", "SM8550", "SM8650", "SM8750", "SM8850", "SM8845", "SM8735", "SM8975")

    private fun base(soc: String): String = when (val s = soc.removeSuffix("P")) {
        "QCS8550", "QCM8550" -> "SM8550"
        else -> s
    }

    private fun caps(soc: String, arch: Int, gb: Int, measured: Boolean = true): DeviceProbe.Caps {
        val s = base(soc)
        return DeviceProbe.Caps(
            arch = arch,
            vtcmMb = when (s) { in eightMb -> 8; "SM8635" -> 4; else -> 2 },
            measured = measured,
            soc = s,
            ramBytes = gb.toLong() * 950_000_000L,
        )
    }

    private fun ids(c: DeviceProbe.Caps) = Recommended.picks(c).map { it.role to it.spec.id }

    private val edit = Role.EDIT to "flux2_klein_4b"
    private val anime = Role.ANIME to "anima_turbo_1_1"
    private val fastest = Role.FASTEST to V1_MODEL
    private val moss4 = Role.QUALITY to "moss_image_4step"
    private val sdxl = Role.SDXL to "sdxl_dreamshaper"
    private val video = Role.VIDEO to "wan22_ti2v_turbo"

    private val expected = mapOf(
        listOf("SM8650", "SM8750", "SM8850", "SM8845", "SM8975") to listOf(moss4, edit, anime, fastest, sdxl, video),
        listOf("SM8635", "SM8735") to listOf(moss4, edit, anime, fastest),
        // ⚠ Built-in MOSS-Image (8 steps) is not offered on the 8 Gen 2: never run on a real one (the 4-step one is).
        listOf("SM8550") to listOf(Role.QUALITY to "z_image_turbo", edit, anime, fastest),
        listOf("SM8450", "SM8475") to listOf(Role.QUALITY to HexAnima.MOSS_ID, edit, anime, fastest),
        listOf("SM8350") to listOf(fastest),
    )

    @Test
    fun everyKnownChipGetsItsOwnTable() {
        val arch = DeviceProbe.SOC_TO_ARCH
        for ((socs, want) in expected) for (soc in socs) for (gb in listOf(8, 12, 16))
            assertEquals("$soc, $gb GB", want, ids(caps(soc, arch.getValue(soc), gb)))
        // ⚠ The control: a chip added to the probe without a line here fails.
        val covered = expected.keys.flatten().toSet()
        val known = arch.keys.map { base(it) }.toSet()
        assertEquals(known, covered)
    }

    /** ⭐ Never a model the card itself would refuse, or that would crawl on the CPU. */
    @Test
    fun nothingRecommendedIsRefusedByItsOwnCard() {
        for ((soc, arch) in DeviceProbe.SOC_TO_ARCH) for (gb in listOf(8, 12)) {
            val c = caps(soc, arch, gb)
            for (p in Recommended.picks(c)) {
                assertTrue("${p.spec.id} on $soc", p.spec.buildFor(c) != null)
                assertFalse("${p.spec.id} on $soc", com.abrah.nightmare.ui.routeOf(p.spec, c, RunOn.AUTO) == "CPU")
            }
        }
    }

    @Test
    fun aRouteThatIsOffTakesItsCardsAway() {
        // The 8 Gen 1 with HexAnima's switch off: MOSS has no build and Anima falls to the CPU.
        Prefs.v69Npu = false
        assertEquals(listOf(edit, fastest), ids(caps("SM8450", 69, 12)))
        // …and without OpenCL, Klein would be on the CPU too.
        DitGpu.openClForTest = false
        assertEquals(listOf(fastest), ids(caps("SM8450", 69, 12)))
    }

    @Test
    fun otherChips() {
        assertEquals("a 7+ Gen 2 has no HexAnima", listOf(fastest), ids(caps("SM7475", 69, 12)))
        assertEquals("an unknown chip", listOf(fastest), ids(caps("SM9999", 68, 12, measured = false)))
        assertEquals("not a Snapdragon", emptyList<Any>(), ids(caps("MT6989", 68, 12).copy(qualcomm = false)))
    }

    /** ⚠ A time only for the chip AND route it was measured on: the 8s, the 8 Gen 3 and the 8 Gen 1 have none of ours. */
    @Test
    fun timesAreThisChipsOwnOrNone() {
        val elite = caps("SM8750", 79, 12)
        val timed = setOf("moss_image_4step", "flux2_klein_4b", V1_MODEL, "sdxl_dreamshaper")
        for (p in Recommended.picks(elite)) assertEquals(p.spec.id, p.spec.id in timed, Recommended.timeOf(p.spec, elite) != null)
        // ⚠ Those were timed in INT8: it must be what the card's Auto takes, or the time is another route's.
        for (id in listOf("moss_image_4step", "flux2_klein_4b", "anima_turbo_1_1"))
            assertEquals(id, "NPU INT8", com.abrah.nightmare.ui.routeOf(ModelCatalog.byId(id)!!, elite, RunOn.AUTO))
        for (soc in listOf("SM8650", "SM8850", "SM8635", "SM8735", "SM8450", "SM8350")) {
            val c = caps(soc, DeviceProbe.SOC_TO_ARCH.getValue(soc), 12)
            for (p in Recommended.picks(c)) assertNull("${p.spec.id} on $soc", Recommended.timeOf(p.spec, c))
        }
    }

    @Test
    fun installedAndDownloadingOnesAreNotInTheSection() {
        val c = caps("SM8750", 79, 12)
        val picks = Recommended.picks(c)
        fun rows(installed: Set<String>, loading: String? = null) = (ModelCatalog.builtIn + ModelCatalog.video).map {
            ModelRow(it, it.buildFor(c), it.id in installed, false, ModelInstaller.Progress("x", 1, 2).takeIf { _ -> it.id == loading })
        }
        assertEquals(6, recommendedRows(picks, rows(emptySet())).size)
        val some = recommendedRows(picks, rows(setOf(V1_MODEL), loading = "flux2_klein_4b")).map { it.second.spec.id }
        assertEquals(listOf("moss_image_4step", "anima_turbo_1_1", "sdxl_dreamshaper", "wan22_ti2v_turbo"), some)
        assertTrue(recommendedRows(picks, rows(picks.map { it.spec.id }.toSet())).isEmpty())
    }

    @Test
    fun theStartOffersTwoModelsOrNothing() {
        assertEquals("moss_image_4step", Recommended.start(caps("SM8750", 79, 12))!!.quality.id)
        assertEquals("z_image_turbo", Recommended.start(caps("SM8550", 73, 8))!!.quality.id)
        assertEquals(V1_MODEL, Recommended.start(caps("SM8450", 69, 8))!!.fastest.id)
        assertNull("the 888 has no second choice", Recommended.start(caps("SM8350", 68, 8)))
    }

    /** ⚠ Klein's names editing only where the Image edit flow opens: 1.6.469 promised it on chips that showed it dimmed. */
    @Test
    fun whatOfNamesEditingOnlyWhereTheEditFlowOpens() {
        val editPick = Recommended.Pick(Role.EDIT, ModelCatalog.byId("flux2_klein_4b")!!)
        assertEquals(R.string.rec_what_edit, Recommended.whatOf(editPick, caps("SM8750", 79, 12)))
        assertEquals(R.string.rec_what_quick, Recommended.whatOf(editPick, caps("SM8550", 73, 12)))
        val quality = Recommended.Pick(Role.QUALITY, ModelCatalog.byId("moss_image_4step")!!)
        assertEquals(R.string.rec_what_quality, Recommended.whatOf(quality, caps("SM8550", 73, 12)))
    }
}
