package com.abrah.nightmare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ **Where the self-update package lands** (the user, 2026-12-09:
 * *"目前更新下载的apk安装包不知道定向到哪里去了，可能会导致内存占用，将更新时下载
 * 安装包的下载路径定向到 /storage/emulated/0/Download/"*).
 *
 * ⚠ The old place was `cacheDir/updates` — a folder nobody could find, that
 * the system could wipe at any moment, and that kept a finished 30 MB APK
 * after the install. Two things had to be true at once, and only the second
 * one is obvious:
 *  1. the package must END UP in the phone's `Download/` folder, and
 *  2. the NAME it gets there must be safe — the name comes from the RELEASE,
 *     so a release that called its asset `../../etc/passwd` must not be able
 *     to write outside the folder.
 *
 * ⚠ The name is also what decides whether MediaStore renames the entry to
 * "… (1).apk", so it has to be stable across updates.
 */
class UpdateApkPathTest {

    private fun release(
        tag: String = "1.6.400",
        name: String = "Nightmare_1.6.400.apk",
    ) = UpdateChecker.Release(
        tag = tag,
        notes = "",
        pageUrl = "https://example.test/$tag",
        apkUrl = "https://example.test/$name",
        apkName = name,
        apkBytes = 1024L,
    )

    /**
     * ⭐ The plain case: the release's own asset name, untouched.
     */
    @Test
    fun theReleaseNameIsKept() {
        assertEquals("Nightmare_1.6.400.apk", UpdateChecker.apkName(release()))
    }

    /**
     * ⚠⚠⚠ **A name must never climb out of the folder.** The name comes from
     * a GitHub release — from the network — so `../../` must not survive.
     */
    @Test
    fun aNameCannotClimbOutOfTheFolder() {
        val name = UpdateChecker.apkName(release(name = "../../etc/passwd"))
        assertTrue("the name still climbs: $name", !name.contains("/"))
        assertTrue("the name still climbs: $name", !name.contains(".."))
    }

    /** ⚠ A slash is not a path separator here — it is just a character. */
    @Test
    fun aSlashBecomesAnUnderscore() {
        val name = UpdateChecker.apkName(release(name = "sub/dir/Nightmare.apk"))
        assertTrue("the name still has a slash: $name", !name.contains("/"))
    }

    /** ⚠ A name without the `.apk` ending gets one — the installer wants it. */
    @Test
    fun theApkEndingIsForced() {
        assertEquals("Nightmare_1.6.400.apk", UpdateChecker.apkName(release(name = "Nightmare_1.6.400")))
    }

    /** ⚠ An empty name falls back to the tag — never to a blank file name. */
    @Test
    fun anEmptyNameFallsBackToTheTag() {
        assertEquals("Nightmare_1.6.400.apk", UpdateChecker.apkName(release(name = "")))
    }

    /**
     * ⚠⚠ A name made only of characters that get replaced must not collapse
     * into something blank — a blank file name is not a file.
     */
    @Test
    fun aNameOfOnlyOddCharactersStillProducesAName() {
        val name = UpdateChecker.apkName(release(name = "///"))
        assertTrue("the name is blank: '$name'", name.isNotBlank())
        assertTrue("the name has no apk ending: $name", name.endsWith(".apk"))
    }

    /**
     * ⭐⭐ **The name is stable**, so the NEXT update replaces the file
     * instead of piling up "… (1).apk", "… (2).apk" in the user's folder.
     */
    @Test
    fun theNameIsStableForTheSameRelease() {
        val a = UpdateChecker.apkName(release())
        val b = UpdateChecker.apkName(release())
        assertEquals(a, b)
    }
}
