package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.abs

/**
 * ⭐ [TemplateLora.floatToHalf]: IEEE fp16, round to nearest even. It replaced `android.util.Half.toHalf`, which a
 * plain JVM test cannot call ([SafetensorsGguf]'s ggml scales need it).
 *
 * ⚠ The expected bits are IEEE's, read off a reference implementation; the tie cases are the ones a conversion
 * gets wrong.
 */
class HalfFloatJvmTest {

    private fun bits(f: Float): Int = TemplateLora.floatToHalf(f).toInt() and 0xFFFF

    @Test fun theWholeRangeIsTheIeeeOne() {
        val cases = listOf(
            0.0f to 0x0000,
            -0.0f to 0x8000,
            1.0f to 0x3C00,
            -1.0f to 0xBC00,
            2.0f to 0x4000,
            0.5f to 0x3800,
            0.03125f to 0x2800,
            -0.03125f to 0xA800,
            0.0078125f to 0x2000,
            1.5f to 0x3E00,
            3.14159f to 0x4248,
            65504.0f to 0x7BFF,
            6.103515625E-5f to 0x0400,
            5.9604645E-8f to 0x0001,
            2.9802322E-8f to 0x0000,
            0.1f to 0x2E66,
            523.75f to 0x6018,
        )
        for ((v, want) in cases) assertEquals("value $v", want, bits(v))
    }

    /** ⚠ A tie goes to the even mantissa: 1.0 + 2^-11 is exactly between 1.0 and the next half. */
    @Test fun aTieGoesToTheEvenMantissa() {
        assertEquals(0x3C00, bits(1.0f + (1.0f / 2048f)))
        // …and the other tie, one step up the grid, goes the other way.
        assertEquals(0x3C02, bits(1.0f + (3.0f / 2048f)))
        // …and a value exactly on the next step is not a tie at all.
        assertEquals(0x3C01, bits(1.0f + (1.0f / 1024f)))
    }

    /** ⚠ A value too large for a half becomes an infinity, not the largest finite one. */
    @Test fun anOverflowIsAnInfinity() {
        assertEquals(0x7C00, bits(70000f))
        assertEquals(0xFC00, bits(-70000f))
        assertEquals(0x7C00, bits(Float.POSITIVE_INFINITY))
        assertEquals(0xFC00, bits(Float.NEGATIVE_INFINITY))
    }

    /** ⭐ Round trip: every half comes back to the float it holds. */
    @Test fun everyHalfComesBackToItsFloat() {
        for (h in 0..0xFFFF) {
            if (h and 0x7C00 == 0x7C00) continue  // NaN and the infinities
            val f = TemplateLora.halfToFloat(h.toShort())
            assertEquals("half $h", h, bits(f))
        }
    }

    /** ⭐ The ggml scales are halves: a Q8_0 block's scale must survive the trip. */
    @Test fun aScaleSurvivesTheTrip() {
        for (d in floatArrayOf(1f / 127, 0.03125f, 0.5f / 127, 3.7f, 0.007874015748f, 1f, 255f / 127)) {
            val back = TemplateLora.halfToFloat(TemplateLora.floatToHalf(d))
            assertEquals("scale $d", d.toDouble(), back.toDouble(), abs(d) * 1e-3 + 1e-7)
        }
    }
}
