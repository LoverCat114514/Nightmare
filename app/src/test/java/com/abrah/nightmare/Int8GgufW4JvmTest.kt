package com.abrah.nightmare

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * ⭐ [Int8Gguf] with a 4-bit ConvRot checkpoint (`convrot_w4a4`, TG-065): it becomes a Q4_0 GGUF, and a 4-bit file
 * the engine cannot read is refused by name.
 *
 * ⚠ A plain JVM test (no Robolectric): the converter is pure Kotlin and the real `org.json` is on the test classpath
 * (the Robolectric native runtime does not run on Linux/aarch64).
 */
class Int8GgufW4JvmTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun rel(a: FloatArray, b: FloatArray): Double {
        var d = 0.0
        var n = 0.0
        for (i in a.indices) { d += (a[i] - b[i]).toDouble() * (a[i] - b[i]); n += b[i].toDouble() * b[i] }
        return if (n == 0.0) 0.0 else sqrt(d / n)
    }

    private fun readQ4(b: ByteArray, n: Int, at: Int): FloatArray {
        val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(n) { i ->
            val o = at + i / 32 * 18
            val byte = b[o + 2 + i % 16].toInt() and 0xFF
            TemplateLora.halfToFloat(bb.getShort(o)) * ((if (i % 32 < 16) byte and 15 else byte ushr 4) - 8)
        }
    }

    /**
     * The format as the Anima and Krea 2 files hold it: [v] rotated per [group], each row rounded to -7..7 times its
     * own scale, the even input in a byte's low half. Returns the bytes, the scales and the floats the file MEANS
     * (codes times scale, rotation undone): what a lossless reader would get.
     */
    private fun pack4(v: FloatArray, rows: Int, cols: Int, group: Int): Triple<ByteArray, FloatArray, FloatArray> {
        val r = v.copyOf()
        for (i in 0 until rows) for (g in 0 until cols step group) Int8Gguf.hadamard(r, i * cols + g, group)
        val scales = FloatArray(rows) { i -> (0 until cols).maxOf { abs(r[i * cols + it]) } / 7f }
        val q = IntArray(rows * cols) { k -> Math.rint((r[k] / scales[k / cols]).toDouble()).toInt().coerceIn(-7, 7) }
        val bytes = ByteArray(rows * cols / 2) { k -> ((q[2 * k] and 15) or ((q[2 * k + 1] and 15) shl 4)).toByte() }
        val means = FloatArray(rows * cols) { k -> q[k] * scales[k / cols] }
        for (i in 0 until rows) for (g in 0 until cols step group) Int8Gguf.hadamard(means, i * cols + g, group)
        return Triple(bytes, scales, means)
    }

    private class T(val name: String, val dtype: String, val shape: List<Long>, val data: ByteArray)

    private fun safetensors(tensors: List<T>, meta: JSONObject? = null): File {
        val header = JSONObject()
        meta?.let { header.put("__metadata__", it) }
        var off = 0L
        for (t in tensors) {
            header.put(
                t.name,
                JSONObject().put("dtype", t.dtype).put("shape", JSONArray(t.shape))
                    .put("data_offsets", JSONArray(listOf(off, off + t.data.size))),
            )
            off += t.data.size
        }
        val h = header.toString().toByteArray()
        return tmp.newFile().also { f ->
            f.outputStream().use { out ->
                out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(h.size.toLong()).array())
                out.write(h)
                for (t in tensors) out.write(t.data)
            }
        }
    }

    private fun f32(v: FloatArray) = ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN).also { b -> v.forEach { b.putFloat(it) } }.array()
    private fun bf16(v: FloatArray) = ByteBuffer.allocate(v.size * 2).order(ByteOrder.LITTLE_ENDIAN).also { b -> v.forEach { b.putShort((it.toRawBits() ushr 16).toShort()) } }.array()

    private fun convert(src: File): File {
        val dst = File(tmp.root, "dit.gguf")
        Int8Gguf.convertStream({ src.inputStream() }, dst, Family.KREA2, { _, _, _ -> }, { false })
        return dst
    }

    /** The GGUF's tensors: name to (type, data offset in the file); the writer's kv are strings and u32s only. */
    private fun table(f: File): Map<String, Pair<String, Int>> {
        val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        fun str(): String = ByteArray(b.long.toInt()).also { b.get(it) }.toString(Charsets.UTF_8)
        b.position(8)
        val n = b.long.toInt()
        val kv = b.long.toInt()
        repeat(kv) { str(); if (b.int == 8) str() else b.int }
        val names = mutableListOf<Triple<String, Int, Long>>()
        repeat(n) {
            val name = str()
            repeat(b.int) { b.long }
            names += Triple(name, b.int, b.long)
        }
        val data = (b.position() + 31) / 32 * 32
        val types = mapOf(0 to "F32", 1 to "F16", 2 to "Q4_0", 8 to "Q8_0", 30 to "BF16")
        return names.associate { (name, type, off) -> name to (types.getValue(type) to (data + off).toInt()) }
    }

    private val rows = 8
    private val cols = 256
    private val w = FloatArray(rows * cols) { k -> (((k * 7919) % 2003) / 2003f - 0.5f) * 0.1f + if (k % 97 == 0) 0.4f else 0f }

    private val w4 = """{"format":"convrot_w4a4","convrot_groupsize":256}""".toByteArray()

    /** ⭐ The Q4_0 writer is ggml's: values that are whole steps of a block whose extreme is -8 steps come back exactly. */
    @Test fun q4_0HoldsItsOwnGridExactly() {
        val d = 0.03125f
        val x = FloatArray(64) { i -> ((i * 5) % 16 - 8) * d * if (i < 32) 1f else -2f }
        val got = readQ4(SafetensorsGguf.q4_0(x), 64, 0)
        for (i in x.indices) assertEquals("value $i", x[i], got[i], 0f)
    }

    /** ⭐ CloverTech's Anima layout: `comfy_quant` tensors after the weights, no `"convrot": true`, half-wide I8. */
    @Test fun aPackedFourBitWeightBecomesQ4_0() {
        val (bytes, scales, means) = pack4(w, rows, cols, 256)
        val src = safetensors(
            listOf(
                T("blocks.0.attn.wq.weight", "I8", listOf(rows.toLong(), cols / 2L), bytes),
                T("blocks.0.attn.wq.weight_scale", "F32", listOf(rows.toLong()), f32(scales)),
                T("blocks.0.norm.weight", "BF16", listOf(cols.toLong()), bf16(FloatArray(cols) { 1f })),
                T("blocks.0.attn.wq.comfy_quant", "U8", listOf(w4.size.toLong()), w4),
            ),
        )
        val dst = convert(src)
        assertTrue(GgufHeader.isComplete(dst))
        val tab = table(dst)
        assertEquals(setOf("blocks.0.attn.wq.weight", "blocks.0.norm.weight"), tab.keys)
        assertEquals("Q4_0", tab.getValue("blocks.0.attn.wq.weight").first)
        // ⭐ The size the list shows is the file's: 18 bytes for 32 weights, the full width.
        assertEquals(0L, (dst.length() - tab.getValue("blocks.0.attn.wq.weight").second - rows * cols / 32 * 18 - cols * 2) % 32)
        val got = readQ4(dst.readBytes(), rows * cols, tab.getValue("blocks.0.attn.wq.weight").second)
        // ⭐ The Q4_0 of what the file means: unpacked, unrotated and scaled before the one rounding.
        val want = readQ4(SafetensorsGguf.q4_0(means), rows * cols, 0)
        assertTrue("against the Q4_0 of the file's floats ${rel(got, want)}", rel(got, want) < 0.03)
        assertTrue((got.indices).count { abs(got[it] - want[it]) > 1e-6f } < rows * cols / 50)
        // ⚠ These weights are Q4_0's worst case (flat, one outlier in every third block).
        assertTrue("second rounding ${rel(got, means)}", rel(got, means) < 0.2)
        assertTrue("both roundings ${rel(got, w)}", rel(got, w) < 0.3)
    }

    /**
     * ⭐ The values themselves, with no second rounding to hide behind: 48 inputs are not rows of 32, so the weight is
     * written F32, and every one must be the file's own number (group 16, settings in the header as Krea 2's int4 has
     * them, `quant_group_size` and all).
     */
    @Test fun aPackedWeightOffTheGridIsExactInF32() {
        val r = 4
        val c = 48
        val v = FloatArray(r * c) { k -> (((k * 131) % 97) / 97f - 0.5f) * 0.2f }
        val (bytes, scales, means) = pack4(v, r, c, 16)
        val meta = JSONObject().put(
            "_quantization_metadata",
            """{"format_version": "1.0", "layers": {"blocks.0.attn.wq": {"format": "convrot_w4a4", "convrot_groupsize": 16, "quant_group_size": 64}}}""",
        )
        val src = safetensors(
            listOf(
                T("blocks.0.attn.wq.weight_scale", "F32", listOf(r.toLong()), f32(scales)),
                T("blocks.0.attn.wq.weight", "I8", listOf(r.toLong(), c / 2L), bytes),
            ),
            meta,
        )
        val dst = convert(src)
        val tab = table(dst)
        assertEquals("F32", tab.getValue("blocks.0.attn.wq.weight").first)
        val bb = ByteBuffer.wrap(dst.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val at = tab.getValue("blocks.0.attn.wq.weight").second
        for (k in 0 until r * c) assertEquals("weight $k", means[k], bb.getFloat(at + k * 4), 1e-6f)
        assertTrue("4-bit rounding ${rel(means, v)}", rel(means, v) < 0.2)
    }

    /** ⚠ A group that does not fit the UNPACKED width, or a 4-bit format the import has not seen, is refused by name. */
    @Test fun aPackedWeightItCannotReadIsRefused() {
        val (bytes, scales, _) = pack4(w, rows, cols, 256)
        fun file(settings: String) = safetensors(
            listOf(
                T("blocks.0.attn.wq.weight", "I8", listOf(rows.toLong(), cols / 2L), bytes),
                T("blocks.0.attn.wq.weight_scale", "F32", listOf(rows.toLong()), f32(scales)),
                T("blocks.0.attn.wq.comfy_quant", "U8", listOf(settings.length.toLong()), settings.toByteArray()),
            ),
        )
        for ((settings, says) in listOf(
            """{"format":"convrot_w4a4","convrot_groupsize":1024}""" to "ConvRot group",
            """{"format":"convrot_w4a4"}""" to "ConvRot group",
            """{"format":"asym_w4a8_int8","convrot_groupsize":256}""" to "asym_w4a8_int8",
        )) try {
            convert(file(settings))
            fail("converted $settings")
        } catch (e: IOException) {
            assertTrue(e.message!!, e.message!!.contains(says))
        }
    }

    /** ⭐ The GGUF says it is a 4-bit file: `general.file_type` 2, not the int8 file's 7. */
    @Test fun theFileSaysItIsFourBit() {
        val (bytes, scales, _) = pack4(w, rows, cols, 256)
        val src = safetensors(
            listOf(
                T("blocks.0.attn.wq.weight", "I8", listOf(rows.toLong(), cols / 2L), bytes),
                T("blocks.0.attn.wq.weight_scale", "F32", listOf(rows.toLong()), f32(scales)),
                T("blocks.0.attn.wq.comfy_quant", "U8", listOf(w4.size.toLong()), w4),
            ),
        )
        val dst = convert(src)
        val b = ByteBuffer.wrap(dst.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        fun str(): String = ByteArray(b.long.toInt()).also { b.get(it) }.toString(Charsets.UTF_8)
        b.position(8)
        val n = b.long.toInt()
        val kv = b.long.toInt()
        val seen = mutableMapOf<String, Int>()
        repeat(kv) {
            val k = str()
            val t = b.int
            seen[k] = if (t == 8) { str(); 0 } else b.int
        }
        assertEquals(2, seen["general.file_type"])
        assertEquals(2, seen["general.quantization_version"])
    }

    /** ⚠ A 4-bit format the engine cannot read is refused by name, before the file is copied. */
    @Test fun anUnreadable4BitFormatIsRefused() {
        assertTrue(CustomModels.packedQuantProblem("""{"format":"asym_w4a8_int8"}""")!!.contains("asym_w4a8_int8"))
        assertTrue(CustomModels.packedQuantProblem("""{"format":"nvfp4"}""")!!.contains("nvfp4"))
        // ⚠ By prefix too: `int4_tensorwise_mixed` is not in the list, and the next one will not be either.
        assertTrue(CustomModels.packedQuantProblem("""{"format":"int4_tensorwise_mixed"}""")!!.contains("int4_tensorwise_mixed"))
        // …but the one the import DOES convert is not refused.
        assertEquals(null, CustomModels.packedQuantProblem("""{"format":"convrot_w4a4"}""", int8Safetensors = true))
        assertTrue(CustomModels.packedQuantProblem("""{"format":"convrot_w4a4"}""")!!.contains("convrot_w4a4"))
        // A plain int8 file is not a packed one.
        assertEquals(null, CustomModels.packedQuantProblem("""{"format":"int8_rowwise"}"""))
    }

    /** ⚠ A 4-bit file that names no format anywhere is refused before its download: two patterns, no more. */
    @Test fun aPackedFileThatNamesNoFormatIsRefused() {
        val unnamed = CustomModels.DitHead(
            """{"blocks.0.attn.wq.weight":{"dtype":"U8","shape":[256,256],"data_offsets":[0,65536]}}""",
            false,
            emptySet(),
        )
        assertTrue(CustomModels.packedUnnamed(unnamed))
        // ⚠ The same shape WITH a comfy_quant beside it is a file the converter reads, not a refusal.
        val named = CustomModels.DitHead(
            """{"blocks.0.attn.wq.weight":{"dtype":"U8","shape":[256,256],"data_offsets":[0,65536]},"blocks.0.attn.wq.comfy_quant":{"dtype":"U8","shape":[60],"data_offsets":[65536,65596]}}""",
            false,
            emptySet(),
        )
        assertFalse(CustomModels.packedUnnamed(named))
        // ⚠ A one-dimensional U8 tensor is not a packed weight.
        val flat = CustomModels.DitHead(
            """{"blocks.0.norm.weight":{"dtype":"U8","shape":[256],"data_offsets":[0,256]}}""",
            false,
            emptySet(),
        )
        assertFalse(CustomModels.packedUnnamed(flat))
        // ⚠ A `.qweight` with no `.weight` at all is the second pattern.
        val qweight = CustomModels.DitHead(
            """{"blocks.0.attn.wq.qweight":{"dtype":"U8","shape":[256,256],"data_offsets":[0,65536]}}""",
            false,
            emptySet(),
        )
        assertTrue(CustomModels.packedUnnamed(qweight))
    }

    /** ⭐ A format named only in a `comfy_quant` tensor is read from the file, not from the header. */
    @Test fun aFormatNamedOnlyInASettingsTensorIsRefused() {
        val (bytes, scales, _) = pack4(w, rows, cols, 256)
        val settings = """{"format":"asym_w4a8_int8","convrot_groupsize":256}""".toByteArray()
        val src = safetensors(
            listOf(
                T("blocks.0.attn.wq.weight", "I8", listOf(rows.toLong(), cols / 2L), bytes),
                T("blocks.0.attn.wq.weight_scale", "F32", listOf(rows.toLong()), f32(scales)),
                T("blocks.0.attn.wq.comfy_quant", "U8", listOf(settings.size.toLong()), settings),
            ),
        )
        val head = CustomModels.ditHeader { src.inputStream() }
        assertTrue(CustomModels.packedQuantProblem(head.json) == null)
        val problem = CustomModels.packedTensorProblem(head) { src.inputStream() }
        assertTrue("problem: $problem", problem != null && problem.contains("asym_w4a8_int8"))
    }
}
