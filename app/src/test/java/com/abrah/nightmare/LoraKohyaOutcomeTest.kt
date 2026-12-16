package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ⭐⭐⭐ **The rename's OUTCOME, and the undo that makes it reversible** (audit P2-2, P2-3).
 *
 * ⚠⚠⚠ **WHY this file exists.** The old `LoraKohya.ensure` returned an `Int`, and `0` meant BOTH "this file is
 * not kohya-named" and "the rename FAILED". ⇒ The caller could not tell the user anything, and the LoRA simply
 * did not work — the silence this audit called out as the worst symptom.
 * ⇒ Now the three cases are three types ([LoraKohya.Outcome]) and `Failed` carries the reason.
 *
 * ⚠⚠ And the rename is REVERSIBLE: the file's own `__metadata__` records the names it had before
 * ([LoraKohya.META_MAP]) and the model it was renamed for ([LoraKohya.META_FOR]), so a LoRA renamed for model A
 * and then used with model B is put BACK and renamed for B — instead of binding nothing, silently.
 *
 * ⚠ These are plain-JVM tests of the parts that touch no `org.json`: the GGUF header is read by
 * [GgufHeader.parse], which builds its table as TEXT, and the safetensors header needs the real `org.json`
 * (the unit-test classpath only has the Android stub, which throws) — so the file-rewriting half stays in
 * [LoraKohyaTest] under Robolectric, and the OUTCOME half is checked here on every machine.
 */
class LoraKohyaOutcomeTest {

    /** ⭐ A `.gguf` DiT with [tensors] named tensors — enough for [LoraKohya.modulesOf] to read. */
    private fun writeGguf(f: File, tensors: List<String>) {
        val out = java.io.ByteArrayOutputStream()
        fun u8(v: Int) = out.write(v)
        fun u32(v: Int) { out.write(v and 0xFF); out.write((v ushr 8) and 0xFF); out.write((v ushr 16) and 0xFF); out.write((v ushr 24) and 0xFF) }
        fun u64(v: Long) { u32((v and 0xFFFFFFFFL).toInt()); u32((v ushr 32).toInt()) }
        fun str(s: String) { val b = s.toByteArray(); u64(b.size.toLong()); out.write(b) }

        out.write(GgufHeader.MAGIC)
        u32(3)          // version
        u64(tensors.size.toLong())
        u64(0L)         // no kv pairs
        for (t in tensors) {
            str(t)
            u32(1)      // one dimension
            u64(4L)     // 4 elements
            u32(0)      // F32
            u64(0L)     // offset
        }
        f.writeBytes(out.toByteArray())
    }

    /** ⭐ A `.safetensors` LoRA with kohya's names — the file [LoraKohya.ensure] is asked about. */
    private fun writeLora(f: File, names: List<String>) {
        val h = org.json.JSONObject()
        h.put("__metadata__", org.json.JSONObject().put("ss_network_dim", "4"))
        names.forEachIndexed { i, n ->
            h.put(n, org.json.JSONObject().put("dtype", "F32").put("shape", org.json.JSONArray().put(1))
                .put("data_offsets", org.json.JSONArray().put(i * 4L).put(i * 4L + 4)))
        }
        val json = h.toString().toByteArray()
        f.outputStream().use { o ->
            o.write(java.nio.ByteBuffer.allocate(8).order(java.nio.ByteOrder.LITTLE_ENDIAN).putLong(json.size.toLong()).array())
            o.write(json)
            o.write(ByteArray(names.size * 4))
        }
    }

    /** ⭐ A temporary DIRECTORY, for a test that needs a tree of files. */
    private fun tempDir(): File =
        File.createTempFile("nm-lora", "").let {
            it.delete()
            File(it.parentFile, "nm-lora${System.nanoTime()}").apply { mkdirs() }
        }

    /**
     * ⭐⭐ The GGUF header is read through a window that GROWS (audit P2-1). A header bigger than the first
     * window used to fail SILENTLY: the old code swallowed the parse error and returned an empty module set,
     * which the caller read as "there is nothing to rename" — the LoRA did nothing and said nothing.
     * ⇒ Now the window doubles until the table fits, and the modules come back.
     */
    @Test
    fun aGgufHeaderBiggerThanTheFirstWindowIsStillRead() {
        val dit = File.createTempFile("dit", ".gguf")
        // ⚠ The first window is 1 MB, so the table has to be BIGGER than that to be worth reading twice.
        // ⚠ 90 000 tensors of ~50 bytes each is ~4.5 MB of table.
        val many = (0 until 90_000).map { "layers.$it.weight" }
        writeGguf(dit, many)
        try {
            assertTrue("the file is bigger than the first window: ${dit.length()}", dit.length() > (1L shl 20))
            val modules = LoraKohya.modulesOf(dit)
            assertTrue("the table was read: ${modules.size}", modules.isNotEmpty())
            assertTrue("layers.0 in ${modules.size} modules", "layers.0" in modules)
            assertTrue("layers.89999 in ${modules.size} modules", "layers.89999" in modules)
        } finally {
            dit.delete()
        }
    }

    /**
     * ⭐⭐⭐ A file that is NOT a GGUF is REFUSED, with a reason — not swallowed into an empty set.
     * ⚠ This is the P2-2 half: the failure has to be sayable, or the LoRA fails silently again.
     */
    @Test
    fun aFileThatIsNotAModelIsRefusedWithAReason() {
        val dit = File.createTempFile("dit", ".gguf")
        dit.writeBytes("this is not a GGUF at all, not even close".toByteArray())
        try {
            val e = runCatching { LoraKohya.modulesOf(dit) }.exceptionOrNull()
            assertTrue("it threw", e is java.io.IOException)
            assertTrue("it says why: ${e?.message}", !e?.message.isNullOrBlank())
        } finally {
            dit.delete()
        }
    }

    /**
     * ⭐⭐⭐ **The three outcomes are three things** (audit P2-2) — and the one that matters most is `Failed`:
     * a LoRA with no model to rename against is a LoRA that will NOT work, and the caller has to be able to
     * say so.
     */
    @Test
    fun theThreeOutcomesAreThreeThings() {
        val lora = File.createTempFile("lora", ".safetensors")
        writeLora(lora, listOf("lora_unet_layers_0_proj_q.lora_down.weight"))
        try {
            // ⚠ No model weights to rename against ⇒ FAILED, with a reason (not "nothing to do").
            val noModel = LoraKohya.ensure(lora, null)
            assertTrue("was: $noModel", noModel is LoraKohya.Outcome.Failed)
            assertTrue("it says why", (noModel as LoraKohya.Outcome.Failed).why.isNotBlank())
        } finally {
            lora.delete()
        }
    }

    /**
     * ⭐⭐⭐ **A LoRA that is not kohya-named needs nothing** — and that is `NotNeeded`, a DIFFERENT thing from
     * `Failed`. ⚠ The whole point of the sealed result: the two used to be the same `0`.
     */
    @Test
    fun aLoRaThatIsNotKohyaNamedNeedsNothing() {
        val lora = File.createTempFile("lora", ".safetensors")
        writeLora(lora, listOf("diffusion_model.layers.0.proj.q.lora_down.weight"))
        try {
            assertEquals(LoraKohya.Outcome.NotNeeded, LoraKohya.ensure(lora, null))
        } finally {
            lora.delete()
        }
    }

    /**
     * ⭐⭐⭐ **A file that is not a safetensors at all is not a LoRA** — `NotNeeded`, not a failure: there is
     * nothing to rename and nothing to complain about.
     */
    @Test
    fun aFileThatIsNotALoRaNeedsNothing() {
        val other = File.createTempFile("lora", ".png")
        other.writeBytes(byteArrayOf(1, 2, 3))
        try {
            assertEquals(LoraKohya.Outcome.NotNeeded, LoraKohya.ensure(other, null))
        } finally {
            other.delete()
        }
    }

    /**
     * ⭐⭐⭐ **The rename is REVERSIBLE, and that is what makes P2-3's second case work** (audit P2-3).
     *
     * ⚠⚠⚠ The old behaviour: a LoRA renamed in place for model A was, for model B, ALREADY renamed — so
     * `ensure` found no `lora_unet_*` key, said "nothing to do", and the engine bound NOTHING. Silently.
     * ⇒ Now the file's own `__metadata__` records the names it had and the model it was renamed for, so the
     * second use puts A's kohya names BACK and renames B's key for B.
     *
     * ⚠⚠ **WHY the file ends up with ONE model's names and not both.** The engine binds the names of the model
     * that is RUNNING, so a file carrying two models' names would bind one of them and skip the other — the
     * same silent nothing. ⇒ The file is renamed for the model in hand; the other model's key goes back to
     * kohya's form, ready to be renamed again the next time that model runs.
     */
    @Test
    fun aLoRaRenamedForOneModelIsRenamedForTheOther() {
        val dir = tempDir()
        try {
            // Two models, each with its own module names.
            val modelA = File(dir, "modelA/dit.safetensors").apply { parentFile.mkdirs() }
            writeLora(modelA, listOf("layers.0.proj.q.weight"))
            val modelB = File(dir, "modelB/dit.safetensors").apply { parentFile.mkdirs() }
            writeLora(modelB, listOf("layers.7.mlp.fc1.weight"))

            val lora = File(dir, "my.safetensors")
            writeLora(lora, listOf("lora_unet_layers_0_proj_q.lora_down.weight", "lora_unet_layers_7_mlp_fc1.lora_down.weight"))

            // ⚠ For model A: the first key matches, the second does not.
            val first = LoraKohya.ensure(lora, modelA)
            assertTrue("was: $first", first is LoraKohya.Outcome.Renamed)
            assertEquals(1, (first as LoraKohya.Outcome.Renamed).count)
            assertEquals("modelA", first.model)

            var names = headerKeys(lora)
            assertTrue("A's name is there: $names", "diffusion_model.layers.0.proj.q.lora_down.weight" in names)
            assertTrue("B's key is still kohya's: $names", "lora_unet_layers_7_mlp_fc1.lora_down.weight" in names)

            // ⚠ For model B: the file is ALREADY renamed, and the old code stopped here with silence.
            val second = LoraKohya.ensure(lora, modelB)
            assertTrue("was: $second", second is LoraKohya.Outcome.Renamed)
            assertEquals(1, (second as LoraKohya.Outcome.Renamed).count)
            assertEquals("modelB", second.model)

            // ⚠ B's key is renamed for B, and A's key is back to kohya's form — ready for A again.
            names = headerKeys(lora)
            assertTrue("B's name is there: $names", "diffusion_model.layers.7.mlp.fc1.lora_down.weight" in names)
            assertTrue("A's key is back to kohya's: $names", "lora_unet_layers_0_proj_q.lora_down.weight" in names)
            assertTrue("only ONE model's names are carried: $names", names.none { it.startsWith("diffusion_model.layers.0.") })

            // ⚠⭐ And it goes back to A again — the undo is not one-way.
            val third = LoraKohya.ensure(lora, modelA)
            assertTrue("was: $third", third is LoraKohya.Outcome.Renamed)
            assertEquals("modelA", (third as LoraKohya.Outcome.Renamed).model)
            names = headerKeys(lora)
            assertTrue("A's name is back: $names", "diffusion_model.layers.0.proj.q.lora_down.weight" in names)
            assertTrue("B's key is kohya's again: $names", "lora_unet_layers_7_mlp_fc1.lora_down.weight" in names)
        } finally {
            dir.deleteRecursively()
        }
    }

    /**
     * ⭐⭐⭐ **The record of what the file was** — the thing that makes the undo possible at all (audit P2-3).
     */
    @Test
    fun theFileRemembersWhatItWasAndWhichModelItWasRenamedFor() {
        val dir = tempDir()
        try {
            val model = File(dir, "moss/dit.safetensors").apply { parentFile.mkdirs() }
            writeLora(model, listOf("layers.0.proj.q.weight"))
            val lora = File(dir, "my.safetensors")
            writeLora(lora, listOf("lora_unet_layers_0_proj_q.lora_down.weight"))

            assertTrue(LoraKohya.ensure(lora, model) is LoraKohya.Outcome.Renamed)

            val meta = headerMeta(lora)
            assertEquals("moss", meta.optString("nightmare.kohya_renamed_for"))
            val map = org.json.JSONObject(meta.optString("nightmare.kohya_renames"))
            assertEquals("diffusion_model.layers.0.proj.q.lora_down.weight", map.optString("lora_unet_layers_0_proj_q.lora_down.weight"))
            // ⚠ And the kohya file's own metadata is KEPT — a converter's fields must survive.
            assertEquals("4", meta.optString("ss_network_dim"))
        } finally {
            dir.deleteRecursively()
        }
    }

    /** ⭐ The tensor names in a safetensors file. */
    private fun headerKeys(f: File): Set<String> {
        val all = f.readBytes()
        val len = java.nio.ByteBuffer.wrap(all, 0, 8).order(java.nio.ByteOrder.LITTLE_ENDIAN).long.toInt()
        return org.json.JSONObject(String(all, 8, len)).keys().asSequence().toSet()
    }

    /** ⭐ The `__metadata__` of a safetensors file. */
    private fun headerMeta(f: File): org.json.JSONObject {
        val all = f.readBytes()
        val len = java.nio.ByteBuffer.wrap(all, 0, 8).order(java.nio.ByteOrder.LITTLE_ENDIAN).long.toInt()
        return org.json.JSONObject(String(all, 8, len)).getJSONObject("__metadata__")
    }
}
