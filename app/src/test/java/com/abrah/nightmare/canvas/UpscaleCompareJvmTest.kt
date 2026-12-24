package com.abrah.nightmare.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * ⭐ Pure JVM cases for the local Original-vs-upscaled compare (2026-12-24): the enlargement factor shown beside the
 * two SizePills.
 */
class UpscaleCompareJvmTest {

    @Test
    fun wholePowersShowAsWholeNumbers() {
        assertEquals("4×", upscaleFactor(512, 512, 2048, 2048))
        assertEquals("2×", upscaleFactor(1024, 1024, 2048, 2048))
    }

    @Test
    fun fractionalFactorsShowOneDecimal() {
        assertEquals("1.5×", upscaleFactor(512, 512, 768, 768))
    }

    @Test
    fun aMixedAspectNeverOverstatesTheGain() {
        // ⚠ Smaller of the two ratios: 2x width but 1.5x height reads as 1.5×.
        assertEquals("1.5×", upscaleFactor(512, 512, 1024, 768))
    }

    @Test
    fun nothingLargerOrInvalidIsNoFactor() {
        assertNull(upscaleFactor(512, 512, 512, 512))
        assertNull(upscaleFactor(512, 512, 256, 256))
        assertNull(upscaleFactor(0, 512, 2048, 2048))
        assertNull(upscaleFactor(512, 0, 2048, 2048))
        assertNull(upscaleFactor(512, 512, 0, 2048))
        assertNull(upscaleFactor(512, 512, 2048, 0))
    }
}
