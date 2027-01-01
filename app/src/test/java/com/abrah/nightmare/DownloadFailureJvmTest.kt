package com.abrah.nightmare

import java.io.IOException
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ downloads-1: which failure a download that gave up is told with, and whether Hugging Face out of reach is named as
 * such ([ModelInstaller.whyFailed], [ModelInstaller.hfUnreachable], [ModelInstaller.toTell], [ModelInstaller.noSource]).
 *
 * ⚠ Pure JVM: the classification is decided by the failure itself, so nothing here needs a device.
 */
class DownloadFailureJvmTest {

    private val hf = URL(Prefs.HF_ORIGIN).host
    private val mirror = URL(Prefs.HF_MIRROR).host

    private fun noAnswer(host: String, arriving: Boolean) =
        ModelInstaller.NoAnswer(host, arriving, "$host did not answer (file). Check the connection, then download again.", IOException("connect timed out"))

    @Test
    fun onlyNoAnswerFromHuggingFaceItselfIsOutOfReach() {
        assertTrue("no answer at all from Hugging Face", ModelInstaller.hfUnreachable(noAnswer(hf, arriving = false)))
        assertFalse("a drop in the middle of a file", ModelInstaller.hfUnreachable(noAnswer(hf, arriving = true)))
        assertFalse("the mirror, not Hugging Face", ModelInstaller.hfUnreachable(noAnswer(mirror, arriving = false)))
        assertFalse("a refusal is an answer", ModelInstaller.hfUnreachable(ModelInstaller.NotOnServer("HTTP 404 for x")))
        assertFalse("a drop without a host", ModelInstaller.hfUnreachable(IOException("the connection closed")))
        // ⚠ Wrapped in another failure, as the engines and the tools report it.
        assertTrue(ModelInstaller.hfUnreachable(IOException("the engine failed", noAnswer(hf, arriving = false))))
    }

    @Test
    fun hugggingFaceOutOfReachIsToldBeforeWhatAnotherAddressDid() {
        val hfFailed = noAnswer(hf, arriving = false)
        val mirrorFailed = IOException("HTTP 503 for https://hf-mirror.com/x")
        assertSame(hfFailed, ModelInstaller.toTell(listOf(mirrorFailed, hfFailed)))
        // ⚠ No address answered: the first asked is the one named.
        val first = noAnswer(mirror, arriving = false)
        assertSame(first, ModelInstaller.toTell(listOf(first, noAnswer(hf, arriving = true))))
        // ⚠ Else the last one.
        assertSame(mirrorFailed, ModelInstaller.toTell(listOf(IOException("first"), mirrorFailed)))
    }

    @Test
    fun noSourceNamesEveryHostAndCarriesTheChosenCause() {
        val hfFailed = noAnswer(hf, arriving = false)
        val mirrorFailed = IOException("HTTP 503 for $mirror/x")
        val e = ModelInstaller.noSource("Engine", listOf(hf to hfFailed, mirror to mirrorFailed))
        assertTrue(e.message!!.startsWith("Engine: no source answered. "))
        assertTrue(e.message!!, e.message!!.contains(hf))
        assertTrue(e.message!!, e.message!!.contains(mirror))
        assertSame(hfFailed, e.cause)
    }

    @Test
    fun clauseDoesNotNameTheHostTwice() {
        assertEquals("hf-mirror.com: HTTP 503", ModelInstaller.clause(mirror, IOException("HTTP 503")))
        assertEquals(
            "HTTP 503 for https://hf-mirror.com/x",
            ModelInstaller.clause(mirror, IOException("HTTP 503 for https://hf-mirror.com/x.")),
        )
    }

    @Test
    fun sizesUnderOneMegabyteAreKB() {
        assertEquals("1 KB", ModelInstaller.sizeText(1_500))
        assertEquals("0 KB", ModelInstaller.sizeText(0))
        assertEquals("5 MB", ModelInstaller.sizeText(5L shl 20))
    }
}
