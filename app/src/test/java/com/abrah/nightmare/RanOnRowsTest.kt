package com.abrah.nightmare

import com.abrah.nightmare.canvas.ranOnRows
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * ⭐ Where a picture ran, as its Info rows ([com.abrah.nightmare.canvas.Result.ranOn]).
 * ⚠ Pure JVM: the Robolectric ResultsStoreTest cannot run on this arm64 build machine
 * (`Package targetSdkVersion=37 > maxSdkVersion=35`), so the row rule is tested here.
 */
class RanOnRowsTest {

    @Test
    fun oneSamplerReadsRanOnAndSeveralAreNamed() {
        val one = listOf("gen" to "Generate")
        assertEquals(listOf("Ran on" to "NPU INT8"), ranOnRows(one, mapOf("gen" to "NPU INT8")))
        assertEquals(
            listOf("Ran on · Generate" to "NPU INT8", "Ran on · Fix" to "GPU"),
            ranOnRows(one + ("fix" to "Fix") + ("c" to "Cached"), mapOf("gen" to "NPU INT8", "fix" to "GPU")),
        )
    }

    @Test
    fun anOlderOrCachedResultShowsNoRow() {
        assertEquals(emptyList<Pair<String, String>>(), ranOnRows(listOf("gen" to "Generate"), emptyMap()))
        assertEquals(emptyList<Pair<String, String>>(), ranOnRows(emptyList(), mapOf("gen" to "NPU INT8")))
        // ⚠ A cached node has no entry, and an entry for a node that is not a sampler is never shown.
        assertEquals(emptyList<Pair<String, String>>(), ranOnRows(listOf("gen" to "Generate"), mapOf("other" to "CPU")))
    }
}
