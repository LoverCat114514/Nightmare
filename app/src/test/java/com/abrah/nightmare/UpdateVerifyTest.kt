package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ **The digest rule of the update check** (audit P2-6).
 *
 * ⚠⚠⚠ **WHY this file exists.** The update package comes from a THIRD-PARTY
 * MIRROR, and the check that makes installing it safe is the SIGNATURE: the
 * archive must be signed by the same key as the running app. ⚠ The SHA-256
 * is checked on top of that — but ONLY when the release publishes one.
 *
 * ⚠ And "when the release publishes one" is a decision about TEXT, so it can
 * be tested without a phone: this file is a pure-JVM test of that decision.
 * ⚠ It is deliberately NOT a Robolectric test — ⚠ the certificate comparison
 * needs a real [android.content.pm.PackageManager], and a test that needs
 * the native runtime does not run on every machine this project is built on.
 *
 * ⚠⚠ The rule being tested is deliberately CONSERVATIVE: a 64-hex token is
 * only taken as a digest when a word that says what it is (sha256, sha-256,
 * digest, checksum, hash) is near it. ⚠ The reason is the consequence of
 * being wrong in each direction: ⚠ a digest that is missed means the
 * checksum is not checked, and ⚠ a digest that is INVENTED means a
 * perfectly good update is refused — ⚠ and we do not know which of the
 * hashes in a release body is the one that belongs to the APK.
 */
class UpdateVerifyTest {

    /** ⭐ A digest of its own — the letters and digits, 64 of them. */
    private val a = "a".repeat(64)
    private val b = "b".repeat(64)

    private fun release(
        notes: String = "",
        tag: String = "1.6.400",
        name: String = "Nightmare_1.6.400.apk",
    ) = UpdateChecker.Release(
        tag = tag,
        notes = notes,
        pageUrl = "https://example.test/$tag",
        apkUrl = "https://example.test/$name",
        apkName = name,
        apkBytes = 1024L,
    )

    /**
     * ⭐ The ordinary case: a release that publishes its digest.
     */
    @Test
    fun aDigestBesideTheWordIsFound() {
        val found = UpdateChecker.digestsIn("sha256: $a")
        assertEquals(listOf(a), found)
    }

    /** ⭐ The hyphenated spelling is the same word. */
    @Test
    fun theHyphenatedSpellingIsFound() {
        assertEquals(listOf(a), UpdateChecker.digestsIn("sha-256: $a"))
    }

    /** ⭐ The other words a project writes. */
    @Test
    fun theOtherWordsAreFound() {
        assertEquals(listOf(a), UpdateChecker.digestsIn("digest: $a"))
        assertEquals(listOf(a), UpdateChecker.digestsIn("checksum: $a"))
        assertEquals(listOf(a), UpdateChecker.digestsIn("hash: $a"))
    }

    /**
     * ⭐⭐ A label on the line ABOVE — the way a release body is often
     * written — is still near enough.
     */
    @Test
    fun aLabelOnTheLineAboveIsFound() {
        assertEquals(listOf(a), UpdateChecker.digestsIn("sha256:\n$a"))
    }

    /**
     * ⭐⭐⭐ **A hash with nothing to say what it is is NOT a digest.**
     *
     * ⚠⚠ This is the case that matters: a release body is free text and may
     * carry the hash of a commit, of a tag, or of something else entirely.
     * ⚠ Taking such a hash for the APK's digest would REFUSE a perfectly
     * good update — ⚠ and the check would then be a check that says "no"
     * more often than it says "yes".
     */
    @Test
    fun aBareHashIsNotADigest() {
        assertTrue(UpdateChecker.digestsIn("build $a finished").isEmpty())
        assertTrue(UpdateChecker.digestsIn("$a").isEmpty())
    }

    /**
     * ⚠ A hash that is far from any word is not a digest either — ⚠ and
     * "far" means another LINE, because the label and the hash on one line
     * are the normal way a release writes it.
     */
    @Test
    fun aHashFarFromAnyWordIsNotADigest() {
        val filler = (1..20).joinToString("\n") { "lorem ipsum dolor sit amet $it" }
        assertTrue(UpdateChecker.digestsIn("sha256:\n$filler\n$a").isEmpty())
    }

    /**
     * ⚠⚠⚠ **A token that is not 64 hex characters is not a digest** — a
     * truncated one would compare against nothing and refuse the update.
     */
    @Test
    fun aShorterTokenIsNotADigest() {
        assertTrue(UpdateChecker.digestsIn("sha256: ${a.substring(0, 63)}").isEmpty())
        assertTrue(UpdateChecker.digestsIn("sha256: ${a}00").isEmpty())
    }

    /**
     * ⭐⭐ **Several digests in one body are all found** — a release may
     * publish the digests of more than one file, and the download is
     * accepted when it matches ANY of them.
     */
    @Test
    fun severalDigestsAreAllFound() {
        val found = UpdateChecker.digestsIn("sha256 of the apk: $a\nsha256 of the sbom: $b")
        assertEquals(listOf(a, b), found)
    }

    /** ⭐ The same digest twice is one digest. */
    @Test
    fun theSameDigestTwiceIsOneDigest() {
        assertEquals(listOf(a), UpdateChecker.digestsIn("sha256: $a\nsha256: $a"))
    }

    /**
     * ⭐⭐⭐ **The release is searched where a release writes its digest** —
     * in the BODY.
     */
    @Test
    fun theBodyCarriesTheDigest() {
        assertEquals(listOf(a), UpdateChecker.digestsIn(release(notes = "sha256: $a")))
    }

    /**
     * ⚠⚠ A release that publishes NOTHING must not be read as publishing a
     * digest — ⚠ that is the case where the SIGNATURE is the authority, and
     * a made-up digest here would refuse every such update.
     */
    @Test
    fun aReleaseWithoutADigestHasNone() {
        assertTrue(UpdateChecker.digestsIn(release(notes = "fixed a few things")).isEmpty())
    }

    /**
     * ⭐⭐ The digest is found in UPPERCASE too — a release body is written
     * by a person, and `SHA256: AB12...` must not be a different thing from
     * `sha256: ab12...`.
     */
    @Test
    fun anUppercaseDigestIsFoundAndLowercased() {
        val found = UpdateChecker.digestsIn("SHA256: ${a.uppercase()}")
        assertEquals(listOf(a), found)
    }
}
