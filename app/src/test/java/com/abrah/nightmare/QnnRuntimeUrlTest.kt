package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ The NPU runtime's download URL — the path that 404s.
 *
 * ⚠⚠⚠ Reported 2026-12-08 by a Snapdragon 8 Elite Gen 5 owner (SM8850): the app
 * said the runtime "could not be downloaded (37 MB, once)" and the URL printed in
 * the error answered **404** when pasted into a browser.
 *
 * The cause: fix35m rewrote the runtime's base from
 * `.../nightmare-qnn-251/resolve/main/` to `.../nightmare-qnn-251/` while
 * switching to the dual-site fetch. Hugging Face only serves LFS payloads
 * through the **resolve** endpoint — the bare repo path answers 404 for every
 * file. The upstream project kept `/resolve/main/` (upstream 1.6.364's
 * `QnnPack.BASE`), so this was a local regression, not an upstream bug.
 *
 * These assertions are about the URL SHAPE, so they need no network: the whole
 * point of the test is that the segment is present at all.
 */
class QnnRuntimeUrlTest {

    /** The runtime's base, as the app builds it. */
    private fun base(): String = QnnPack.runtimeBaseForTest()

    /**
     * ⭐⭐⭐ The resolve segment is the whole fix: without it every file 404s.
     */
    @Test
    fun theRuntimeBaseCarriesTheResolveSegment() {
        assertTrue(
            "the runtime base lost /resolve/main/, so every file 404s: ${base()}",
            base().contains("/resolve/main/"),
        )
    }

    /** ⭐ And it ends in a slash, so `base + name` is a path and not a sibling. */
    @Test
    fun theRuntimeBaseEndsInASlash() {
        assertTrue("the runtime base does not end in a slash: ${base()}", base().endsWith("/"))
    }

    /** ⭐ A file URL is the base plus the file's name, nothing else. */
    @Test
    fun aFileUrlIsTheBasePlusTheName() {
        val url = base() + "libQnnHtpV85.so"
        assertTrue(url.endsWith("/resolve/main/libQnnHtpV85.so"))
    }

    /**
     * ⚠ The China mirror must carry the SAME path — hf-mirror.com proxies
     * huggingface.co 1:1, so a mirror URL without the segment 404s exactly like
     * the origin did.
     */
    @Test
    fun theMirrorCarriesTheSamePath() {
        val mirror = QnnPack.runtimeMirrorBaseForTest()
        assertTrue("the mirror lost /resolve/main/: $mirror", mirror.contains("/resolve/main/"))
        assertTrue("the mirror does not end in a slash: $mirror", mirror.endsWith("/"))
    }

    /** ⭐ The probe file must exist in the catalogue, or the probe 404s by design. */
    @Test
    fun theProbeFileIsOneOfTheRuntimeFiles() {
        assertTrue(
            "the probe file is not in the catalogue",
            QnnPack.FILES.containsKey(QnnPack.probeFileForTest()),
        )
    }

    /**
     * ⚠ Every file the app downloads must be listed with its size — the
     * downloader refuses a file whose length does not match.
     */
    @Test
    fun everyRuntimeFileHasASize() {
        for ((name, v) in QnnPack.FILES) {
            assertTrue("$name has no size", v.first > 0)
            assertEquals("$name has no sha256", 64, v.second.length)
        }
    }

    /**
     * ⭐ The arches the runtime claims to have must be the ones the catalogue
     * actually lists — a phone that asks for V85Stub and the catalogue has none
     * gets an empty download list and no runtime at all.
     */
    @Test
    fun theRuntimeArchesMatchTheCatalogue() {
        for (arch in QnnPack.RUNTIME_ARCHES) {
            for (suffix in listOf("", "Skel", "Stub")) {
                val name = "libQnnHtpV$arch$suffix.so"
                assertTrue("$name is promised but not in the catalogue", QnnPack.FILES.containsKey(name))
            }
        }
    }

    /** ⭐ The runtime must carry the shared pair every arch needs. */
    @Test
    fun theSharedPairIsListed() {
        for (name in listOf("libQnnHtp.so", "libQnnSystem.so")) {
            assertTrue("$name is missing", QnnPack.FILES.containsKey(name))
        }
    }

    /** ⚠ The label is what the user is shown; it must name the runtime. */
    @Test
    fun theLabelNamesTheRuntime() {
        assertTrue(QnnPack.LABEL.contains("NPU runtime"))
        assertFalse(QnnPack.LABEL.isBlank())
    }
}
