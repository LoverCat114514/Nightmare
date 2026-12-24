package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * ⭐⭐ TG-023 ([SharedFiles], `docs/ALPHA.md` §2): two MOSS imports each held the same 5 GB encoder, tokenizer and VAE.
 * One copy stays; the other models read it by reference; Delete keeps what another model reads.
 */
class SharedFilesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun root() = tmp.root
    private fun dir(name: String) = File(root(), name).apply { mkdirs() }

    /** 2 MB of [fill] with [last] as the final byte: the same ends but one byte, when asked. */
    private fun part(d: File, name: String, fill: Byte = 7, last: Byte = 7, size: Int = 2_000_000): File =
        File(d, name).apply { writeBytes(ByteArray(size) { if (it == size - 1) last else fill }) }

    private val isDit: (String) -> Boolean = { true }
    private val catalogue: (String) -> Boolean = { it == "moss_image" }

    /** ⭐ The same bytes in two imports and the built-in: the built-in's copy stays, the imports' go. */
    @Test
    fun copiesAreFoundByContentAndTheCatalogueCopyStays() {
        val builtIn = part(dir("moss_image"), "llm.gguf")
        val a = part(dir("moss_a"), "llm.gguf")
        val b = part(dir("moss_b"), "llm.gguf")
        part(dir("moss_c"), "llm.gguf", last = 9)      // the same size and start, another file
        part(dir("moss_a"), "dit.gguf")                // the weights are never shared
        val dups = SharedFiles.scan(SharedFiles.modelDirs(root(), isDit), catalogue)
        assertEquals(setOf(a, b), dups.map { it.copy }.toSet())
        assertTrue(dups.all { it.keep == builtIn })
    }

    /** ⭐ Free space writes references, then deletes; every model resolves its part, from one copy. */
    @Test
    fun applyLeavesOneCopyAndEveryModelReadsIt() {
        val builtIn = part(dir("moss_image"), "llm.gguf")
        part(dir("moss_a"), "llm.gguf")
        part(dir("moss_b"), "llm.gguf")
        val dups = SharedFiles.scan(SharedFiles.modelDirs(root(), isDit), catalogue)
        val freed = SharedFiles.apply(root(), dups)
        assertEquals(4_000_000L, freed)
        for (m in listOf("moss_a", "moss_b")) {
            assertFalse(File(dir(m), "llm.gguf").exists())
            assertEquals(builtIn.absolutePath, SharedFiles.resolve(dir(m), "llm.gguf")?.absolutePath)
        }
        assertTrue("a second scan finds nothing", SharedFiles.scan(SharedFiles.modelDirs(root(), isDit), catalogue).isEmpty())
    }

    /** ⭐ Delete keeps a file another model reads: it moves to that model, and the third one follows it. */
    @Test
    fun deletingTheHolderHandsTheFileOn() {
        val held = part(dir("moss_a"), "llm.gguf")
        SharedFiles.writeRef(dir("moss_b"), "llm.gguf", held)
        SharedFiles.writeRef(dir("moss_c"), "llm.gguf", held)
        val would = SharedFiles.wouldKeep(root(), dir("moss_a"))
        assertEquals(listOf("llm.gguf"), would.map { it.name })
        assertEquals(setOf("moss_b", "moss_c"), would.single().by.toSet())
        val kept = SharedFiles.handOver(root(), dir("moss_a"))
        assertEquals(2_000_000L, kept.single().bytes)
        dir("moss_a").deleteRecursively()
        val moved = File(root(), "moss_b/llm.gguf")
        assertTrue("moved, not copied", moved.isFile)
        assertNull("moss_b holds it now", SharedFiles.refs(dir("moss_b"))["llm.gguf"])
        assertEquals(moved.absolutePath, SharedFiles.resolve(dir("moss_c"), "llm.gguf")?.absolutePath)
        assertTrue("nothing to keep when nobody reads it", SharedFiles.wouldKeep(root(), dir("moss_c")).isEmpty())
    }

    /** ⚠ `_dit_shared` may be the kept copy, never a removed one: the backend reads it directly. */
    @Test
    fun theSharedFolderIsKeptNeverRemoved() {
        val shared = part(dir(CustomModels.DIT_SHARED), "llm.gguf")
        val own = part(dir("klein_import"), "llm.gguf")
        val dups = SharedFiles.scan(SharedFiles.modelDirs(root(), isDit), { false })
        assertEquals(listOf(own), dups.map { it.copy })
        assertEquals(shared, dups.single().keep)
    }

    /** ⭐ The launch folder: every own file and every referenced part, as links, plus `_dit_shared` beside it. */
    @Test
    fun theLaunchFolderLinksEveryPart() {
        val held = part(dir("moss_a"), "llm.gguf")
        val b = dir("moss_b")
        part(b, "dit.gguf")
        SharedFiles.writeRef(b, "llm.gguf", held)
        dir(CustomModels.DIT_SHARED)
        assertEquals("no reference: the folder itself", dir("moss_a"), SharedFiles.launchDir(File(tmp.root, "views"), dir("moss_a")))
        val views = tmp.newFolder("views")
        val view = runCatching { SharedFiles.launchDir(views, b) }.getOrNull()
        // ⚠ A Windows account without the symlink privilege cannot make links; the phone can (app-private storage).
        assumeTrue("no symlinks on this host", view != null)
        assertEquals(2_000_000L, File(view, "llm.gguf").length())
        assertTrue(File(view, "dit.gguf").isFile)
        assertFalse("the reference itself is not linked", File(view, "llm.gguf" + SharedFiles.REF).exists())
        assertTrue(File(views, CustomModels.DIT_SHARED).isDirectory)
        // Again: the links are redone, nothing breaks.
        assertEquals(view, SharedFiles.launchDir(views, b))
    }

    /** ⭐ Size, ends, then the whole file: the last byte decides. */
    @Test
    fun identicalReadsTheWholeFile() {
        val a = part(dir("x"), "a", size = 20_000_000)
        val b = part(dir("y"), "a", size = 20_000_000)
        assertTrue(SharedFiles.identical(a, b))
        val c = File(dir("z"), "a").apply { writeBytes(ByteArray(20_000_000) { if (it == 10_000_000) 1 else 7 }) }
        assertFalse("the ends match, the middle does not", SharedFiles.identical(a, c))
    }

    /** ⭐ A reference whose absolute path went stale (models folder moved) still finds the same model beside the reader. */
    @Test
    fun aMovedModelsFolderStillResolvesTheReference() {
        val old = File(File(root(), "oldmodels"), "moss_image").apply { mkdirs() }
        val held = part(old, "llm.gguf")
        val reader = dir("moss_a")
        SharedFiles.writeRef(reader, "llm.gguf", held)
        held.delete()
        val now = part(dir("moss_image"), "llm.gguf")
        assertEquals(now, SharedFiles.target(reader, "llm.gguf"))
        assertEquals(now, SharedFiles.resolve(reader, "llm.gguf"))
    }

    /**
     * ⭐⭐ Telegram #9487: deleting MOSS-Image SFT took the encoder, tokenizer and VAE from every MOSS import. The imports
     * get references before the hand-over, and the files move to one of them.
     */
    @Test
    fun deletingADonorKeepsThePartsItsImportsReadByName() {
        val donor = dir("moss_image")
        val held = part(donor, "llm.gguf")
        val bytes = held.length()
        val reader = dir("moss_a")
        File(reader, CustomModels.PARTS_FROM_FILE).writeText("moss_image")
        SharedFiles.referDonorParts(root(), donor)
        assertTrue("a reference was written", SharedFiles.refFile(reader, "llm.gguf").isFile)
        assertTrue(SharedFiles.wouldKeep(root(), donor).any { it.name == "llm.gguf" && "moss_a" in it.by })
        val kept = SharedFiles.handOver(root(), donor)
        assertEquals(listOf("llm.gguf"), kept.map { it.name })
        assertEquals(listOf("moss_a"), kept.single().by)
        assertTrue("the file moved to the reader", File(reader, "llm.gguf").length() == bytes)
        assertFalse("its reference is gone", SharedFiles.refFile(reader, "llm.gguf").exists())
    }
}
