package com.abrah.nightmare.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ GitHub #212: a DiT's last slot is the decode, which can stand at "88%" for minutes on a CPU decode and read
 * as a hang. [RunLogState.decoding] names it, and [RunLogState.stepLabel] says it in words.
 */
class RunDecodingLabelTest {
    private fun label(state: RunLogState, word: String = "decoding") = state.stepLabel(word)

    @Test
    fun theDecodeIsNamed() {
        val dit = RunLogState(step = 8 to 9, lastIsDecode = true)
        assertTrue(dit.decoding)
        assertEquals("decoding", label(dit))
    }

    @Test
    fun stillDrawingKeepsItsPercentage() {
        val dit = RunLogState(step = 7 to 9, lastIsDecode = true)
        assertFalse(dit.decoding)
        assertEquals("77%", label(dit))
        assertEquals("70%", label(dit.copy(step = 7 to 10)))
    }

    @Test
    fun aNonDitModelIsNeverDecoding() {
        val sdxl = RunLogState(step = 8 to 9)
        assertFalse(sdxl.decoding)
        assertEquals("88%", label(sdxl))
    }

    @Test
    fun theLastStepIsNotTheDecode() {
        val done = RunLogState(step = 9 to 9, lastIsDecode = true)
        assertFalse(done.decoding)
        assertEquals("100%", label(done))
    }

    @Test
    fun noStepYetIsAPercentage() {
        assertEquals("0%", label(RunLogState(step = 0 to 1)))
        assertFalse(RunLogState(step = 0 to 1, lastIsDecode = true).decoding)
        assertNull(label(RunLogState()))
    }
}
