package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐ The 8s Gen 3's **4 MB** of VTCM, and the tier it unlocks (upstream 1.6.387, GitHub #183's sibling).
 *
 * ⚠⚠ Why 4 MB is its own table and not "8 MB or less": Mr.J publishes an `8sgen3` tier of his QNN builds
 * (`htp_config_8sgen3`, v73 / 4 MB) for exactly this chip. Before 1.6.387 the tab knew only `8gen3` / `8gen2` /
 * `8gen1` / `min`, so an 8s Gen 3 was handed the `8gen2` build — an 8 MB context its HTP refuses:
 * `Request feature vtcm size with value 8388608 unsupported`. With the tier known, the 4 MB build runs on every
 * v73+ phone with 4 MB or more (the S25, v79 / 8 MB, rendered one on 1.6.386).
 *
 * ⚠⚠ **Pure JVM on purpose.** `caps()` reads `android.os.Build.SOC_MODEL`, so it needs Robolectric — whose native
 * runtime does not run on Linux/aarch64, and on this machine the whole class would die before it asserted anything.
 * The rule worth protecting — "the 8s Gen 3 is tabled at 4 MB, and nothing else is" — is a pure function of the
 * table, so it is tested as such, and the tier rule it feeds is tested in [MrjCatalogTest].
 */
class MrjCatalogVtcmTest {

    /** ⭐ The 8s Gen 3 is tabled at 4 MB. */
    @Test
    fun theEightSGenThreeIsTheOnlyFourMegabyteChip() {
        assertTrue("the 8s Gen 3 (SM8635) has 4 MB", DeviceProbe.SOC_HAS_4MB_VTCM.contains("SM8635"))
        // ⚠ Nothing else: a 4 MB guess on another chip would hand it a context its HTP refuses.
        assertEquals(1, DeviceProbe.SOC_HAS_4MB_VTCM.size)
        for (soc in listOf("SM8450", "SM8550", "SM8650", "SM8750", "SM8850", "SM8735", "SM8845")) {
            assertFalse("$soc is an 8 MB chip", DeviceProbe.SOC_HAS_4MB_VTCM.contains(soc))
        }
    }

    /** ⭐ The 4 MB chip is a v73 one, so the `8sgen3` context (a v73 binary) runs on it. */
    @Test
    fun theEightSGenThreeIsAV73Chip() {
        assertEquals(73, DeviceProbe.SOC_TO_ARCH["SM8635"])
    }

    /**
     * ⭐⭐ The tier the 4 MB chip gets: his own build, never the 8 MB one.
     *
     * ⚠ This is the whole point of the table: with 4 MB the `8gen2` context is refused, so the tier has to be the
     * `8sgen3` one, and a phone with 8 MB still takes the better `8gen2` build when there is one.
     */
    @Test
    fun theFourMegabyteChipTakesItsOwnTier() {
        val both = listOf("m_qnn2.51_8gen2.zip", "m_qnn2.51_8sgen3.zip")
        assertEquals("m_qnn2.51_8sgen3.zip", MrjCatalog.tierFile(both, 73, 4))
        assertEquals("m_qnn2.51_8gen2.zip", MrjCatalog.tierFile(both, 73, 8))
        // ⚠ 2 MB: neither fits.
        assertEquals(null, MrjCatalog.tierFile(both, 73, 2))
    }
}
