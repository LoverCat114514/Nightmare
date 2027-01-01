package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream

/**
 * ⭐ A 4-bit checkpoint the engine cannot read is refused off its header, before the gigabytes: the two real CivitAI
 * files that pack their weights two to a byte and name no format (MOSS 3528536, Qwen 2.1 3374771).
 *
 * ⚠ A PLAIN-JVM test on purpose: the header reading is pure string work, and Robolectric's NATIVE runtime does not
 * run on Linux/aarch64 (the phone this fork is built on).
 */
class PackedImportRefusalJvmTest {

    /** A real file's header: the gzip holds the safetensors' JSON tensor table. */
    private fun header(name: String): ByteArray {
        val h = GZIPInputStream(javaClass.getResourceAsStream("/headers/$name.json.gz")!!).readBytes()
        return ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(h.size.toLong()).array() + h
    }

    /** ⭐ Two real 4-bit files that name no format: refused off the header. */
    @Test
    fun aPackedFileThatNamesNoFormatIsRefused() {
        for (name in listOf("moss_quantfunc_u8", "qwen21_quantfunc_qweight")) {
            val b = header(name)
            val head = CustomModels.ditHeader { ByteArrayInputStream(b) }
            assertTrue(name, CustomModels.packedUnnamed(head))
        }
    }

    /** ⚠ …and what is read must pass: the real Krea 2 W4A4 (3116427, converted at import). */
    @Test
    fun whatTheImportReadsIsNotTakenForAPackedFile() {
        val krea = CustomModels.ditHeader { ByteArrayInputStream(header("krea2_convrot_w4a4")) }
        assertFalse(CustomModels.packedUnnamed(krea))
        // ⚠ The format it names is the one the import converts, so the header alone must not refuse it.
        assertEquals(null, CustomModels.packedQuantProblem(krea.json, Int8Gguf.converts(krea)))
        assertTrue(Int8Gguf.converts(krea))
    }

    /** ⭐ The patterns are two, and no more. */
    @Test
    fun onlyTwoPatternsAreTakenForAPackedFile() {
        fun head(json: String) = CustomModels.DitHead(json, false, emptySet())
        fun t(dtype: String, shape: String) = """{"dtype":"$dtype","shape":$shape,"data_offsets":[0,0]}"""

        // ⚠ Settings beside it: judged by its format.
        assertFalse(
            "settings beside it: judged by its format",
            CustomModels.packedUnnamed(head("""{"a.weight":${t("U8", "[4,4]")},"a.comfy_quant":${t("U8", "[9]")}}""")),
        )
        // ⚠ mxfp8's scales are U8 too, and not a packed weight.
        assertFalse(
            "mxfp8's scales",
            CustomModels.packedUnnamed(head("""{"a.weight":${t("F8_E4M3", "[4,4]")},"a.weight_scale":${t("U8", "[4,1]")}}""")),
        )
        // ⚠ Not a matrix.
        assertFalse("not a matrix", CustomModels.packedUnnamed(head("""{"a.weight":${t("U8", "[4]")}}""")))
        // ⚠ A float weight is not a packed one.
        assertFalse("a float weight", CustomModels.packedUnnamed(head("""{"a.weight":${t("F16", "[4,4]")}}""")))
    }
}
