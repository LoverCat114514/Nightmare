package com.abrah.nightmare.promptlib

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * The wildcard engine's rules, as the person meets them:
 *
 * - `{a|b}` picks one,
 * - `{a|b|3::c}` weighs the choices,
 * - `__group__` pulls a whole group in,
 * - a layout (the MOSS JSON) is never touched.
 */
class WildcardEngineTest {

    private fun always(first: String) = object : Random() {
        override fun nextBits(bitCount: Int): Int = 0
        override fun nextDouble(): Double = 0.0
    }

    @Test
    fun aChoiceExpandsToOneOfTheOptions() {
        val out = WildcardEngine.expand("a {x|y|z} b", emptyList(), always("x"))
        assertEquals("a x b", out)
    }

    @Test
    fun aDoubleColonInsideAnOptionIsNotAWeight() {
        // ⚠ "a::b" is not a number, so it is NOT a weight: it stays in the text.
        val out = WildcardEngine.expand("{a::b|c}", emptyList(), always(""))
        assertTrue("the option kept its own text: $out", out.contains("::"))
    }

    @Test
    fun aWeightIsOnlyANumberInFront() {
        // "3::c" IS a weight, so the option list is [a, b] and "c" is the weight.
        val out = WildcardEngine.expand("{a|b|3::c}", emptyList(), always(""))
        assertTrue("one of the plain options: $out", out == "a" || out == "b")
    }

    @Test
    fun aGroupReferenceIsReplacedByTheGroupsText() {
        val cats = listOf(PromptCategory(name = "服装", items = listOf(PromptSnippet(title = "t", content = "coat"))))
        val out = WildcardEngine.expand("__服装__", cats, always(""))
        assertEquals("coat", out)
    }

    @Test
    fun aGroupWithNoEntriesStaysAsItIs() {
        val cats = listOf(PromptCategory(name = "empty", items = emptyList()))
        val out = WildcardEngine.expand("__empty__", cats, always(""))
        assertEquals("__empty__", out)
    }

    @Test
    fun aLayoutIsNeverRolled() {
        val layout = "{\"items\":[{\"label\":\"object\"}],\"summary\":{\"caption\":\"x\"}}"
        assertTrue(WildcardEngine.isMossLayoutJson(layout))
        assertEquals(layout, WildcardEngine.expand(layout, emptyList(), always("")))
    }

    @Test
    fun aPlainPromptIsLeftAlone() {
        assertEquals("1girl, smiling", WildcardEngine.expand("1girl, smiling", emptyList(), always("")))
    }

    @Test
    fun theUsersSpacingSurvivesTheRoll() {
        // ⚠ The roll must not reformat what the person typed.
        val out = WildcardEngine.expand("a,  b", emptyList(), always(""))
        assertEquals("a,  b", out)
    }
}
