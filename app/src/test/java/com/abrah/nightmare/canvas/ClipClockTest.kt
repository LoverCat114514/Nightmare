package com.abrah.nightmare.canvas

import com.abrah.nightmare.MainView
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ The canvas clip clock ticks only where it is drawn: the canvas view, with no library
 * sheet over it. It used to tick at every vsync in the library destinations, and to redraw the
 * hidden canvas behind Models, Flows/Results and Settings.
 */
class ClipClockTest {
    @Test
    fun theCanvasWithAClipTicks() = assertTrue(clipClockRuns(MainView.NEWUI, covered = false, hasClips = true))

    @Test
    fun noClipNoTick() = assertFalse(clipClockRuns(MainView.NEWUI, covered = false, hasClips = false))

    @Test
    fun theLibraryDestinationsDoNotTick() {
        for (v in listOf(MainView.MODELS, MainView.FLOWS, MainView.RESULTS)) {
            assertFalse("$v", clipClockRuns(v, covered = false, hasClips = true))
        }
    }

    @Test
    fun aLibrarySheetOverTheCanvasStopsTheTick() =
        assertFalse(clipClockRuns(MainView.NEWUI, covered = true, hasClips = true))
}
