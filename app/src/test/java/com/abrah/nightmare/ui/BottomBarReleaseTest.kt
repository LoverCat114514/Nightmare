package com.abrah.nightmare.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * ⭐ The unified bar gesture (long-press or sideways slide → release) must keep plain taps working.
 * ⚠ Pure JVM: no Compose runtime needed for the release rule itself.
 */
class BottomBarReleaseTest {

    @Test
    fun aShortTapAlwaysNavigates() {
        for (d in BottomDest.values()) {
            assertEquals(d, bottomBarRelease(d, BottomDest.CANVAS, isShortTap = true))
        }
    }

    @Test
    fun aShortTapOnTheSelectedSlotGoesHome() {
        assertEquals(BottomDest.CANVAS, bottomBarRelease(BottomDest.MODELS, BottomDest.MODELS, isShortTap = true))
        assertEquals(BottomDest.CANVAS, bottomBarRelease(BottomDest.RESULTS, BottomDest.RESULTS, isShortTap = true))
    }

    @Test
    fun aDragReleasedOnTheSelectedSlotSettlesBack() {
        assertNull(bottomBarRelease(BottomDest.MODELS, BottomDest.MODELS, isShortTap = false))
        assertNull(bottomBarRelease(BottomDest.CANVAS, BottomDest.CANVAS, isShortTap = false))
    }

    @Test
    fun aDragReleasedOnAnotherSlotNavigatesThere() {
        assertEquals(BottomDest.MODELS, bottomBarRelease(BottomDest.MODELS, BottomDest.CANVAS, isShortTap = false))
        assertEquals(BottomDest.CANVAS, bottomBarRelease(BottomDest.CANVAS, BottomDest.MODELS, isShortTap = false))
        assertEquals(BottomDest.MORE, bottomBarRelease(BottomDest.MORE, BottomDest.CANVAS, isShortTap = false))
    }
}
