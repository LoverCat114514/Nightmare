package com.abrah.nightmare

import com.abrah.nightmare.detail.Detailer
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ GitHub #217: on HexAnima's 8 Gen 1 route MOSS reads no sampler, schedule, shift, CFG or negative prompt, and at most 8
 * steps, so none of those is offered there. One test a control, each with its other half: off the route it is back.
 *
 * ⚠ Pure JVM: the route is decided by [Prefs.hexAnimaForce] and the knobs by the node, so nothing here needs a device.
 */
class HexMossKnobsJvmTest {

    @Before
    fun route() {
        Prefs.hexAnimaForce = true
    }

    @After
    fun reset() {
        Prefs.hexAnimaForce = false
        Prefs.v69Npu = true
    }

    private fun moss(vararg params: Pair<String, String>, inputs: Map<String, Source> = emptyMap()) =
        Node("gen", SdSampler.MOSS.name, params = mapOf("model" to HexAnima.MOSS_ID) + params, inputs = inputs)

    private fun offRoute(check: () -> Unit) {
        Prefs.v69Npu = false
        try { check() } finally { Prefs.v69Npu = true }
    }

    private fun hiddenOnlyOnTheRoute(knob: String) {
        assertTrue("$knob is a MOSS knob", SdSampler.MOSS.widgets.any { it.name == knob })
        assertTrue("$knob on the route", HexMossKnobs.unread(moss(), knob))
        offRoute { assertFalse("$knob off the route", HexMossKnobs.unread(moss(), knob)) }
    }

    /** ⚠ One dropdown pair draws both: the schedule is the suffix of the sampler's value. */
    @Test fun samplerAndSchedule() = hiddenOnlyOnTheRoute("scheduler")

    @Test fun shift() = hiddenOnlyOnTheRoute(SdSampler.SHIFT)

    @Test fun cfg() = hiddenOnlyOnTheRoute("cfg")

    @Test
    fun stepsEndAtEight() {
        fun max(n: Node) = HexMossKnobs.capped(n, SdSampler.MOSS.widgets).first { it.name == "steps" }.let { w ->
            w.max to BatchParams.sweepFor("steps", w.min, w.max, true).max
        }
        assertEquals("the slider and its sweep", 8.0 to 8.0, max(moss()))
        offRoute { assertEquals(60.0 to 60.0, max(moss())) }
        assertFalse("steps itself is read", HexMossKnobs.unread(moss(), "steps"))
        assertFalse("so is the seed", HexMossKnobs.unread(moss(), "seed"))
    }

    @Test
    fun negativePrompt() {
        fun graph(vararg fed: Node) = Graph(listOf(Node("p", PromptNode.name)) + fed)
        val wire = mapOf("prompt" to Source("p"))
        val onRoute = moss(inputs = wire)
        assertTrue(HexMossKnobs.negativeUnread(graph(onRoute), "p"))
        assertFalse("a prompt that feeds nothing yet keeps both boxes", HexMossKnobs.negativeUnread(graph(), "p"))
        assertFalse(
            "a second model still reads it",
            HexMossKnobs.negativeUnread(graph(onRoute, Node("sd", SdSampler.SD15.name, inputs = wire)), "p"),
        )
        offRoute { assertFalse(HexMossKnobs.negativeUnread(graph(onRoute), "p")) }
    }

    /** ⚠ The same MOSS on the same phone takes our own engine for these, which reads every knob. */
    @Test
    fun aRenderTheRunnerCannotMakeKeepsItsKnobs() {
        assertFalse("a picture going in", HexMossKnobs.unread(moss(inputs = mapOf("image" to Source("photo"))), "cfg"))
        assertFalse("a reference", HexMossKnobs.unread(moss(inputs = mapOf("reference" to Source("photo"))), "cfg"))
        assertFalse("Fix faces", HexMossKnobs.unread(moss(Detailer.FIX_FACES to "true"), "cfg"))
        assertFalse(
            "Inpaint",
            HexMossKnobs.unread(Node("i", SdSampler.MOSS_INPAINT.name, params = mapOf("model" to HexAnima.MOSS_ID)), "cfg"),
        )
        assertFalse("MOSS Base", HexMossKnobs.unread(moss("model" to "moss_image_base"), "cfg"))
        // ⚠ Anima on the same route keeps our sampler and CFG: only its DiT runs there.
        assertFalse(
            "Anima",
            HexMossKnobs.unread(Node("a", SdSampler.ANIMA_DIT.name, params = mapOf("model" to "anima_turbo_1_1")), "cfg"),
        )
    }

    /** ⚠ GitHub #34's trap: a sweep armed before the route was taken has no toggle left to turn it off. */
    @Test
    fun aSweepOnAHiddenKnobDoesNotRun() {
        val g = Graph(listOf(moss(BatchParams.keyFor("cfg") to "1..3", BatchParams.keyFor("seed") to "1..4")))
        assertEquals(listOf("seed"), BatchParams.axesOf(g).map { it.param })
        offRoute { assertEquals(setOf("cfg", "seed"), BatchParams.axesOf(g).map { it.param }.toSet()) }
    }

    /** ⭐ Past 8 the runner draws the 8-step picture again: rendered once, and counted and labelled as 8. */
    @Test
    fun aStepsSweepEndsAtEight() {
        fun axis(spec: String) = BatchParams.axesOf(Graph(listOf(moss(BatchParams.keyFor("steps") to spec)))).map { it.values }
        assertEquals(listOf(listOf("4", "6", "8")), axis("4..12 by 2"))
        assertEquals("one value is no sweep", emptyList<List<String>>(), axis("10, 20"))
        assertEquals("the armed row says the same", listOf("4", "6", "8"), BatchParams.valuesOf("steps", "4..12 by 2", moss()))
        offRoute { assertEquals(listOf(listOf("4", "6", "8", "10", "12")), axis("4..12 by 2")) }
    }

    /** ⭐ GitHub #222: 7 steps is not offered on the route; a kept 7 runs as 8, and every other number is left alone. */
    @Test
    fun sevenStepsRunAsEight() {
        fun steps(n: Node) = HexMossKnobs.settled(Graph(listOf(n))).nodes.single().params["steps"]
        assertEquals("8", steps(moss("steps" to "7")))
        for (s in listOf("4", "5", "6", "8", "20")) assertEquals(s, steps(moss("steps" to s)))
        offRoute { assertEquals("7", steps(moss("steps" to "7"))) }
        assertEquals("our own engine makes this one", "7", steps(moss("steps" to "7", Detailer.FIX_FACES to "true")))
        val same = Graph(listOf(moss("steps" to "6")))
        assertTrue("nothing to change, nothing to save", HexMossKnobs.settled(same) === same)
    }

    @Test
    fun aSweepLeavesSevenOut() {
        val g = Graph(listOf(moss()))
        assertEquals(listOf("5", "6", "8"), BatchParams.valuesOf("steps", "5, 6, 7, 8", g.nodes.single()))
        assertEquals(listOf("4", "5", "6", "8"), BatchParams.valuesOf("steps", "4..8 by 1", moss()))
        offRoute { assertEquals(listOf("5", "6", "7", "8"), BatchParams.valuesOf("steps", "5, 6, 7, 8", moss())) }
    }

    @Test
    fun theSliderWritesNoSeven() {
        val w = HexMossKnobs.capped(moss(), SdSampler.MOSS.widgets).first { it.name == "steps" }
        assertEquals(listOf(4, 5, 6, 8, 8), (4..8).map(w::raised))
        offRoute {
            assertEquals(7, HexMossKnobs.capped(moss(), SdSampler.MOSS.widgets).first { it.name == "steps" }.raised(7))
        }
    }

    @Test
    fun aTypedBatchOfStepsEndsAtEight() {
        val g = Graph(listOf(moss()))
        fun typed(param: String, text: String) = com.abrah.nightmare.canvas.typedValues(g, "gen" to param, text)
        assertEquals(listOf("6", "8"), typed("steps", "6, 8, 10, 12"))
        assertEquals("one run, and it says 8", listOf("8"), typed("steps", "10, 20"))
        assertEquals("only the steps end there", listOf("10", "20"), typed("seed", "10, 20"))
        offRoute { assertEquals(listOf("6", "8", "10", "12"), typed("steps", "6, 8, 10, 12")) }
    }

    /** ⭐ A picture's own records say only what the runner read ([told]). */
    @Test
    fun theRecordsSayOnlyWhatTheRunnerRead() {
        val p = mapOf("prompt" to "a fox", "negative" to "blurry", "cfg" to "3.5", "scheduler" to "euler", "steps" to "20", "seed" to "7")
        val onRoute = HexMossKnobs.told(p, runner = true)
        assertFalse("no cfg", "cfg" in onRoute)
        assertFalse("no scheduler", "scheduler" in onRoute)
        assertFalse("no negative", "negative" in onRoute)
        assertEquals("8 steps", "8", onRoute["steps"])
        assertEquals("the seed is read", "7", onRoute["seed"])
        assertEquals("off the route nothing is left out", p, HexMossKnobs.told(p, runner = false))
    }
}
