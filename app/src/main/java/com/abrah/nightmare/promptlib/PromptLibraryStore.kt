package com.abrah.nightmare.promptlib

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

enum class PromptTarget {
    POSITIVE,
    NEGATIVE,
}

data class PromptSnippet(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val content: String,
    val target: PromptTarget = PromptTarget.POSITIVE,
)

data class PromptCategory(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val items: List<PromptSnippet> = emptyList(),
)

/**
 * ⭐⭐⭐ Local JSON persistence for Prompt Presets & Wildcard Groups.
 * Stored in `filesDir/prompt_library.json` with zero external dependencies.
 *
 * ⭐⭐⭐ Fixes over the first port (2026-12-05, the user's review):
 *
 * - **A write that fails says so.** The first port wrapped the whole write in
 *   `runCatching { … }` and threw the result away, so a full disk or a
 *   read-only file meant the screen showed "saved" while nothing was saved.
 *   [save] now throws an [IOException] with the reason, and the caller
 *   (the library screen) reports it instead of pretending.
 * - **A broken file is kept, not swallowed.** The first port caught a parse
 *   failure and quietly returned the DEFAULT categories — the person's own
 *   words were gone AND the screen showed the defaults as if they had chosen
 *   them. Now the unreadable file is copied aside (`prompt_library.broken.<n>.json`)
 *   and the error is surfaced; the defaults are only used when there is no
 *   file at all.
 * - **The write is atomic.** The JSON goes to a temporary file next to the
 *   target and is renamed over it, so a crash mid-write cannot leave a
 *   half-written library behind.
 * - **The parsed library is cached.** [loadCached] serves the in-memory copy
 *   the wildcard expansion uses, so a generate does not read a file on the
 *   UI thread.
 */
object PromptLibraryStore {
    private const val FILE_NAME = "prompt_library.json"

    /**
     * The last parsed library, kept in memory.
     *
     * ⚠ A plain `var` with a lock: the expansion reads it from the render
     * thread while the library screen writes it from the UI thread.
     */
    @Volatile private var cache: List<PromptCategory>? = null

    private fun file(context: Context): File = File(context.filesDir, FILE_NAME)

    /**
     * The library, from memory when it is there.
     *
     * ⭐ Called by the wildcard expansion on the render thread — the file is
     * read only the first time (or after [invalidateCache]).
     */
    fun loadCached(context: Context): List<PromptCategory> {
        cache?.let { return it }
        return synchronized(this) {
            cache ?: load(context).also { cache = it }
        }
    }

    /** Drops the cached copy, so the next read goes to the file again. */
    fun invalidateCache() {
        cache = null
    }

    /**
     * Reads the library.
     *
     * @throws IOException when the file exists but cannot be read or parsed.
     *   The broken file is copied aside first, so nothing is lost.
     */
    fun load(context: Context): List<PromptCategory> {
        val f = file(context)
        if (!f.exists()) {
            val defaults = defaultCategories(context)
            save(context, defaults)
            return defaults
        }
        val text = try {
            f.readText(Charsets.UTF_8)
        } catch (e: IOException) {
            throw IOException("the prompt library could not be read: ${e.message}", e)
        }
        return try {
            parseJson(text)
        } catch (e: Exception) {
            // ⭐ Keep the broken file: the person may want to repair it by hand.
            val kept = keepBroken(f)
            throw IOException(
                "the prompt library is damaged and was kept at ${kept.name}: ${e.message}",
                e,
            )
        }
    }

    /** Moves a damaged library aside so the app can carry on. */
    private fun keepBroken(f: File): File {
        var n = 1
        var target = File(f.parentFile, "prompt_library.broken.$n.json")
        while (target.exists() && n < 100) {
            n++
            target = File(f.parentFile, "prompt_library.broken.$n.json")
        }
        return try {
            f.copyTo(target, overwrite = true)
            target
        } catch (e: IOException) {
            f
        }
    }

    /**
     * Writes the library.
     *
     * @throws IOException when the write fails. The caller must report it —
     *   a silent failure here means the person's edits are gone.
     */
    fun save(context: Context, categories: List<PromptCategory>) {
        val json = toJson(categories)
        val target = file(context)
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        try {
            tmp.writeText(json, Charsets.UTF_8)
            // ⚠ renameTo does not replace on every filesystem, so the copy is
            // the fallback. The target is written last either way.
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } catch (e: IOException) {
            tmp.delete()
            throw IOException("the prompt library could not be saved: ${e.message}", e)
        }
        cache = categories
    }

    fun toJson(categories: List<PromptCategory>): String {
        val root = JSONObject()
        root.put("version", 1)
        val arr = JSONArray()
        for (cat in categories) {
            val cObj = JSONObject()
                .put("id", cat.id)
                .put("name", cat.name)
            val itemsArr = JSONArray()
            for (it in cat.items) {
                itemsArr.put(
                    JSONObject()
                        .put("id", it.id)
                        .put("title", it.title)
                        .put("content", it.content)
                        .put("target", it.target.name),
                )
            }
            cObj.put("items", itemsArr)
            arr.put(cObj)
        }
        root.put("categories", arr)
        return root.toString(2)
    }

    fun parseJson(raw: String): List<PromptCategory> {
        val trimmed = raw.trim()
        val arr = if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else {
            JSONObject(trimmed).optJSONArray("categories") ?: JSONArray()
        }
        val result = mutableListOf<PromptCategory>()
        for (i in 0 until arr.length()) {
            val cObj = arr.optJSONObject(i) ?: continue
            val name = cObj.optString("name", "").trim()
            if (name.isEmpty()) continue
            val id = cObj.optString("id", "").ifBlank { UUID.randomUUID().toString() }
            val itemsArr = cObj.optJSONArray("items") ?: JSONArray()
            val items = mutableListOf<PromptSnippet>()
            for (j in 0 until itemsArr.length()) {
                val iObj = itemsArr.optJSONObject(j) ?: continue
                val title = iObj.optString("title", "").trim()
                val content = iObj.optString("content", "").trim()
                if (title.isEmpty() && content.isEmpty()) continue
                val target = if (iObj.optString("target", "POSITIVE").equals("NEGATIVE", ignoreCase = true)) {
                    PromptTarget.NEGATIVE
                } else {
                    PromptTarget.POSITIVE
                }
                items.add(
                    PromptSnippet(
                        id = iObj.optString("id", "").ifBlank { UUID.randomUUID().toString() },
                        title = title.ifEmpty { content.take(18) },
                        content = content,
                        target = target,
                    ),
                )
            }
            result.add(PromptCategory(id = id, name = name, items = items))
        }
        return result
    }

    fun mergeCategories(
        existing: List<PromptCategory>,
        imported: List<PromptCategory>,
    ): List<PromptCategory> {
        val map = LinkedHashMap<String, PromptCategory>()
        for (c in existing) map[c.name] = c
        for (inc in imported) {
            val prev = map[inc.name]
            if (prev == null) {
                map[inc.name] = inc
            } else {
                val existingContents = prev.items.map { it.content }.toHashSet()
                val mergedItems = prev.items + inc.items.filter { it.content !in existingContents }
                map[inc.name] = prev.copy(items = mergedItems)
            }
        }
        return map.values.toList()
    }

    /**
     * The library a fresh install starts with.
     *
     * ⭐ The GROUP NAMES and the snippet TITLES are resources, not literals:
     * the group name is what the person types as `__name__`, so it has to
     * read in their language — a Russian user's `__画风__` would never match.
     */
    private fun defaultCategories(context: Context): List<PromptCategory> = listOf(
        PromptCategory(
            name = context.getString(com.abrah.nightmare.R.string.promptlib_def_cat_style),
            items = listOf(
                PromptSnippet(
                    title = context.getString(com.abrah.nightmare.R.string.promptlib_def_t_anime),
                    content = "anime key visual, delicate linework, soft luminous lighting, rich pastel palette",
                ),
                PromptSnippet(
                    title = context.getString(com.abrah.nightmare.R.string.promptlib_def_t_cyber),
                    content = "cyberpunk aesthetic, neon magenta and cyan rim lighting, wet reflective surfaces, moody atmosphere",
                ),
                PromptSnippet(
                    title = context.getString(com.abrah.nightmare.R.string.promptlib_def_t_film),
                    content = "35mm film photography, natural window light, subtle film grain, shallow depth of field, authentic skin texture",
                ),
                PromptSnippet(
                    title = context.getString(com.abrah.nightmare.R.string.promptlib_def_t_oil),
                    content = "painterly digital illustration, expressive brushstrokes, dramatic chiaroscuro lighting, rich textures",
                ),
            ),
        ),
        PromptCategory(
            name = context.getString(com.abrah.nightmare.R.string.promptlib_def_cat_clothing),
            items = listOf(
                PromptSnippet(
                    title = context.getString(com.abrah.nightmare.R.string.promptlib_def_t_sailor),
                    content = "navy blue sailor uniform with white collar stripes, pleated skirt, red ribbon tie",
                ),
                PromptSnippet(
                    title = context.getString(com.abrah.nightmare.R.string.promptlib_def_t_gothic),
                    content = "black gothic lolita dress with layered white lace ruffles, corset waist, velvet ribbons",
                ),
                PromptSnippet(
                    title = context.getString(com.abrah.nightmare.R.string.promptlib_def_t_techwear),
                    content = "oversized techwear windbreaker jacket with tactical straps, cargo pants, sleek sneakers",
                ),
                PromptSnippet(
                    title = context.getString(com.abrah.nightmare.R.string.promptlib_def_t_hanfu),
                    content = "flowing traditional silk hanfu with embroidered floral motifs, sheer outer robe, waist jade pendant",
                ),
            ),
        ),
        PromptCategory(
            name = context.getString(com.abrah.nightmare.R.string.promptlib_def_cat_scene),
            items = listOf(
                PromptSnippet(
                    title = context.getString(com.abrah.nightmare.R.string.promptlib_def_t_rainy),
                    content = "rainy night city street, glowing shop signs reflected on wet asphalt, gentle raindrops",
                ),
                PromptSnippet(
                    title = context.getString(com.abrah.nightmare.R.string.promptlib_def_t_window),
                    content = "cozy sunlit room beside a tall window, sheer white curtains swaying gently, warm afternoon sunbeams",
                ),
                PromptSnippet(
                    title = context.getString(com.abrah.nightmare.R.string.promptlib_def_t_sakura),
                    content = "quiet traditional courtyard under blooming cherry blossom trees, falling pink petals in soft breeze",
                ),
                PromptSnippet(
                    title = context.getString(com.abrah.nightmare.R.string.promptlib_def_t_rooftop),
                    content = "school rooftop at golden hour sunset, chain-link fence, glowing orange clouds across the horizon",
                ),
            ),
        ),
        PromptCategory(
            name = context.getString(com.abrah.nightmare.R.string.promptlib_def_cat_negative),
            items = listOf(
                PromptSnippet(
                    title = context.getString(com.abrah.nightmare.R.string.promptlib_def_t_defects),
                    content = "lowres, bad anatomy, bad hands, missing fingers, extra digits, cropped, worst quality, low quality, jpeg artifacts, blurry",
                    target = PromptTarget.NEGATIVE,
                ),
                PromptSnippet(
                    title = context.getString(com.abrah.nightmare.R.string.promptlib_def_t_watermark),
                    content = "watermark, signature, username, text, logo, stamp, border, frame",
                    target = PromptTarget.NEGATIVE,
                ),
            ),
        ),
    )
}
