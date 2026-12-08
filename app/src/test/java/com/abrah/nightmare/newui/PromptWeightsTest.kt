package com.abrah.nightmare.newui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐ The prompt-weight quick adjust (the user, 2026-12-08 / 2026-12-09).
 *
 * ⚠ Pure string work on purpose: these run on the JVM, where `org.json` is a
 * stub, so nothing here may go through [com.abrah.nightmare.MossLayout].
 */
class PromptWeightsTest {

    @Test fun aCommaPromptIsOneTagPerCommaAndKeepsItsSpaces() {
        val p = "masterpiece, 1girl, red hair"
        val tags = parseTags(p)
        assertEquals(listOf("masterpiece", "1girl", "red hair"), tags.map { it.text })
        assertEquals("masterpiece, (1girl:1.3), red hair", setTagWeight(p, tags[1], 1.3f))
        assertEquals("masterpiece, 1girl, red hair", setTagWeight(p, tags[1], null))
    }

    @Test fun aCommaInsideBracketsStaysOneTag() {
        val p = "(a, b:1.2), sharp"
        val tags = parseTags(p)
        assertEquals(2, tags.size)
        assertEquals("a, b", tags[0].text)
        assertEquals(1.2f, tags[0].weight)
        // ⚠ "还原" writes the BARE text: dropping the weight drops the wrapper too,
        // exactly as it does in A1111 — `(a, b:1.2)` becomes `a, b`.
        assertEquals("a, b, sharp", setTagWeight(p, tags[0], null))
        assertEquals("(a, b:1.5), sharp", setTagWeight(p, tags[0], 1.5f))
    }

    @Test fun aSentenceIsOfferedWordByWord() {
        val p = "a photo of a girl standing in a field, sharp"
        val tags = parseTags(p)
        assertTrue("a sentence must not be one tag: $tags", tags.size > 2)
        val girl = tags.first { it.text == "girl" }
        assertEquals("a photo of a (girl:1.2) standing in a field, sharp", setTagWeight(p, girl, 1.2f))
    }

    @Test fun aWeightedWordInsideASentenceKeepsItsWeight() {
        val p = "a photo of a (girl:1.3) standing in a field"
        val girl = parseTags(p).first { it.text == "girl" }
        assertEquals(1.3f, girl.weight)
        assertEquals("a photo of a (girl:1.5) standing in a field", setTagWeight(p, girl, 1.5f))
    }

    @Test fun aPastedLayoutOnlyOffersItsCaption() {
        val draft = """{"summary":{"caption":"a girl in a field, sharp"},"items":[{"label":"character","caption":"a girl","bbox":[0,0,500,900]}],"bbox_coord_space":"abs_centralized","bbox_format":"yxyx"}"""
        val tags = parseTags(draft)
        assertEquals(listOf("a girl in a field", "sharp"), tags.map { it.text })
        val out = setTagWeight(draft, tags[1], 1.4f)
        assertEquals(
            draft.replace("\"a girl in a field, sharp\"", "\"a girl in a field, (sharp:1.4)\""),
            out,
        )
    }

    @Test fun aDraftWithNoCaptionOffersNothing() {
        val draft = """{"summary":{"caption":""},"items":[{"label":"object","caption":"a cup","bbox":[0,0,100,100]}]}"""
        assertTrue(parseTags(draft).isEmpty())
    }

    @Test fun aNormalPromptIsNotADraft() {
        assertNull(layoutCaptionSpan("a girl, sharp"))
        assertEquals(2, parseTags("a girl, sharp").size)
    }
}
