package com.abrah.nightmare.newui

import com.abrah.nightmare.Graph
import com.abrah.nightmare.Node
import com.abrah.nightmare.Source
import com.abrah.nightmare.newui.core.RunProgressGate
import com.abrah.nightmare.newui.core.RunProgressGate.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ The 88% jump: a loader's `8/8` was the run's first progress event and reached the
 * bar as `8/9` (2026-12-21). Only the sampler behind the output, and only its next
 * adjacent step, may move the bar.
 */
class RunProgressGateTest {

    private fun samplerGraph(samplerType: String, samplerInputs: Map<String, Source> = emptyMap()): Graph = Graph(
        listOf(
            Node("prompt", "core.prompt"),
            Node("generate", samplerType, inputs = samplerInputs),
            Node("output", "core.output", inputs = mapOf("media" to Source("generate"))),
        ),
    )

    private fun tracker(graph: Graph): RunProgressGate.Tracker {
        val t = RunProgressGate.Tracker(7L)
        t.setRule(RunProgressGate.ruleFor(graph))
        return t
    }

    @Test fun theSamplerBehindTheOutputIsTheProgressSource() {
        val graph = Graph(
            listOf(
                Node("prompt", "core.prompt"),
                Node("generate", "moss.sample"),
                Node("video", "wan.sample", inputs = mapOf("image" to Source("generate"))),
                Node("output", "core.output", inputs = mapOf("media" to Source("video"))),
            ),
        )
        assertEquals("video", RunProgressGate.targetSampler(graph)?.id)
    }

    @Test fun aGraphWithoutASamplerHasNoTrustedStep() {
        val graph = Graph(
            listOf(
                Node("image", "core.image"),
                Node("output", "core.output", inputs = mapOf("media" to Source("image"))),
            ),
        )
        assertNull(RunProgressGate.targetSampler(graph))
        assertNull(RunProgressGate.ruleFor(graph).nodeId)
    }

    @Test fun theFirstLoaderCountIsNotASamplingStep() {
        // MOSS txt2img: no picture is wired, so the first genuine sampler step is 1/9.
        val t = tracker(samplerGraph("moss.sample"))
        val loader = t.evaluate(7L, "generate", 8, 9)
        assertFalse(loader.accepted)
        assertEquals(Reason.NOT_SAMPLING, loader.reason)
    }

    @Test fun theRealSamplerStepsAdvanceOneByOne() {
        val t = tracker(samplerGraph("moss.sample"))
        assertTrue(t.evaluate(7L, "generate", 1, 9).accepted)
        assertTrue(t.evaluate(7L, "generate", 2, 9).accepted)
        assertEquals(Reason.REPEAT_OR_BACK, t.evaluate(7L, "generate", 2, 9).reason)
        assertEquals(Reason.REPEAT_OR_BACK, t.evaluate(7L, "generate", 1, 9).reason)
        assertTrue(t.evaluate(7L, "generate", 3, 9).accepted)
    }

    @Test fun aJumpOverAStepIsNotTrusted() {
        val t = tracker(samplerGraph("moss.sample"))
        assertTrue(t.evaluate(7L, "generate", 1, 9).accepted)
        assertEquals(Reason.NOT_SAMPLING, t.evaluate(7L, "generate", 3, 9).reason)
        // The rejected jump must not have moved the count: 2 is still the next step.
        assertTrue(t.evaluate(7L, "generate", 2, 9).accepted)
    }

    @Test fun anotherNodesCountNeverMovesTheBar() {
        val t = tracker(samplerGraph("moss.sample"))
        val other = t.evaluate(7L, "prompt", 8, 9)
        assertFalse(other.accepted)
        assertEquals(Reason.NODE_MISMATCH, other.reason)
    }

    @Test fun anOldRunsEventNeverMovesTheNewBar() {
        val t = tracker(samplerGraph("moss.sample"))
        val stale = t.evaluate(6L, "generate", 1, 9)
        assertFalse(stale.accepted)
        assertEquals(Reason.STALE_TASK, stale.reason)
        assertTrue(t.evaluate(7L, "generate", 1, 9).accepted)
    }

    @Test fun anImageWiredIntoADitShiftsTheFirstStepByOne() {
        // img2img: the picture is encoded before sampling, so the first real report is 2/9.
        val t = tracker(samplerGraph("moss.sample", mapOf("image" to Source("image"))))
        assertEquals(2, RunProgressGate.ruleFor(samplerGraph("moss.sample", mapOf("image" to Source("image")))).maxFirstStep)
        assertTrue(t.evaluate(7L, "generate", 2, 9).accepted)
        assertEquals(Reason.REPEAT_OR_BACK, t.evaluate(7L, "generate", 1, 9).reason)
    }

    @Test fun aZeroOrInvalidFrameIsIgnored() {
        val t = tracker(samplerGraph("moss.sample"))
        assertEquals(Reason.NOT_SAMPLING, t.evaluate(7L, "generate", 0, 9).reason)
        assertEquals(Reason.INVALID, t.evaluate(7L, "generate", 1, 0).reason)
        assertEquals(Reason.INVALID, t.evaluate(7L, "generate", 10, 9).reason)
    }

    @Test fun aCompositeVideoCountMaySkipNumbers() {
        val t = tracker(samplerGraph("wan.sample"))
        assertTrue(t.evaluate(7L, "generate", 1, 100).accepted)
        assertTrue(t.evaluate(7L, "generate", 40, 100).accepted)
        assertEquals(Reason.REPEAT_OR_BACK, t.evaluate(7L, "generate", 40, 100).reason)
    }
}
