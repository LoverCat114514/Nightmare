package com.abrah.nightmare.vlm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐ The negative box's describe: what looks WRONG in a picture, as a negative prompt (a Reddit user, 2026-12-08:
 * "describe image but for negative prompts, can never seem to get them right").
 *
 * ⚠⚠ **Why this file exists apart from [VisionPromptsTest].** The upstream test for this sits in
 * `VisionPromptsTest`, which is a `@RunWith(RobolectricTestRunner::class)` class — and Robolectric's native runtime
 * does not run on Linux/aarch64 (this phone): every test in that class dies with "The Robolectric native runtime is
 * not supported on Linux (aarch64)" before it reaches a single assertion.
 *
 * ⇒ [VisionPrompts] and [MossLayout] are PURE (org.json only, no Android imports), so this class has no runner at
 * all and really runs here: the FLAWS wording and the cleaning are checked on the machine that builds the app.
 * ⚠ The Robolectric class keeps the upstream test too, for the desktop/CI run.
 */
class VisionFlawsTest {

    /** ⭐⭐ The ask says what it wants: a NEGATIVE prompt, as comma-separated terms, lower case, at most 30. */
    @Test
    fun theAskIsForANegativePrompt() {
        val ask = VisionPrompts.ask(VisionPrompts.Style.FLAWS)
        assertTrue("the ask names the negative prompt: ${ask.user}", ask.user.contains("negative prompt"))
        assertTrue("the ask names the rendering faults: ${ask.user}", ask.user.contains("rendering faults"))
        assertTrue("the ask names the anatomy errors: ${ask.user}", ask.user.contains("anatomy errors"))
        assertTrue("the ask wants one line of terms: ${ask.user}", ask.user.contains("on one"))
        assertTrue("the ask caps the terms: ${ask.user}", ask.user.contains("at most 30 terms"))
        // ⚠ It is a LIST of terms, not a paragraph: the negative box takes one line.
        assertTrue("the ask wants no paragraph: ${ask.user}", ask.user.contains("nothing but the terms"))
    }

    /**
     * ⭐⭐⭐ **The answer becomes a negative prompt, cleaned like tags** (upstream's rule, and the one that matters:
     * the negative box wants comma-separated terms, not sentences).
     */
    @Test
    fun theAnswerIsCleanedLikeTags() {
        assertEquals(
            "blurry, extra fingers, watermark, worst quality",
            VisionPrompts.finish(VisionPrompts.Style.FLAWS, "Blurry, extra_fingers,\n- watermark, blurry, worst quality."),
        )
    }

    /** ⭐ The cleaning is [VisionPrompts.tags]'s: lower case, underscores to spaces, no repeats, no numbering. */
    @Test
    fun theCleaningIsTheTagsCleaning() {
        assertEquals(
            VisionPrompts.finish(VisionPrompts.Style.TAGS, "1girl, Solo, long_hair,\n- blue eyes, solo, school uniform."),
            VisionPrompts.finish(VisionPrompts.Style.FLAWS, "1girl, Solo, long_hair,\n- blue eyes, solo, school uniform."),
        )
    }

    /** ⭐ Nothing usable came back: null, so the button writes nothing. */
    @Test
    fun nothingUsableIsNull() {
        assertEquals(null, VisionPrompts.finish(VisionPrompts.Style.FLAWS, "  \n "))
    }
}
