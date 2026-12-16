package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐ The stitch's memory guard (audit P2-7, `CODE-AUDIT-1.6.403.md` §2.7).
 *
 * ⚠⚠⚠ **Why it exists.** Since 2026-12-09 an inpaint keeps the photo's own size (Saved #8757), so the canvas is no
 * longer capped at 2048: a 3072x6400 photo asks for ~236 MB of bitmaps on top of the photo, the frame, the patch and
 * the mask, and on a 4–6 GB phone that is a real OutOfMemoryError MID-STITCH — the run dies with no sentence.
 *
 * ⇒ Kept at full size, but only when the memory is there; otherwise the run stops and SAYS so, rather than dying
 * silently or quietly shrinking the picture the person asked to keep.
 */
class StitchMemoryGuardTest {

    private val mb = 1_000_000L

    @Test
    fun thePeakIsThreeCanvasesOfArgb8888() {
        // 3072x6400: three canvases of 4 bytes a pixel ≈ 236 MB.
        assertEquals(3072L * 6400L * 4L * 3L, SdSampler.stitchPeakBytes(3072, 6400))
        assertEquals(235.9, SdSampler.stitchPeakBytes(3072, 6400) / 1_000_000.0, 0.1)
    }

    @Test
    fun aNormalPhotoFitsAnyPhoneThatCouldDoItBefore() {
        // 1024² is ~12 MB of bitmaps — nothing refuses that.
        assertTrue(SdSampler.stitchFits(1024, 1024, 512L * mb))
        assertTrue(SdSampler.stitchFits(2048, 2048, 512L * mb))
    }

    @Test
    fun aHugePhotoOnASmallPhoneIsRefused() {
        // 3072x6400 needs ~236 MB of bitmaps plus the headroom; a 300 MB phone can just about.
        assertFalse(SdSampler.stitchFits(3072, 6400, 300L * mb))
        assertTrue(SdSampler.stitchFits(3072, 6400, 700L * mb))
    }

    @Test
    fun aPhoneThatWillNotSayHowMuchIsFreeIsNeverRefused() {
        // ⚠ `ErrorReport.availableRamBytes()` returns 0 when /proc/meminfo cannot be read: refusing there would
        // break every phone that never had a problem.
        assertTrue(SdSampler.stitchFits(3072, 6400, 0L))
        assertTrue(SdSampler.stitchFits(3072, 6400, -1L))
    }

    @Test
    fun theHeadroomIsKept() {
        // ⚠ The peak plus the headroom must fit, not the peak alone. The headroom is 256 MiB.
        val headroom = 256L shl 20
        val peak = SdSampler.stitchPeakBytes(3072, 6400)
        val justUnder = peak + headroom - 1L
        assertFalse(SdSampler.stitchFits(3072, 6400, justUnder))
        assertTrue(SdSampler.stitchFits(3072, 6400, peak + headroom))
    }
}
