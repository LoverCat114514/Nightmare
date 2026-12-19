package com.abrah.nightmare.newui

import com.abrah.nightmare.newui.core.ProgressLatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * ⭐⭐ 2026-12-18 (bug ③): the workbench progress-bar rule for backends that
 * latch `sampled_steps = total - 1` early — MOSS-Image reports (8, 9) during
 * pre-sampling and repeats that same frame on every real diffusion step.
 * Pure JVM; see [ProgressLatch].
 */
class ProgressLatchTest {

    @Test
    fun regularProgressPassesThroughUnchanged() {
        val latch = ProgressLatch()
        assertEquals(1, latch.accept(1, 9, 0, 0))
        assertEquals(2, latch.accept(2, 9, 1, 500))
        assertEquals(3, latch.accept(3, 9, 2, 1000))
        assertEquals(8, latch.accept(8, 9, 3, 8000))
    }

    @Test
    fun straightJumpToTotalMinusOneIsLatchedNotShown() {
        val latch = ProgressLatch()
        // 0 -> 8 on a 9-step run is the early latch, so show 0.
        assertEquals(0, latch.accept(8, 9, 0, 0))
    }

    @Test
    fun burstOfHighFramesDoesNotRaceTheBar() {
        val latch = ProgressLatch()
        // First (8,9) frame at t=0 -> latched, shows 0.
        assertEquals(0, latch.accept(8, 9, 0, 0))
        // Repeats arriving inside the quiet interval are ignored (null = keep current).
        assertNull(latch.accept(8, 9, 0, 350))
        assertNull(latch.accept(8, 9, 0, 700))
        // After MIN_STEP_MS a real diffusion step advances the bar by exactly one.
        assertEquals(1, latch.accept(8, 9, 0, 2_000))
        assertEquals(2, latch.accept(8, 9, 1, 4_000))
    }

    @Test
    fun finalStepAlwaysWins() {
        val latch = ProgressLatch()
        assertEquals(0, latch.accept(8, 9, 0, 0))
        assertEquals(9, latch.accept(9, 9, 0, 300))
    }

    @Test
    fun smallTotalDoesNotLatch() {
        val latch = ProgressLatch()
        // total < 4: (2,3) is treated as ordinary progress.
        assertEquals(2, latch.accept(2, 3, 0, 0))
    }

    @Test
    fun lateHighFrameIsNotABurst() {
        val latch = ProgressLatch()
        // Ordinary frames, then a (8,9) long after the first frame: not the
        // pre-sampling burst, so it is accepted as-is.
        assertEquals(2, latch.accept(2, 9, 0, 0))
        assertEquals(8, latch.accept(8, 9, 2, 5_000))
    }
}
