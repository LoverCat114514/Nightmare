package com.abrah.nightmare

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * ⭐⭐ A kohya-named DiT LoRA (`lora_unet_layers_0_proj_q.lora_down.weight`) renamed to the engine's names
 * (`diffusion_model.layers.0.proj.q.lora_down.weight`), once, before the DiT engine sees the file.
 *
 * ⚠⚠ Why (Saved #8838-8841, 2026-12-07, MOSS-Image): two CivitAI MOSS LoRAs did nothing. Their keys were kohya's
 * underscore form; the engine binds the dotted `diffusion_model.*` form and skips names it cannot place. A tester's
 * own converter (the same rename) made them work. kohya's form flattens every `.` to `_`, so it cannot be undone
 * by rule (`proj_q` may be `proj.q` or `proj_q`): the model's OWN tensor names ([modulesOf], from its `dit.gguf` or
 * `dit.safetensors` header) decide each one. A key with no match, or two, is left as it was.
 *
 * ⚠ Text-encoder keys (`lora_te*`) are left alone: the DiT engine has no use for them either way.
 * ⚠ Header only: the data is copied byte for byte (the offsets are relative to the data, so they do not move).
 * ⚠ Written to a `.part` and renamed, as [LoraClean] does, so a kill mid-rewrite leaves the original.
 *
 * ⚠⚠⚠ **What this file changed on 2026-12-14 (audit P2-1…P2-4, P3-12).** The rename used to fail
 * SILENTLY — a `runCatching{}.getOrDefault(0)` in two places swallowed every error, and `0` meant both
 * "nothing to do" and "it did not work". ⇒ [ensure] now returns an [Outcome] that says which of the three
 * happened, and every failure carries a REASON that reaches the run log and the diagnostic log.
 *
 *  * **P2-1 — the GGUF head is no longer capped at 16 MB.** A DiT whose KV section plus tensor table is
 *    larger than that could not be read at all, so no module name was found, so no key was renamed, so
 *    the LoRA did nothing — with no message anywhere. ⇒ [ggufModules] reads with a window that GROWS
 *    (1 MB → 64 MB, [LoraClean]'s own ceiling) until the table fits.
 *  * **P2-3 — the rename is REVERSIBLE and says which model it was made for.** The old names are written
 *    into the file's own `__metadata__` ([META_MAP]), so a LoRA renamed for model A and then used with
 *    model B is put BACK to kohya's names and renamed for B, instead of being silently ignored.
 *  * **P2-4 — a failed rewrite leaves no `.part` behind.** A `.part` is a FULL-SIZE copy of the LoRA
 *    (a big one is hundreds of MB) in the one folder the user never opens, and nothing ever swept it.
 *  * **P3-12 — one rename at a time per file.** The node path and the API path could write the same
 *    `.part` at the same moment; the file is now written under a per-file lock.
 */
object LoraKohya {

    private const val PREFIX = "lora_unet_"
    private const val TARGET = "diffusion_model."

    /** ⭐ The metadata key that says WHICH model the file was renamed for (audit P2-3). */
    private const val META_FOR = "nightmare.kohya_renamed_for"

    /** ⭐ The metadata key that holds the old→new names, so the rename can be undone (audit P2-3). */
    private const val META_MAP = "nightmare.kohya_renames"

    /** ⚠ The FIRST GGUF head read: 1 MB. Most DiT tables fit in this many bytes. */
    private const val GGUF_HEAD_MIN = 1L shl 20

    /** ⚠ The LARGEST GGUF head read: 64 MB — the same ceiling [LoraClean.MAX_HEADER] uses. */
    private const val GGUF_HEAD_MAX = 64L shl 20

    /**
     * ⭐⭐ **What a rename attempt did** — so "nothing to do" and "it did not work" are different answers.
     *
     * ⚠⚠ The old `ensure` returned a number, and `0` meant both "this LoRA is not kohya-named" and "the
     * rename failed". ⇒ The caller could not tell the user anything, and the LoRA simply did not work
     * (audit P2-2). ⇒ Now the three cases are three types, and [Failed] carries the reason.
     */
    sealed interface Outcome {
        /** ⭐ [count] keys were renamed, for the model [model]. */
        data class Renamed(val count: Int, val model: String) : Outcome

        /** ⭐ Nothing to do: the file is not kohya-named, or it is already renamed for this model. */
        data object NotNeeded : Outcome

        /** ⚠⚠ It could NOT be renamed, and [why] says why — the sentence a person can act on. */
        data class Failed(val why: String) : Outcome
    }

    /** ⚠ One writer per file (audit P3-12): the node path and the API path met on the same `.part`. */
    private fun lockFor(path: String): Any = LoraClean.lockFor(path)

    /**
     * ⭐ Renames [lora]'s kohya keys against [dit]'s module names.
     *
     * ⚠ Blocking: off the main thread.
     *
     * @param dit the DiT weights file the names are decided against — ⚠ THE RUNNING ONE
     *   ([BackendProcess.launchedDitFile]), never the node's own choice: the engine binds the names it
     *   loads, and a rename for another model is worse than no rename at all (audit P2-8).
     */
    fun ensure(lora: File, dit: File?): Outcome {
        if (!lora.isFile) return Outcome.NotNeeded
        if (!lora.name.endsWith(".safetensors", ignoreCase = true)) return Outcome.NotNeeded
        return synchronized(lockFor(lora.absolutePath)) { ensureLocked(lora, dit) }
    }

    private fun ensureLocked(lora: File, dit: File?): Outcome {
        val (headerLen, header) = LoraClean.readHeader(lora)
            ?: return Outcome.Failed("${lora.name}: its header could not be read")
        val meta = header.optJSONObject("__metadata__")
        // ⭐⭐ The names the file had BEFORE any rename (audit P2-3), and the model it was renamed for.
        val recorded: Map<String, String> = meta?.optString(META_MAP)?.takeIf { it.isNotBlank() }
            ?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?.let { m -> m.keys().asSequence().associateWith { key -> m.optString(key) } }
            .orEmpty()
        val renamedFor = meta?.optString(META_FOR)?.takeIf { it.isNotBlank() }
        val model = dit?.let { modelIdOf(it) }.orEmpty()

        // ⚠ Already renamed for THIS model: nothing to do, and nothing to undo.
        if (recorded.isNotEmpty() && renamedFor != null && renamedFor == model) return Outcome.NotNeeded

        // ⚠⭐ Renamed for ANOTHER model: put kohya's names back first, so the file can be renamed for this
        // one. ⚠ Before this, a LoRA renamed for A was used for B and the engine bound NOTHING — the file
        // was already renamed, so there was nothing left to rename, and it failed silently (audit P2-3).
        val undo: Map<String, String> = recorded.entries.associate { (old, new) -> new to old }
        val keysNow: List<String> = header.keys().asSequence().filter { it != "__metadata__" }.toList()
        val working: List<String> = keysNow.map { undo[it] ?: it }

        // ⚠ Nothing kohya-named: this file is not one (or its map is not ours). Nothing to do.
        val kohya = working.filter { it.startsWith(PREFIX) }
        if (kohya.isEmpty()) return Outcome.NotNeeded

        // ⚠⚠ No model weights to rename against: the LoRA cannot be renamed, and saying so is the whole
        // point of [Outcome] (audit P2-2).
        if (dit == null) return Outcome.Failed("${lora.name}: there is no model weights file to rename it against")
        val modules = try {
            modulesOf(dit)
        } catch (e: IOException) {
            return Outcome.Failed("${lora.name}: ${e.message ?: "the model's tensor names could not be read"}")
        }
        if (modules.isEmpty()) {
            return Outcome.Failed("${lora.name}: the model's tensor names could not be read, so no kohya name could be matched")
        }

        val renames = renames(working, modules)
        if (renames.isEmpty()) {
            return Outcome.Failed(
                "${lora.name}: ${kohya.size} kohya names match none of this model's modules, so the engine would bind none of them",
            )
        }

        // ⭐ The new header: the renamed keys, the old `__metadata__` kept, and the two new keys that make
        // the rename reversible (audit P2-3).
        val out = JSONObject()
        val newMeta = JSONObject()
        meta?.keys()?.forEach { key -> newMeta.put(key, meta.opt(key)) }
        newMeta.put(META_FOR, model)
        val map = JSONObject()
        renames.forEach { (old, new) -> map.put(old, new) }
        newMeta.put(META_MAP, map.toString())
        out.put("__metadata__", newMeta)
        for (key in keysNow) {
            val name = renames[undo[key] ?: key] ?: (undo[key] ?: key)
            out.put(name, header.getJSONObject(key))
        }

        try {
            rewrite(lora, out, headerLen)
        } catch (e: Exception) {
            return Outcome.Failed("${lora.name}: the renamed copy could not be written (${e.message ?: e.javaClass.simpleName})")
        }
        return Outcome.Renamed(renames.size, model)
    }

    /**
     * ⭐ The identity of the model a rename was made for: the weights file's own folder.
     *
     * ⚠ The folder, not the file name: `dit.gguf` and `dit.safetensors` are the same model, and a rename for
     * one must not be undone because the other is there.
     */
    private fun modelIdOf(dit: File): String = dit.parentFile?.name?.takeIf { it.isNotBlank() } ?: dit.name

    /**
     * ⭐ Pure: each kohya key of [keys] that names exactly one of [modules] (underscores for dots), to its new name.
     * `lora_unet_<module>.<rest>` becomes `diffusion_model.<module>.<rest>`; `<rest>` is kept (`lora_down.weight`,
     * `lora_up.weight`, `alpha`, `dora_scale`).
     */
    internal fun renames(keys: List<String>, modules: Set<String>): Map<String, String> {
        // ⚠ Two modules flattening to one name are ambiguous: neither is used.
        val flat = modules.groupBy { it.replace('.', '_') }.filterValues { it.size == 1 }.mapValues { it.value[0] }
        val taken = keys.toHashSet()
        val out = LinkedHashMap<String, String>()
        for (k in keys) {
            if (!k.startsWith(PREFIX)) continue
            val dot = k.indexOf('.', PREFIX.length)
            if (dot < 0) continue
            val module = flat[k.substring(PREFIX.length, dot)] ?: continue
            val renamed = TARGET + module + k.substring(dot)
            if (renamed in taken) continue
            taken += renamed
            out[k] = renamed
        }
        return out
    }

    /**
     * ⭐ Pure: a DiT's module paths from its tensor names: the last part (`weight`, `bias`, `scale`) dropped, and
     * the `model.diffusion_model.` / `diffusion_model.` prefix too. ⚠ A fused `qkv` also stands for its `q`, `k`
     * and `v`: LoRAs target them apart and the engine joins them onto the fused weight (`dit/093`, `docs/MOSS.md`).
     */
    internal fun modulesFromTensors(names: Iterable<String>): Set<String> {
        val out = HashSet<String>()
        for (raw in names) {
            val name = raw.removePrefix("model.").removePrefix("diffusion_model.")
            val cut = name.lastIndexOf('.')
            if (cut <= 0) continue
            val module = name.substring(0, cut)
            out += module
            val leaf = module.substringAfterLast('.')
            if ("qkv" in leaf) for (one in listOf("q", "k", "v")) {
                out += module.substring(0, module.length - leaf.length) + leaf.replace("qkv", one)
            }
        }
        return out
    }

    /**
     * ⭐ The module paths of [dit] (a `.gguf` or `.safetensors`).
     *
     * ⚠⚠ Throws [IOException] when the names cannot be read — ⚠ and that is the CHANGE (audit P2-1/P2-2):
     * the old version returned an EMPTY SET, which the caller read as "no kohya names to rename" — the same
     * silence as "nothing to do", and the reason a LoRA could stop working with nothing said.
     */
    internal fun modulesOf(dit: File): Set<String> =
        if (dit.name.endsWith(".gguf", ignoreCase = true)) ggufModules(dit) else safetensorsModules(dit)

    /**
     * ⭐⭐ A GGUF's tensor names, read with a window that GROWS until the table fits (audit P2-1).
     *
     * ⚠⚠⚠ **WHY this is not a fixed size.** The old code read a FIXED 16 MB and gave up if the table did
     * not fit — with the comment "a DiT GGUF's table is ~15-50 KB", which is true of the tensor table and
     * NOT of the KV section: a llama-style GGUF carries its whole vocabulary there, and [GgufHeader]
     * itself allows a 1 MB string per key. ⇒ A DiT whose KV section plus tensor table passed 16 MB was
     * UNREADABLE: no module names, no rename, no LoRA — and no message anywhere.
     *
     * ⇒ So the window starts at [GGUF_HEAD_MIN] and doubles up to [GGUF_HEAD_MAX] (64 MB, the same
     * ceiling [LoraClean] uses for a safetensors header), and it grows ONLY while the failure says the
     * table was TRUNCATED: a file that is not a GGUF at all fails on the first read and is not retried.
     */
    private fun ggufModules(dit: File): Set<String> {
        var window = GGUF_HEAD_MIN
        val limit = minOf(dit.length(), GGUF_HEAD_MAX)
        while (true) {
            val head = readHead(dit, window)
            try {
                val table = GgufHeader.parse(head)
                val names = JSONObject(table.json).keys().asSequence()
                    .filter { it != "__metadata__" }.toList()
                return modulesFromTensors(names)
            } catch (e: IOException) {
                // ⚠ Only a TRUNCATED table is worth a bigger window.
                val truncated = e.message?.contains("larger than expected") == true
                if (!truncated || window >= limit) {
                    throw IOException("${dit.name}: ${e.message ?: "its tensor table could not be read"}", e)
                }
                window = minOf(window * 2, limit)
            }
        }
    }

    /** ⭐ A safetensors model's tensor names, from its own header. */
    private fun safetensorsModules(dit: File): Set<String> {
        val header = LoraClean.readHeader(dit)?.second
            ?: throw IOException("${dit.name}: its header could not be read")
        val names = header.keys().asSequence().filter { it != "__metadata__" }.toList()
        return modulesFromTensors(names)
    }

    /** ⚠ The first [bytes] of [file] (fewer when the file is shorter). */
    private fun readHead(file: File, bytes: Long): ByteArray {
        val want = minOf(bytes, file.length()).toInt()
        val buf = ByteArray(want)
        file.inputStream().use { s ->
            var n = 0
            while (n < buf.size) { val r = s.read(buf, n, buf.size - n); if (r < 0) break; n += r }
            return buf.copyOf(n)
        }
    }

    /**
     * ⭐ Writes the new header over [lora] and copies its data byte for byte.
     *
     * ⚠⚠ The new file is assembled BESIDE the old one and swapped in, so a kill mid-rewrite leaves the
     * original whole. ⚠⚠ And when it fails, the half-written copy is DELETED (audit P2-4): a `.part` is a
     * FULL-SIZE copy of the LoRA — hundreds of MB for a big one — in `_loras/`, the one folder the user
     * never opens, and nothing ever swept it.
     */
    private fun rewrite(lora: File, header: JSONObject, headerLen: Long) {
        var json = header.toString().toByteArray()
        val pad = (8 - json.size % 8) % 8
        if (pad > 0) json += ByteArray(pad) { ' '.code.toByte() }

        val part = File(lora.parentFile, lora.name + ".part")
        try {
            RandomAccessFile(lora, "r").use { src ->
                part.outputStream().buffered(1 shl 20).use { dst ->
                    dst.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(json.size.toLong()).array())
                    dst.write(json)
                    src.seek(8L + headerLen)
                    val buf = ByteArray(1 shl 20)
                    while (true) {
                        val n = src.read(buf)
                        if (n < 0) break
                        dst.write(buf, 0, n)
                    }
                }
            }
            // ⚠ The swap: the new file takes the old one's place. ⚠ A copy fallback would TRUNCATE the
            // user's file first, so a kill in the middle of it left a broken LoRA (audit P2-3); the copy is
            // made into a second temporary and THAT is swapped in, so the original is whole until the swap.
            if (!part.renameTo(lora)) {
                val swap = File(lora.parentFile, lora.name + ".swap")
                try {
                    part.copyTo(swap, overwrite = true)
                } catch (e: Throwable) {
                    swap.delete()
                    throw e
                }
                part.delete()
                if (!swap.renameTo(lora)) {
                    swap.delete()
                    throw IOException("the renamed copy could not be put in place")
                }
            }
        } catch (e: Throwable) {
            part.delete()
            throw e
        }
    }

    /**
     * ⭐ The DiT file the backend reads for [spec] ([ModelSpec.launchDir]): `dit.gguf` first, as the backend
     * prefers it (`CustomModels`), else `dit.safetensors`; null when neither is there.
     */
    fun ditFileOf(context: android.content.Context, spec: ModelSpec?): File? {
        val dir = spec?.let { it.launchDir(it.dir(context)) } ?: return null
        return listOf("dit.gguf", "dit.safetensors").map { File(dir, it) }.firstOrNull { it.isFile }
    }
}
