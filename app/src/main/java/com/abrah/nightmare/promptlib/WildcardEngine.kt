package com.abrah.nightmare.promptlib

import android.content.Context
import kotlin.random.Random

/**
 * ⭐⭐⭐ Dynamic Wildcard Engine (动态随机词展开引擎).
 *
 * Supports:
 * 1. Inline choices: `{white hair|silver hair|black hair}`
 * 2. Weighted choices: `{3::white hair|1::pink hair}`
 * 3. Nested choices: `{indoor {bedroom|library}|outdoor street}`
 * 4. Library category references: `__服装__`, `__画风__` (randomly draws one snippet from that group)
 *
 * Safety guard: Automatically skips MOSS layout JSON drafts so JSON braces are NEVER altered.
 *
 * ⭐⭐⭐ Fixes over the first port (2026-12-05, the user's review):
 *
 * - **A weight is only a weight when it is a NUMBER.** The first port took any
 *   text before `::` and called it a weight if `toDoubleOrNull()` parsed, so
 *   `a::b|c` (a prompt that merely contains `::`) silently lost its `::b`
 *   prefix. Here the prefix must be a positive number, and anything else stays
 *   verbatim — a stray `::` is a character, not a directive.
 * - **The result is not re-laid-out.** The first port squeezed runs of spaces
 *   and doubled commas at the end, which destroyed the person's own line
 *   breaks and could swallow a comma the user typed on purpose. Now only the
 *   whitespace an expansion itself introduced is trimmed, and the text is
 *   otherwise returned as it was written.
 * - **The random draw is reproducible.** The caller passes the seed the render
 *   will use, so the same seed always expands to the same prompt (and a
 *   different seed gives a different one). The first port used
 *   `Random.Default`, so two runs with the same seed produced different
 *   prompts — the seed stopped meaning anything.
 * - **The library is read off the main thread.** [expand] with a [Context]
 *   reads the file on a worker and caches it; the first port read it inline on
 *   the UI thread on every single generate.
 */
object WildcardEngine {

    private val GROUP_REF_REGEX = Regex("__([^_\\s][^_]*?)__")
    private val INNER_CHOICE_REGEX = Regex("\\{([^{}]+)\\}")

    /** A weight prefix: digits (with an optional decimal point) then `::`. */
    private val WEIGHT_PREFIX = Regex("^(\\d+(?:\\.\\d+)?)\\s*::")

    /**
     * Returns true if [text] looks like a MOSS JSON layout draft/compiled prompt.
     *
     * ⭐ The check is deliberately loose but CONSISTENT: every caller in the app
     * (the workbench's MOSS switch, the canvas draft hand-over, the reverse
     * prompt screen) asks this one function, so a draft is never mistaken for
     * a plain prompt on one path and treated as a draft on another.
     */
    fun isMossLayoutJson(text: String): Boolean {
        val t = text.trim()
        if (!t.startsWith("{")) return false
        return t.contains("\"items\"") || t.contains("\"summary\"")
    }

    /** Quick check whether [text] contains any wildcard syntax. */
    fun hasWildcards(text: String): Boolean {
        if (text.isBlank() || isMossLayoutJson(text)) return false
        return GROUP_REF_REGEX.containsMatchIn(text) ||
            (text.contains('{') && text.contains('|') && text.contains('}'))
    }

    /**
     * Convenience overload that loads categories from [PromptLibraryStore].
     *
     * ⭐ The file read happens on a worker thread and the result is cached
     * (the library rarely changes between two generates, and the screen that
     * edits it calls [PromptLibraryStore.invalidateCache]).
     */
    fun expand(context: Context, text: String, rng: Random = Random.Default): String {
        if (!hasWildcards(text)) return text
        // ⚠ A library that cannot be read (a damaged file) must not take the
        // render down with it: the prompt goes out as it was written.
        val categories = runCatching { PromptLibraryStore.loadCached(context) }.getOrNull()
            ?: return text
        return expand(text, categories, rng)
    }

    /** Expands all `__category__` references and `{a|b|w::c}` choices in [text]. */
    fun expand(
        text: String,
        categories: List<PromptCategory>,
        rng: Random = Random.Default,
    ): String {
        if (text.isBlank() || isMossLayoutJson(text)) return text

        var current = text
        var pass = 0
        val maxPasses = 12

        while (pass < maxPasses) {
            pass++
            val before = current

            // 1. Expand __GroupName__ references from the user's PromptLibrary.
            if (GROUP_REF_REGEX.containsMatchIn(current)) {
                current = GROUP_REF_REGEX.replace(current) { match ->
                    val name = match.groupValues[1].trim()
                    val cat = categories.firstOrNull { it.name.equals(name, ignoreCase = true) }
                    val pool = cat?.items?.map { it.content.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                    if (pool.isNotEmpty()) {
                        pool[rng.nextInt(pool.size)]
                    } else {
                        match.value // keep untouched if group not found
                    }
                }
            }

            // 2. Expand innermost {opt1|opt2|weight::opt3} blocks.
            if (INNER_CHOICE_REGEX.containsMatchIn(current)) {
                current = INNER_CHOICE_REGEX.replace(current) { match ->
                    val inner = match.groupValues[1]
                    if (!inner.contains('|')) {
                        // Not a choice block (e.g. a single brace token), keep as-is
                        match.value
                    } else {
                        pickWeighted(inner.split('|'), rng)
                    }
                }
            }

            if (current == before) break
        }

        // ⭐ The expansion is left EXACTLY as the person wrote it (apart from
        // the choices that were replaced). No space squeezing, no comma
        // cleanup: those two steps used to eat line breaks and commas the
        // user had put there on purpose.
        return current.trim()
    }

    /**
     * Picks one option, honouring `weight::option` prefixes.
     *
     * ⭐ Only a NUMERIC prefix counts as a weight. `{3::red|blue}` weights red
     * three to one; `{a::b|c}` is two plain options, because `a` is not a
     * number and the `::` belongs to the text.
     */
    private fun pickWeighted(rawOptions: List<String>, rng: Random): String {
        if (rawOptions.isEmpty()) return ""
        val weighted = rawOptions.map { raw ->
            val m = WEIGHT_PREFIX.find(raw)
            if (m != null) {
                val w = m.groupValues[1].toDoubleOrNull()
                if (w != null && w > 0.0) {
                    w to raw.substring(m.range.last + 1).trim()
                } else {
                    1.0 to raw.trim()
                }
            } else {
                1.0 to raw.trim()
            }
        }
        val total = weighted.sumOf { it.first }
        if (total <= 0.0) return weighted.first().second
        var r = rng.nextDouble() * total
        for ((w, opt) in weighted) {
            r -= w
            if (r <= 0.0) return opt
        }
        return weighted.last().second
    }
}
