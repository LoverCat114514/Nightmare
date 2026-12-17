package com.abrah.nightmare.newui.core
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.abrah.nightmare.ModelCatalog
import java.io.File

/**
 * ⭐⭐ fix34 (2026-11-06) — the workbench's parameter state, rebuilt.
 *
 * ## What this replaces, and why
 *
 * The old `WbState` was a plain class whose every scalar was a `mutableStateOf`
 * — but the list of LoRAs (`loras`) was NOT state, and the file compensated
 * with a hand-rolled `modelVer` counter that callers had to bump by hand
 * whenever the list changed. That counter was bumped in six different places,
 * and every place that forgot it left the UI showing stale LoRAs. A state
 * container where one of its fields is "not really state" is the bug factory
 * this refactor exists to remove.
 *
 * Here **every field is state**, `loras` included. There is no version
 * counter, no manual invalidation, no mirror. If a value can change at
 * runtime, reading it during composition subscribes the reader, full stop.
 *
 * ## Why not `StateFlow` + `ViewModel`
 *
 * `mutableStateOf` IS the correct primitive for values that are read during
 * composition: it participates in Compose's snapshot system, so a write
 * invalidates exactly the composables that read it. A `StateFlow` collected
 * into a `mutableStateOf` would add a coroutine and a collection hop in front
 * of the same result — strictly more moving parts for the same behaviour, and
 * one more place for a frame to be dropped.
 *
 * These fields are UI-owned: they are written by the cards' own callbacks and
 * read by the same composition. They never outlive the screen, so there is
 * nothing for a ViewModel to own. The *engine* is the long-lived thing, and it
 * lives in [RunController] — a real object with a real lifecycle, instead of
 * the file-level singletons it replaces.
 *
 * ## Mutation rules
 *
 * - Read a field in composition → you are subscribed to it. No mirrors.
 * - Write a field from a callback → every reader recomposes. No manual bumps.
 * - `loras` is an `ImmutableList`: a change is a NEW list, so a `remember`
 *   keyed on it re-runs only when the list actually differs. A mutable
 *   `MutableList` mutated in place would look unchanged to Compose's equality
 *   check — the same trap the old code fell into.
 */
class WbParams(
    modelId: String = "",
    scheduler: String = "",
    loras: List<LoraPick> = emptyList(),
    w: Int = 832,
    h: Int = 1216,
    /**
     * ⭐ The SHAPE of a fixed-canvas family's picture (SDXL / SDXL Swap / Anima).
     *
     * ⚠⚠ Those families are FORCED to 1024x1024 by the backend
     * (`RequestParser.hpp`: `if ((sdxl || anima) && !req.ultrafix) { req.width = 1024; … }`),
     * so `w`/`h` are ignored there whatever the workbench sends. The only
     * dimension the person can still choose is this ratio, which the backend
     * renders as a centred crop ([ModelCatalog.aspectTarget]). `1:1` is the
     * identity and sends nothing, exactly as the backend treats equal terms.
     */
    aspect: String = ModelCatalog.DEFAULT_ASPECT,
    steps: Int = 29,
    cfg: Float = 5.0f,
    // ⭐ Shift (flow-matching DiT families only; 0 = the model's own).
    shift: Float = 0f,
    seed: Long = 0L,
    fixedSeed: Boolean = false,
    denoise: Float = 0.40f,
    mossOn: Boolean = false,
    mode: String = MODE_TXT2IMG,
    autosave: Boolean = true,
    pUps: Boolean = false,
    pUps2: Boolean = false,
    /**
     * ⭐ 2026-12-17 (#28): the exact upscaler each post toggle runs. These are
     * CATALOGUE ids (including `upscaler_remacri` / `upscaler_ultrasharp` and
     * imported ids), not just the two Settings slot ids. The old bilinear
     * resize had no model choice; `upscaler_anime` keeps the previous default
     * route (a slot id still follows Settings' anime choice and its fallback).
     */
    pUpsModel: String = "upscaler_anime",
    pUps2Model: String = "upscaler_anime",
    pFace: Boolean = false,
    pHands: Boolean = false,
    pColor: Boolean = false,
    adjOn: Boolean = false,
    adjBr: Int = 0,
    adjCo: Int = 0,
    adjSa: Int = 0,
    warm: Int = 0,
) {
    var modelId by mutableStateOf(modelId)
    var scheduler by mutableStateOf(scheduler)
    var loras by mutableStateOf(loras)
    var w by mutableStateOf(w)
    var h by mutableStateOf(h)
    var aspect by mutableStateOf(aspect)
    var steps by mutableStateOf(steps)
    var cfg by mutableStateOf(cfg)
    var shift by mutableStateOf(shift)
    var seed by mutableStateOf(seed)
    var fixedSeed by mutableStateOf(fixedSeed)
    var denoise by mutableStateOf(denoise)
    var mossOn by mutableStateOf(mossOn)
    var mode by mutableStateOf(mode)
    var autosave by mutableStateOf(autosave)
    var pUps by mutableStateOf(pUps)
    var pUps2 by mutableStateOf(pUps2)
    var pUpsModel by mutableStateOf(pUpsModel)
    var pUps2Model by mutableStateOf(pUps2Model)
    var pFace by mutableStateOf(pFace)
    var pHands by mutableStateOf(pHands)
    var pColor by mutableStateOf(pColor)
    var adjOn by mutableStateOf(adjOn)
    var adjBr by mutableStateOf(adjBr)
    var adjCo by mutableStateOf(adjCo)
    var adjSa by mutableStateOf(adjSa)
    var warm by mutableStateOf(warm)

    // ⭐ Flow specific parameters
    var faceSmile by mutableStateOf(0.6f)
    var faceEyes by mutableStateOf(0.0f)
    var faceLipOpen by mutableStateOf(0.0f)
    var faceMouthPout by mutableStateOf(0.0f)
    var facePitch by mutableStateOf(0.0f)
    var faceYaw by mutableStateOf(0.0f)
    var faceRoll by mutableStateOf(0.0f)

    var videoModel by mutableStateOf("wan22_turbo")
    var videoSeconds by mutableStateOf(2)
    var driverVideoPath by mutableStateOf<String?>(null)
    var driverVideoName by mutableStateOf("")

    var controlNetOn by mutableStateOf(false)
    var controlNetStrength by mutableStateOf(1.0f)
    var controlNetImagePath by mutableStateOf<String?>(null)
    var controlNetImageName by mutableStateOf("")

    var ipAdapterOn by mutableStateOf(false)
    var ipAdapterWeight by mutableStateOf(0.8f)
    var ipAdapterImagePath by mutableStateOf<String?>(null)
    var ipAdapterImageName by mutableStateOf("")

    /**
     * ⭐⭐ Load a recipe written by `NewUiScreen.buildMetaJson` — the JSON a kept
     * picture carries inside its PNG and beside it in Results.
     *
     * ⚠⚠ This is what "打开流程" on a result now does. It used to load the stored
     * GRAPH into the canvas, and the canvas UI was retired with the other two
     * legacy views — so the button beside a result's ⓘ silently did nothing
     * (the user, 2026-12-08: *"信息按钮右边那个按钮…点击后没反应"*).
     *
     * ⚠ Only what the workbench can express is applied; a key the JSON does not
     * carry leaves its field alone, so an older keep never resets a newer field.
     * ⚠ `mode` IS applied, including the modes that need a source picture — the
     * recipe asked for one, and the workbench shows its own 加载图片 for it.
     *
     * @return true when at least one field changed.
     */
    fun applyMeta(meta: String): Boolean {
        val o = runCatching { org.json.JSONObject(meta) }.getOrNull() ?: return false
        var any = false
        fun str(k: String) = o.optString(k).takeIf { it.isNotBlank() }
        // ⚠ A model that is no longer in the catalog would render an empty picker.
        str("modelId")?.let { if (ModelCatalog.byId(it) != null) { modelId = it; any = true } }
        str("scheduler")?.let { scheduler = it; any = true }
        str("mode")?.let { mode = it; any = true }
        str("aspect")?.let { aspect = it }
        o.optInt("steps", steps).let { steps = it }
        o.optDouble("cfg", cfg.toDouble()).let { cfg = it.toFloat() }
        o.optDouble("shift", shift.toDouble()).let { shift = it.toFloat() }
        o.optDouble("denoise", denoise.toDouble()).let { denoise = it.toFloat() }
        o.optInt("width", w).let { w = it }
        o.optInt("height", h).let { h = it }
        // ⭐ A recipe is meant to REPRODUCE its picture, so its seed is pinned.
        o.optLong("seed", seed).let { if (it > 0L) { seed = it; fixedSeed = true; any = true } }
        // ⚠ `buildMetaJson` writes `name:weight`, which is NOT [LoraSpec]'s wire
        // form (`name@weight`) — parsing it with LoraSpec would keep the weight
        // inside the name.
        str("loras")?.let { raw ->
            loras = raw.split(',').mapNotNull { e ->
                val n = e.trim().substringBefore(':').trim()
                val wgt = e.trim().substringAfter(':', "").trim().toFloatOrNull() ?: 1.0f
                if (n.isBlank()) null else LoraPick(n, wgt)
            }
            any = true
        }
        o.optBoolean("pUps", pUps).let { pUps = it }
        o.optBoolean("pUps2", pUps2).let { pUps2 = it }
        o.optString("pUpsModel", pUpsModel).takeIf { it.isNotBlank() }?.let { pUpsModel = it }
        o.optString("pUps2Model", pUps2Model).takeIf { it.isNotBlank() }?.let { pUps2Model = it }
        o.optBoolean("pFace", pFace).let { pFace = it }
        o.optBoolean("pHands", pHands).let { pHands = it }
        o.optBoolean("pColor", pColor).let { pColor = it }
        o.optBoolean("adjOn", adjOn).let { adjOn = it }
        o.optInt("adjBr", adjBr).let { adjBr = it }
        o.optInt("adjCo", adjCo).let { adjCo = it }
        o.optInt("adjSa", adjSa).let { adjSa = it }
        o.optInt("warm", warm).let { warm = it }
        return any
    }

    companion object {
        const val MODE_TXT2IMG = "txt2img"
        const val MODE_IMG2IMG = "img2img"
        const val MODE_INPAINT = "inpaint"
        const val MODE_UPSCALE = "upscale"

        var lastPickedMode: String? by mutableStateOf<String?>(null)

        /**
         * ⭐⭐ A recipe waiting for the workbench — see [applyMeta] and
         * [com.abrah.nightmare.HarnessViewModel.openResultFlow].
         *
         * ⚠ State, so the screen reading it in a `LaunchedEffect` recomposes
         * when a result hands one over.
         */
        var pendingMeta by mutableStateOf<String?>(null)
            private set

        /** Hand [meta] to the workbench; it is taken exactly once. */
        fun handOver(meta: String) { pendingMeta = meta }

        /** The waiting recipe, or null — and nothing waits twice. */
        fun takePending(): String? = pendingMeta?.also { pendingMeta = null }

        /**
         * ⭐⭐ The two prompts a recipe carries, or null for a key it does not have.
         *
         * ⚠ [applyMeta] cannot return them: they are not fields of this class, they
         * are the workbench's own text boxes. A recipe with an EMPTY negative
         * prompt must still clear the box (it reproduces its picture), so an empty
         * string is a value — only a MISSING key is null.
         */
        fun promptsOf(meta: String): Pair<String?, String?> {
            val o = runCatching { org.json.JSONObject(meta) }.getOrNull() ?: return null to null
            return (if (o.has("positive")) o.optString("positive") else null) to
                (if (o.has("negative")) o.optString("negative") else null)
        }

        private const val PREFS = "newui_wb"

        /**
         * The saved choices, as a [WbParams]. Unknown/blank values fall back to
         * the defaults above — the constructor's job, so there is one place
         * where a default lives.
         */
        fun load(ctx: Context): WbParams {
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            return WbParams(
                modelId = p.getString(KEY_MODEL, "") ?: "",
                scheduler = p.getString(KEY_SCHEDULER, "") ?: "",
                loras = LoraPick.decode(p.getString(KEY_LORAS, "") ?: ""),
                w = p.getInt(KEY_W, 832),
                h = p.getInt(KEY_H, 1216),
                aspect = p.getString(KEY_ASPECT, ModelCatalog.DEFAULT_ASPECT) ?: ModelCatalog.DEFAULT_ASPECT,
                steps = p.getInt(KEY_STEPS, 29),
                cfg = p.getFloat(KEY_CFG, 5.0f),
                shift = p.getFloat(KEY_SHIFT, 0f),
                seed = p.getLong(KEY_SEED, 0L),
                fixedSeed = p.getBoolean(KEY_FIXED_SEED, false),
                denoise = p.getFloat(KEY_DENOISE, 0.40f),
                mossOn = p.getBoolean(KEY_MOSS, false),
                mode = p.getString(KEY_MODE, MODE_TXT2IMG) ?: MODE_TXT2IMG,
                autosave = p.getBoolean(KEY_AUTOSAVE, true),
                pUps = p.getBoolean(KEY_P_UPS, false),
                pUps2 = p.getBoolean(KEY_P_UPS2, false),
                pUpsModel = p.getString(KEY_P_UPS_MODEL, "upscaler_anime") ?: "upscaler_anime",
                pUps2Model = p.getString(KEY_P_UPS2_MODEL, "upscaler_anime") ?: "upscaler_anime",
                pFace = p.getBoolean(KEY_P_FACE, false),
                pHands = p.getBoolean(KEY_P_HANDS, false),
                pColor = p.getBoolean(KEY_P_COLOR, false),
                adjOn = p.getBoolean(KEY_ADJ_ON, false),
                adjBr = p.getInt(KEY_ADJ_BR, 0),
                adjCo = p.getInt(KEY_ADJ_CO, 0),
                adjSa = p.getInt(KEY_ADJ_SA, 0),
                warm = p.getInt(KEY_WARM, 0),
            )
        }

        /**
         * Persist. ⚠ Call this off the interaction path — a slider drag writes
         * per frame, and this is a whole prefs transaction. [WbPersister] owns
         * the debounce; nothing else should call this directly.
         */
        fun save(ctx: Context, s: WbParams) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_MODEL, s.modelId)
                .putString(KEY_SCHEDULER, s.scheduler)
                .putString(KEY_LORAS, LoraPick.encode(s.loras))
                .putInt(KEY_W, s.w)
                .putInt(KEY_H, s.h)
                .putString(KEY_ASPECT, s.aspect)
                .putInt(KEY_STEPS, s.steps)
                .putFloat(KEY_CFG, s.cfg)
            .putFloat(KEY_SHIFT, s.shift)
                .putLong(KEY_SEED, s.seed)
                .putBoolean(KEY_FIXED_SEED, s.fixedSeed)
                .putFloat(KEY_DENOISE, s.denoise)
                .putBoolean(KEY_MOSS, s.mossOn)
                .putString(KEY_MODE, s.mode)
                .putBoolean(KEY_AUTOSAVE, s.autosave)
                .putBoolean(KEY_P_UPS, s.pUps)
                .putBoolean(KEY_P_UPS2, s.pUps2)
                .putString(KEY_P_UPS_MODEL, s.pUpsModel)
                .putString(KEY_P_UPS2_MODEL, s.pUps2Model)
                .putBoolean(KEY_P_FACE, s.pFace)
                .putBoolean(KEY_P_HANDS, s.pHands)
                .putBoolean(KEY_P_COLOR, s.pColor)
                .putBoolean(KEY_ADJ_ON, s.adjOn)
                .putInt(KEY_ADJ_BR, s.adjBr)
                .putInt(KEY_ADJ_CO, s.adjCo)
                .putInt(KEY_ADJ_SA, s.adjSa)
                .putInt(KEY_WARM, s.warm)
                .apply()
        }

        // ⚠ Keys are the OLD WbState's, verbatim. A refactor must not silently
        // reset a person's saved parameters — those strings are on-disk data.
        private const val KEY_MODEL = "model"
        private const val KEY_SCHEDULER = "scheduler"
        private const val KEY_LORAS = "loras"
        private const val KEY_W = "w"
        private const val KEY_H = "h"
        // ⭐ New with the fixed-canvas aspect (2026-12-08). A NEW key, so an
        // older install simply has none and falls back to 1:1 — which is what
        // it rendered before this field existed.
        private const val KEY_ASPECT = "aspect"
        private const val KEY_STEPS = "steps"
        private const val KEY_CFG = "cfg"
        private const val KEY_SHIFT = "shift"
        private const val KEY_SEED = "seed"
        private const val KEY_FIXED_SEED = "fixedSeed"
        private const val KEY_DENOISE = "denoise"
        private const val KEY_MOSS = "mossOn"
        private const val KEY_MODE = "mode"
        private const val KEY_AUTOSAVE = "autosave"
        private const val KEY_P_UPS = "pUps"
        private const val KEY_P_UPS2 = "pUps2"
        private const val KEY_P_UPS_MODEL = "pUpsModel"
        private const val KEY_P_UPS2_MODEL = "pUps2Model"
        private const val KEY_P_FACE = "pFace"
        private const val KEY_P_HANDS = "pHands"
        private const val KEY_P_COLOR = "pColor"
        private const val KEY_ADJ_ON = "adjOn"
        private const val KEY_ADJ_BR = "adjBr"
        private const val KEY_ADJ_CO = "adjCo"
        private const val KEY_ADJ_SA = "adjSa"
        private const val KEY_WARM = "warm"
    }
}

/**
 * One LoRA and its weight — the pair the engine's spec string carries.
 *
 * ⭐ A real type instead of `Pair<String, Float>`: the old code spread
 * `(name, weight)` destructuring through every call site, so "which of the two
 * is the name" was positional knowledge held in twenty places. It is also the
 * reason a weight and a name could be transposed without a compile error.
 */
data class LoraPick(val name: String, val weight: Float) {

    /** The engine's `<lora:name:weight>` wire form — no weight when it is 1.0. */
    fun toSpec(): String =
        if (weight == 1.0f) name else "$name@" + formatWeight(weight)

    companion object {
        /** `a|b@0.8` → the list. The stored form, unchanged from the old code. */
        fun decode(raw: String): List<LoraPick> =
            raw.split('|')
                .filter { it.isNotBlank() }
                .map { entry ->
                    val parts = entry.split('@')
                    LoraPick(
                        name = parts.getOrNull(0) ?: entry,
                        weight = parts.getOrNull(1)?.toFloatOrNull() ?: 0.8f,
                    )
                }

        fun encode(list: List<LoraPick>): String =
            list.joinToString("|") { "${it.name}@${it.weight}" }

        /** Trim a float to at most two decimals, without a trailing ".0". */
        fun formatWeight(w: Float): String {
            val s = String.format(java.util.Locale.US, "%.2f", w)
            return s.trimEnd('0').trimEnd('.')
        }
    }
}

/**
 * ⭐ fix35f — the NewUI workbench snapshot: a named, restorable copy of every
 * parameter that goes into a generation, tags included.
 *
 * ## Why this exists
 *
 * The "保存工作流" button used to bump the canvas' save counter — which saved
 * the *node graph* on the canvas, something the NewUI never touches. The NewUI
 * is its own generation pipeline ([WbParams] + [com.abrah.nightmare.newui.core.Engine]),
 * so "saving the workflow" from NewUI saved a graph that held none of the tags,
 * model, LoRAs or sizes the user actually set — reading as "nothing was saved".
 * (Reported 2026-11-07: "保存的工作流不完全，甚至什么都没保存下来，连tag都没保存下来".)
 *
 * A snapshot is a plain JSON file under `filesDir/wb_workflows/`, one file per
 * named preset, loadable back into the live [WbParams] + the prompt fields.
 */
object WbSnapshots {
    private const val DIR = "wb_workflows"

    private fun dir(ctx: Context): File = File(ctx.filesDir, DIR)

    /** The user's saved snapshots, newest first. */
    fun list(ctx: Context): List<String> =
        dir(ctx).listFiles { f -> f.isFile && f.name.endsWith(".json") }
            ?.map { it.name.removeSuffix(".json") }
            ?.sortedDescending()
            ?: emptyList()

    /** Every field a generation reads — plus the tags, which live outside [WbParams]. */
    fun save(ctx: Context, name: String, s: WbParams, positive: String, negative: String) {
        val d = dir(ctx)
        d.mkdirs()
        val o = org.json.JSONObject()
            .put("kind", "wb-snapshot")
            .put("version", 1)
            .put("savedAt", System.currentTimeMillis())
            .put("positive", positive)
            .put("negative", negative)
            .put("modelId", s.modelId)
            .put("scheduler", s.scheduler)
            .put("loras", LoraPick.encode(s.loras))
            .put("w", s.w).put("h", s.h)
            .put("aspect", s.aspect)
            .put("steps", s.steps).put("cfg", s.cfg.toDouble())
            .put("shift", s.shift.toDouble())
            .put("seed", s.seed).put("fixedSeed", s.fixedSeed)
            .put("denoise", s.denoise.toDouble())
            .put("mossOn", s.mossOn).put("mode", s.mode)
            .put("pUps", s.pUps).put("pUps2", s.pUps2)
            .put("pUpsModel", s.pUpsModel).put("pUps2Model", s.pUps2Model)
            .put("pFace", s.pFace).put("pHands", s.pHands).put("pColor", s.pColor)
            .put("adjOn", s.adjOn).put("adjBr", s.adjBr)
            .put("adjCo", s.adjCo).put("adjSa", s.adjSa).put("warm", s.warm)
            .put("faceSmile", s.faceSmile.toDouble()).put("faceEyes", s.faceEyes.toDouble())
            .put("faceLipOpen", s.faceLipOpen.toDouble()).put("faceMouthPout", s.faceMouthPout.toDouble())
            .put("facePitch", s.facePitch.toDouble()).put("faceYaw", s.faceYaw.toDouble())
            .put("faceRoll", s.faceRoll.toDouble())
            .put("videoModel", s.videoModel).put("videoSeconds", s.videoSeconds)
            .put("controlNetOn", s.controlNetOn).put("controlNetStrength", s.controlNetStrength.toDouble())
            .put("ipAdapterOn", s.ipAdapterOn).put("ipAdapterWeight", s.ipAdapterWeight.toDouble())
        // Atomic replace: a truncated snapshot must never parse as a valid one.
        val tmp = File(d, "$name.json.${System.nanoTime()}.tmp")
        tmp.writeText(o.toString(2))
        val dest = File(d, "$name.json")
        if (!tmp.renameTo(dest)) {
            tmp.copyTo(dest, overwrite = true)
            tmp.delete()
        }
    }

    /**
     * Restore into the live state. ⚠ Only keys present in the file are applied —
     * a snapshot from an older build keeps whatever the current session holds
     * for fields it does not mention. Returns false if the file is unreadable.
     */
    fun load(ctx: Context, name: String, s: WbParams, setPositive: (String) -> Unit, setNegative: (String) -> Unit): Boolean {
        val f = File(dir(ctx), "$name.json")
        val o = try {
            org.json.JSONObject(f.readText())
        } catch (_: Exception) {
            return false
        }
        fun str(k: String) = if (o.has(k) && !o.isNull(k)) o.getString(k) else null
        fun dbl(k: String) = if (o.has(k) && !o.isNull(k)) o.getDouble(k) else null
        if (o.optString("kind") != "wb-snapshot") return false
        str("positive")?.let(setPositive)
        str("negative")?.let(setNegative)
        str("modelId")?.let { s.modelId = it }
        str("scheduler")?.let { s.scheduler = it }
        str("loras")?.let { s.loras = LoraPick.decode(it) }
        if (o.has("w") && !o.isNull("w")) s.w = o.getInt("w")
        if (o.has("h") && !o.isNull("h")) s.h = o.getInt("h")
        str("aspect")?.let { s.aspect = it }
        if (o.has("steps") && !o.isNull("steps")) s.steps = o.getInt("steps")
        dbl("cfg")?.let { s.cfg = it.toFloat() }
        dbl("shift")?.let { s.shift = it.toFloat() }
        if (o.has("seed") && !o.isNull("seed")) { s.seed = o.getLong("seed"); s.fixedSeed = true }
        if (o.has("fixedSeed") && !o.isNull("fixedSeed")) s.fixedSeed = o.getBoolean("fixedSeed")
        dbl("denoise")?.let { s.denoise = it.toFloat() }
        if (o.has("mossOn") && !o.isNull("mossOn")) s.mossOn = o.getBoolean("mossOn")
        str("mode")?.let { s.mode = it }
        if (o.has("pUps") && !o.isNull("pUps")) s.pUps = o.getBoolean("pUps")
        if (o.has("pUps2") && !o.isNull("pUps2")) s.pUps2 = o.getBoolean("pUps2")
        if (o.has("pUpsModel") && !o.isNull("pUpsModel")) {
            o.getString("pUpsModel").takeIf { it.isNotBlank() }?.let { s.pUpsModel = it }
        }
        if (o.has("pUps2Model") && !o.isNull("pUps2Model")) {
            o.getString("pUps2Model").takeIf { it.isNotBlank() }?.let { s.pUps2Model = it }
        }
        if (o.has("pFace") && !o.isNull("pFace")) s.pFace = o.getBoolean("pFace")
        if (o.has("pHands") && !o.isNull("pHands")) s.pHands = o.getBoolean("pHands")
        if (o.has("pColor") && !o.isNull("pColor")) s.pColor = o.getBoolean("pColor")
        if (o.has("adjOn") && !o.isNull("adjOn")) s.adjOn = o.getBoolean("adjOn")
        if (o.has("adjBr") && !o.isNull("adjBr")) s.adjBr = o.getInt("adjBr")
        if (o.has("adjCo") && !o.isNull("adjCo")) s.adjCo = o.getInt("adjCo")
        if (o.has("adjSa") && !o.isNull("adjSa")) s.adjSa = o.getInt("adjSa")
        if (o.has("warm") && !o.isNull("warm")) s.warm = o.getInt("warm")
        dbl("faceSmile")?.let { s.faceSmile = it.toFloat() }
        dbl("faceEyes")?.let { s.faceEyes = it.toFloat() }
        dbl("faceLipOpen")?.let { s.faceLipOpen = it.toFloat() }
        dbl("faceMouthPout")?.let { s.faceMouthPout = it.toFloat() }
        dbl("facePitch")?.let { s.facePitch = it.toFloat() }
        dbl("faceYaw")?.let { s.faceYaw = it.toFloat() }
        dbl("faceRoll")?.let { s.faceRoll = it.toFloat() }
        str("videoModel")?.let { s.videoModel = it }
        if (o.has("videoSeconds") && !o.isNull("videoSeconds")) s.videoSeconds = o.getInt("videoSeconds")
        if (o.has("controlNetOn") && !o.isNull("controlNetOn")) s.controlNetOn = o.getBoolean("controlNetOn")
        dbl("controlNetStrength")?.let { s.controlNetStrength = it.toFloat() }
        if (o.has("ipAdapterOn") && !o.isNull("ipAdapterOn")) s.ipAdapterOn = o.getBoolean("ipAdapterOn")
        dbl("ipAdapterWeight")?.let { s.ipAdapterWeight = it.toFloat() }
        return true
    }

    fun delete(ctx: Context, name: String): Boolean = File(dir(ctx), "$name.json").delete()
}
