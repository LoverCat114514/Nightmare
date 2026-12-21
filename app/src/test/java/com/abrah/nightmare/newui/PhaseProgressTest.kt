package com.abrah.nightmare.newui

import com.abrah.nightmare.newui.core.RunController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * ⭐ The workbench bar follows the same rule the canvas run bar does
 * (RunProgress): the backend's own count, shown as a percentage, never a
 * fabricated "step n of m" (2026-12-20), and only ever moved by a real step
 * from the backend (2026-12-21).
 */
class PhaseProgressTest {

    @Test fun aRunningRunShowsItsStepAsAPercentage() {
        val p = RunController.Phase(running = true, step = 4, total = 22, startedAt = 1L)
        assertEquals("18%", p.stepLabel)
        val withSteps = RunController.Phase(running = true, step = 4, total = 21, startedAt = 1L)
        assertEquals("19%", withSteps.stepLabel)
    }

    @Test fun beforeTheFirstStepItSaysPreparing() {
        val p = RunController.Phase(running = true, startedAt = 1L)
        assertEquals(true, p.preparing)
        assertEquals(true, p.loading)
        assertNull(p.stepLabel)
    }

    @Test fun aStepThatIsNotTheAskedCountStaysAPlainPercentage() {
        val p = RunController.Phase(running = true, step = 10, total = 12, startedAt = 1L)
        assertEquals("83%", p.stepLabel)
    }

    @Test fun whilePreparingTheBarIsIndeterminateThenFollowsTheSteps() {
        // ⚠ No step yet: nothing trustworthy to draw — the bar must stay indeterminate, not fill on
        // elapsed time (reported 2026-12-21).
        val prep = RunController.Phase(running = true, startedAt = 1L)
        assertNull(prep.fractionAt(0L))
        assertNull(prep.fractionAt(60_000L))
        val p = RunController.Phase(running = true, step = 8, total = 9, startedAt = 1L)
        assertEquals(true, p.fractionAt(60_000L)!! > 0.9f)
        val done = RunController.Phase(running = true, step = 9, total = 9, startedAt = 1L)
        assertEquals(1f, done.fractionAt(60_000L)!!, 0.0f)
    }

    @Test fun anIdlePhaseHasNoBar() {
        assertNull(RunController.Phase().fraction)
    }

    @Test fun aRepeatedOrLowerStepNeverRewindsTheBar() {
        assertEquals(4, RunController.advancedStep(4, 20, 4, 20))
        assertEquals(4, RunController.advancedStep(4, 20, 2, 20))
        assertEquals(5, RunController.advancedStep(4, 20, 5, 20))
        assertEquals(0, RunController.advancedStep(0, 0, 0, 20))
    }

    @Test fun aFrameWithoutADenominatorIsIgnored() {
        assertNull(RunController.advancedStep(4, 20, 7, 0))
        assertNull(RunController.advancedStep(4, 20, 7, -1))
    }

    @Test fun aNewDenominatorStartsTheCountAfresh() {
        assertEquals(1, RunController.advancedStep(4, 20, 1, 9))
        assertEquals(9, RunController.advancedStep(4, 20, 9, 9))
    }
}
