package com.abrah.nightmare

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * ⭐⭐⭐ **Updating the app itself** (the user, 2026-12-09:
 * *"增添新功能：检查更新 1.检查更新按钮放置在设置中外观里的github项目下面。2.每次打开软件自动检测一次
 * 是否有新版本，有的话提醒，没有的话就不提醒，国内可走github的镜像下载。3.有新版本弹出卡片提示的时候
 * 并非强制更新，有跳过和更新两个选择，要在弹出的卡片里写出新版本更新了什么"*).
 *
 * Three pieces, all deliberately small:
 *  * [latest] reads GitHub's `releases/latest` JSON — the tag, the release notes (what the popup card
 *    shows) and the APK asset. Every URL goes through the same mirror list the VLM engine uses, so a
 *    phone that cannot reach github.com still gets an answer.
 *  * [download] fetches the APK through [UpscalerCatalog.download] (one code path, one progress
 *    callback) and **checks the length**: a mirror that answers with an HTML error page of the right
 *    name must never be handed to the package installer. ⚠⚠ And then it **checks the SIGNATURE**
 *    ([verify]): the APK comes from a THIRD-PARTY MIRROR, so a length proves only that the mirror
 *    served *something* of that size. The signing certificate proves the package came from the same
 *    key as this app — that is the check that makes installing it safe.
 *  * [install] hands it to the system installer through the app's own [FileProvider].
 *
 * ⚠⚠ Nothing here is forced: the popup has "skip" and "update", and the whole thing is a no-op when
 * the network is down ([latest] returns null), so a launch is never blocked by a server.
 * ⚠ Everything is BLOCKING — call it on [kotlinx.coroutines.Dispatchers.IO].
 */
object UpdateChecker {

    /** ⭐ This fork's releases. The upstream project is linked from the Settings card instead. */
    const val REPO = "LoverCat114514/Nightmare"

    private const val API = "https://api.github.com/repos/$REPO/releases/latest"
    private const val PAGE = "https://github.com/$REPO/releases/latest"
    private const val USER_AGENT = "Nightmare"

    /**
     * ⭐⭐ The mirror convention shared with [reverse.VlmInstaller]: the FULL url after the prefix, so
     * an empty prefix is the origin itself and the others are the public gh-proxy mirrors that make
     * GitHub reachable from a mainland connection.
     */
    private val MIRROR_PREFIXES = listOf(
        "",
        "https://ghfast.top/",
        "https://ghproxy.net/",
        "https://gh-proxy.com/",
    )

    /**
     * ⭐⭐ **The direct host is asked ONE question first, and it gets a SHORT
     * window to answer it:** "can this phone reach github.com at all?"
     *
     * ⚠⚠⚠ The mirror list is walked in order and its FIRST entry is the origin
     * itself, with an 8 s connect timeout. On a phone that cannot reach
     * github.com — a mainland connection, most of the time — that is 8 s of
     * nothing before the FIRST mirror is even tried, and with four entries
     * the update card appeared up to ~90 s later. A slow button reads as a
     * broken one.
     *
     * ⚠ So the probe answers it in [PROBE_MS] and a "no" goes straight to the
     * mirrors, rather than paying the long timeout again on a host we already
     * know is unreachable.
     */
    private const val PROBE_MS = 3_000

    /** ⚠ The usual timeouts for a mirror: 8 s to connect, 15 s to read. */
    private const val CONNECT_MS = 8_000
    private const val READ_MS = 15_000

    /**
     * ⭐⭐ How long the WHOLE check may last (audit P3-8): twenty seconds.
     *
     * ⚠⚠ The mirror list was walked one mirror at a time, each with an 8 s connect and a 15 s read
     * window, so a phone that could reach NEITHER github.com nor any mirror waited up to ~90 s before
     * the card appeared (or did not). The user had already pressed the button: twenty seconds is long
     * enough for a working mirror on a slow line and short enough that a dead one does not feel hung.
     */
    private const val LATEST_BUDGET_MS = 20_000L

    /**
     * ⭐ One published release.
     * @param notes what the popup card prints — the release body, verbatim.
     * @param apkUrl null when the release has no `.apk` asset (then the card offers the browser).
     * @param apkBytes 0 when the size is unknown; a download is refused rather than trusted.
     */
    data class Release(
        val tag: String,
        val notes: String,
        val pageUrl: String,
        val apkUrl: String?,
        val apkName: String,
        val apkBytes: Long,
    )

    /** ⭐ The version this build reports — the same string Settings shows. */
    fun current(): String = BuildConfig.VERSION_NAME

    private const val TAG = "UpdateChecker"

    /** ⚠ The package's MIME type — what the installer expects. */
    private const val APK_MIME = "application/vnd.android.package-archive"

    /** ⚠ Where the published entry is remembered, so the next update can remove it. */
    private const val PREFS = "nightmare.update"
    private const val KEY_PUBLISHED = "published_apk"
    /** ⚠ The NAME of the published entry — its way back when the URI goes dead (audit P3-7). */
    private const val KEY_PUBLISHED_NAME = "published_apk_name"

    /**
     * ⭐ `1.6.398` is newer than `1.6.397`; a `v` prefix or a `-beta` suffix compares on its numbers.
     * ⚠ A tag that parses to the SAME numbers is not newer, so a re-release of the same version
     * never nags.
     */
    fun isNewer(tag: String, current: String = current()): Boolean {
        val a = parts(tag)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun parts(version: String): List<Int> =
        version.trim().removePrefix("v").removePrefix("V")
            .split('.', '-')
            .map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }

    /**
     * ⭐⭐ The newest release, or null when nothing could be read (offline, rate-limited, blocked).
     *
     * ⚠ The API is the first thing a network blocks, so the second half falls back to the
     * `releases/latest` redirect: it needs no API quota and its `Location` carries the tag. That
     * answer has no notes and no asset, which is why the card then offers the browser instead of a
     * download — an unknown size is never downloaded.
     */
    fun latest(): Release? {
        // ⚠⚠⚠ ONE deadline for the whole check (audit P3-8). The mirrors were walked one after another,
        // each with an 8 s connect and a 15 s read window, so four of them could take ~90 s before the card
        // appeared — on a phone whose user had already pressed "check for updates". The deadline makes the
        // check BOUNDED: whatever is not read in [LATEST_BUDGET_MS] is not waited for.
        val deadline = System.currentTimeMillis() + LATEST_BUDGET_MS
        // ⭐⭐ The PROBE: the ORIGIN is asked first, through a SHORT window
        // ([PROBE_MS]). ⚠ It is asked FIRST on purpose — that is the whole
        // point of the probe: one question to the host the phone would use
        // anyway, answered in three seconds, instead of eight of silence
        // before the mirrors are even tried.
        // ⚠⚠ The SHORT window is the CONNECT window only: it answers "can
        // this phone reach github.com at all?", which is what a blocked
        // connection makes slow. ⚠ The READ keeps the long window, so a
        // slow-but-working github.com is not written off because the JSON
        // took four seconds to arrive.
        val probe = answer(API, PROBE_MS, READ_MS)
        if (probe.body != null) {
            val parsed = runCatching { parse(probe.body) }.getOrNull()
            if (parsed != null) return parsed
        }
        if (probe.reached && probe.status in 200..299) {
            // ⚠ The host IS there and it said "200", but the body did not
            // come through whole. ⚠ That is a slow answer, not a blocked
            // host, so the origin is asked ONCE more with the long window:
            // a mirror that is down must not turn a reachable github.com
            // into "no update".
            val body = get(API)
            val parsed = body?.let { runCatching { parse(it) }.getOrNull() }
            if (parsed != null) return parsed
        } else if (!probe.reached) {
            // ⚠⚠ The origin did not even ANSWER in the probe window, so
            // walking the list must not pay for it a second time with the long
            // timeout: the mirrors are the answer for a phone that cannot
            // reach github.com, and they are right there.
            Log.i(TAG, "github.com did not answer within ${PROBE_MS}ms; going straight to the mirrors")
        } else {
            // ⚠ The origin answered with an ERROR status (rate limit, 404).
            // ⚠ Waiting longer cannot change that answer, so the mirrors are
            // asked at once — the same order as before, minus the wait.
            Log.i(TAG, "github.com answered with HTTP ${probe.status}; going straight to the mirrors")
        }
        // ⚠ The mirrors, in the same order as before. ⚠ The origin is NOT
        // tried again: a probe that did not reach it must not be paid for
        // twice, and a probe that DID reach it has already had its answer.
        // ⭐⭐ Each mirror is PROBED with the short window first (audit P3-8): a mirror that cannot be
        // reached must cost 3 s, not 23 s — and the answer that comes back is used when it is whole.
        for (base in MIRROR_PREFIXES.drop(1)) {
            if (System.currentTimeMillis() > deadline) break
            val mirror = answer(base + API, PROBE_MS, READ_MS)
            val body = mirror.body ?: continue
            val parsed = runCatching { parse(body) }.getOrNull() ?: continue
            return parsed
        }
        val tag = latestTagFromRedirect(deadline) ?: return null
        return Release(
            tag = tag,
            notes = "",
            pageUrl = "https://github.com/$REPO/releases/tag/$tag",
            apkUrl = null,
            apkName = "",
            apkBytes = 0L,
        )
    }

    /**
     * ⚠ One attempt at one URL: the body when the answer was a 2xx, whether
     * the host answered AT ALL, and the status it answered with.
     *
     * ⭐ The three are different questions and the probe needs all of them:
     * a host that does not answer is one to skip, a host that answers with an
     * error is one that answered, and a host that answered 200 with a body
     * that stopped half-way is one to ask again.
     */
    private class Answer(val body: String?, val reached: Boolean, val status: Int)

    /** ⚠ Blocking GET; null on any non-2xx or IO failure. */
    private fun get(url: String): String? = answer(url, CONNECT_MS, READ_MS).body

    /**
     * ⚠ Blocking GET with the given windows.
     *
     * ⚠ `reached` is true when the server sent a status line at all — that is
     * what says the HOST is there, whatever it answered. A connection failure
     * (no line) is the only thing that says the host is not.
     */
    private fun answer(url: String, connectMs: Int, readMs: Int): Answer = runCatching {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectMs
            readTimeout = readMs
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            val code = c.responseCode
            if (code !in 200..299) Answer(null, true, code)
            else {
                // ⚠ A body that stops half-way is a failed read, not a
                // half-answer: the parse below would reject it anyway, but a
                // null body says "no answer" rather than "an answer nobody
                // can use".
                val body = runCatching { c.inputStream.bufferedReader().use { it.readText() } }.getOrNull()
                Answer(body, true, code)
            }
        } finally {
            c.disconnect()
        }
    }.getOrElse { Answer(null, false, 0) }

    /** ⚠ Blocking; null unless the redirect names a tag. */
    private fun latestTagFromRedirect(deadline: Long): String? {
        for ((i, base) in MIRROR_PREFIXES.withIndex()) {
            // ⚠ The deadline of the whole check (audit P3-8): a redirect that cannot be reached
            // must not add its own timeout on top of the mirrors that already failed.
            if (System.currentTimeMillis() > deadline) return null
            // ⚠ The origin gets the short window here too — the same argument
            // as the probe above: a phone that cannot reach github.com must
            // not wait on it twice.
            val ms = if (i == 0) PROBE_MS else CONNECT_MS
            val location = runCatching {
                val c = (URL(base + PAGE).openConnection() as HttpURLConnection).apply {
                    connectTimeout = ms
                    readTimeout = READ_MS
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", USER_AGENT)
                }
                try {
                    val location = c.getHeaderField("Location")
                    if (c.responseCode !in 300..399 || location.isNullOrBlank()) null
                    else location.substringAfterLast("/releases/tag/").substringAfterLast('/').trim().ifEmpty { null }
                } finally {
                    c.disconnect()
                }
            }.getOrNull()
            if (!location.isNullOrBlank()) return location
        }
        return null
    }

    private fun parse(body: String): Release {
        val o = org.json.JSONObject(body)
        val tag = o.optString("tag_name").trim()
        require(tag.isNotEmpty()) { "the release has no tag" }
        val notes = o.optString("body", "").replace("\r\n", "\n").trim()
        val page = o.optString("html_url").ifBlank { "https://github.com/$REPO/releases/tag/$tag" }
        val assets = o.optJSONArray("assets")
        var url: String? = null
        var name = ""
        var bytes = 0L
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val n = a.optString("name")
                if (!n.endsWith(".apk", ignoreCase = true)) continue
                val u = a.optString("browser_download_url")
                if (u.isBlank()) continue
                // ⭐ Ours is `Nightmare_<tag>.apk`; prefer it over anything else in the same release.
                if (url == null || n.contains(tag, ignoreCase = true)) {
                    url = u
                    name = n
                    bytes = a.optLong("size", 0L)
                }
            }
        }
        return Release(tag, notes, page, url, name, bytes)
    }

    // ─────────────────────────────────────────────────────────────────────
    //  WHERE THE UPDATE PACKAGE LIVES
    // ─────────────────────────────────────────────────────────────────────

    /**
     * ⭐⭐⭐ **The phone's own `Download/` folder** — where the update package
     * goes (the user, 2026-12-09: *"目前更新下载的apk安装包不知道定向到哪里去了，
     * 可能会导致内存占用，将更新时下载安装包的下载路径定向到 /storage/emulated/0/Download/"*).
     *
     * ⚠⚠ The old place was `cacheDir/updates`: a folder nobody could find, that
     * the system could wipe at any moment, and that kept a finished 30 MB APK
     * after the install. A person looking for "where did the update go?" had
     * no answer — and the disk kept a copy nobody had asked to keep.
     *
     * ⇒ The package lands in `Download/`, where every file manager shows it,
     * and the NEXT update removes the one before it (see [clearOld]).
     */
    fun downloadsDir(): File =
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

    /**
     * ⭐ The staging folder for the bytes on their way into `Download/`.
     *
     * ⚠ It matches the `updates` entry in `res/xml/file_paths.xml`, so the
     * system installer can still be handed a file from here when the publish
     * into `Download/` fails.
     */
    private fun stagingDir(ctx: Context): File = File(ctx.cacheDir, "updates").apply { mkdirs() }

    /**
     * ⭐ The name the APK gets in `Download/`.
     *
     * ⚠ The name comes from the RELEASE, so it is sanitized: a name that
     * climbs out of the folder (`../`) or carries a slash must never be
     * written into the user's own directory.
     */
    internal fun apkName(rel: Release): String {
        val raw = rel.apkName.ifBlank { "Nightmare_${rel.tag}.apk" }
        val safe = raw.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('.', '_')
        val named = if (safe.isBlank()) "Nightmare_${rel.tag}.apk" else safe
        return if (named.endsWith(".apk", ignoreCase = true)) named else "$named.apk"
    }

    /**
     * ⭐⭐⭐ **The update package, ready for the installer.**
     *
     * @param uri what the installer reads — a `content://` URI from the app's
     *   own [FileProvider]. ⚠ NOT the MediaStore entry: the package installer
     *   is a separate app and cannot read a `content://media/...` entry for a
     *   plain (non-media) file on every build — the install would fail with
     *   "can't open the package". The provider URI always works.
     * @param path where a person can see the file, for the card's message.
     * @param name the file's own name — ⚠ what a RE-PUBLISH writes again when
     *   the person deletes the package by hand.
     * @param staged the copy the installer opens — the one [publish] copied
     *   into `Download/`. ⚠ Kept because it is the only thing a RE-PUBLISH
     *   can publish again when the person deletes the package by hand.
     * @param published the MediaStore entry in `Download/`, when there is one.
     */
    class Apk(
        val uri: Uri,
        val path: String,
        val name: String = "",
        val staged: File? = null,
        val published: Uri? = null,
    )

    // ─────────────────────────────────────────────────────────────────────
    //  PROVING THE PACKAGE IS THIS APP
    // ─────────────────────────────────────────────────────────────────────

    /**
     * ⭐⭐⭐ **The download is refused** — the package is not this app.
     *
     * ⚠ A type of its own so the mirror loop can tell "this mirror served
     * something wrong" from "this mirror did not work": the first deserves
     * the next mirror to be tried, the second does not.
     */
    private class Refused(message: String) : IOException(message)

    /**
     * ⭐⭐⭐ **Prove the downloaded package is really this app.**
     *
     * ⚠⚠⚠ **WHY this exists.** The APK comes from a THIRD-PARTY MIRROR
     * ([MIRROR_PREFIXES] — ghfast.top, ghproxy.net, gh-proxy.com): a host
     * that is not GitHub and not us, on a network nobody here controls.
     * Until now the ONLY check was the LENGTH, and a length says nothing
     * about WHAT the bytes are — a mirror that serves a tampered file of
     * exactly the right size passes it. An APK is a PROGRAM: installing one
     * replaces this app with whatever that program is.
     *
     * ⭐⭐ **The signature is what makes it safe.** Android identifies an app
     * by the KEY it was signed with: a package signed by another key cannot
     * update this one, and the system's own installer refuses it. So this app
     * checks the same thing ITSELF, BEFORE the file is published into
     * `Download/` and long before the installer is handed it: the archive's
     * signing certificate must be the SAME KEY as the running app's.
     *
     * ⚠ The SHA-256 is checked when the release publishes one ([digestsIn]).
     * ⚠⚠ When it does NOT, the SIGNATURE is the authority — and that is the
     * honest limit of it: a signature proves the package came from the same
     * key as this build, NOT that it is byte-for-byte the file the release
     * published. ⚠ We do not know more than that, so we do not claim more.
     */
    private fun verify(ctx: Context, rel: Release, file: File, isCancelled: () -> Boolean) {
        // ⚠⚠ 1. THE SIGNATURE — always, and first.
        val ours = certificates(ctx, null)
        val theirs = certificates(ctx, file)
        if (theirs.current.isEmpty() && theirs.history.isEmpty()) {
            // ⚠ The archive could not be read, or it carries no certificate.
            // ⚠⚠ That is NOT the same as "signed by us": an unreadable file
            // is refused rather than trusted.
            Log.w(TAG, "the downloaded update carries no readable signing certificate; refusing it")
            throw Refused("the downloaded update is not a valid package and is not signed by this app — refusing to install")
        }
        if (!sameSigner(ours, theirs)) {
            Log.w(TAG, "signature mismatch: the update is signed by another key; refusing it")
            throw Refused("the downloaded update is not signed by this app — refusing to install")
        }
        Log.i(TAG, "verified: the update is signed by this app's own key")

        // ⚠ 2. THE SHA-256 — only when the release publishes one.
        val wanted = digestsIn(rel)
        if (wanted.isEmpty()) {
            // ⚠ The release publishes no digest. The SIGNATURE above is the
            // authority, and this line says so rather than pretending a
            // checksum was checked.
            Log.i(TAG, "the release publishes no sha256; the signature check is the authority")
            return
        }
        val got = fileDigest(file, isCancelled)
        if (wanted.none { it.equals(got, ignoreCase = true) }) {
            Log.w(TAG, "digest mismatch: the file is $got, the release publishes ${wanted.joinToString()}")
            throw Refused("the downloaded update does not match the checksum the release published — refusing to install")
        }
        Log.i(TAG, "verified: sha256 $got matches the release")
    }

    /**
     * ⭐ The SHA-256 of a file, as lowercase hex.
     *
     * ⚠ Written here rather than borrowed, and the reason is the HEX: a
     * digest that is READ from the release notes and a digest that is
     * COMPUTED from the file have to be spelled the same way, or they
     * differ for no reason at all — and a difference that is only a
     * difference of spelling would REFUSE a perfectly good update.
     *
     * ⚠ Blocking; call it on `Dispatchers.IO`.
     */
    private fun fileDigest(file: File, isCancelled: () -> Boolean): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 20)
            while (true) {
                if (isCancelled()) throw ModelInstaller.Cancelled()
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { hex(it) }
    }

    /**
     * ⭐ Two lowercase hex digits for one byte.
     *
     * ⚠ Written out rather than left to a formatter: `%02x` on a signed byte
     * is spelled differently by different Java versions (a negative byte can
     * come out as sixteen digits), and a digest that is spelled differently
     * on one phone and on another is a digest that cannot be compared.
     */
    private fun hex(b: Byte): String {
        val v = b.toInt() and 0xFF
        return "0123456789abcdef"[v shr 4].toString() + "0123456789abcdef"[v and 0x0F]
    }

    /**
     * ⭐ The signing certificates of a package: this app's own (when [file] is
     * null) or a downloaded archive's.
     *
     * ⚠ TWO paths, because Android has two. `GET_SIGNING_CERTIFICATES` is
     * the modern one and the only one that knows about key rotation; the
     * legacy `GET_SIGNATURES` is tried when the modern one says nothing.
     * ⚠⚠ "Says nothing" must never be read as "signed by us": an unsigned or
     * unreadable archive comes back with no certificate at all, and that is
     * a REFUSAL, not a pass.
     */
    private class Certs(val current: List<Signature>, val history: List<Signature>)

    private fun certificates(ctx: Context, file: File?): Certs {
        val pm = ctx.packageManager
        val modern = runCatching {
            val info = if (file == null) pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            else pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
            val si = info?.signingInfo
            if (si == null) Certs(emptyList(), emptyList())
            else if (si.hasMultipleSigners()) Certs(si.apkContentsSigners.toList(), si.apkContentsSigners.toList())
            else Certs(si.apkContentsSigners.toList(), si.signingCertificateHistory.toList())
        }.getOrElse { Certs(emptyList(), emptyList()) }
        if (modern.current.isNotEmpty() || modern.history.isNotEmpty()) return modern
        // ⚠ The legacy path — an archive that says nothing the modern way.
        val legacy = runCatching {
            val info = if (file == null) pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES)
            else pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNATURES)
            info?.signatures?.toList() ?: emptyList()
        }.getOrElse { emptyList() }
        return Certs(legacy, legacy)
    }

    /**
     * ⭐ Are these two packages signed by the SAME key?
     *
     * ⚠ Compared by the SHA-256 of the certificate BYTES, not by object
     * identity: the same key read twice is two different [Signature] objects.
     *
     * ⚠⚠ Key rotation is allowed, the way Android allows it: a release
     * signed with a ROTATED key is still this app when the key the phone
     * has is in the new package's certificate history. That is why the
     * history is compared as well as the current signer.
     */
    private fun sameSigner(ours: Certs, theirs: Certs): Boolean {
        val mine = ours.current.map { digest(it) }
        val mineHistory = ours.history.map { digest(it) }
        val theirsNow = theirs.current.map { digest(it) }
        val theirsHistory = theirs.history.map { digest(it) }
        // ⚠ No certificate on OUR side means nothing can be compared — ⚠ and
        // "nothing to compare" is not "everything matches".
        if (mine.isEmpty()) return false
        // ⭐⭐⚠ MULTIPLE signers: Android wants the SAME SET of keys, so the
        // sets must be equal. ⚠ One key in common is NOT enough: a package
        // signed with our key AND somebody else's is a package somebody else
        // can sign too, and this is exactly the case a mirror could serve.
        if (mine.size > 1 || theirsNow.size > 1) return theirsNow.toSet() == mine.toSet()
        // ⭐ The ordinary case: the same key on both sides.
        if (theirsNow.any { it in mine }) return true
        // ⚠ They rotated FORWARD: the key this build has is in the NEW
        // package's certificate history — Android accepts that, so we do too.
        if (theirsHistory.any { it in mine }) return true
        // ⚠ They rotated BACK to an older key: the new key is in OUR history.
        if (theirsNow.any { it in mineHistory }) return true
        return false
    }

    /** ⭐ The SHA-256 of one certificate's bytes. */
    private fun digest(cert: Signature): String =
        MessageDigest.getInstance("SHA-256").digest(cert.toByteArray())
            .joinToString("") { hex(it) }

    /**
     * ⭐⭐ The SHA-256 digests the release PUBLISHES, when it publishes any.
     *
     * ⚠ Where a digest can be: the release body ([Release.notes]) is where a
     * project writes it — `sha256: <64 hex>`, or a line with the hash and
     * the file's name beside it.
     *
     * ⚠⚠ The rule is PROXIMITY: a 64-hex token that sits NEAR a word that
     * says what it is (sha256, sha-256, digest, checksum, hash). ⚠ A bare
     * 64-hex token ANYWHERE in the notes is NOT taken: a release body is
     * free text, and an unrelated hash (a commit, a tag, the digest of
     * something else entirely) would then REFUSE a perfectly good update.
     * Near the word is what makes it mean something.
     *
     * ⚠ "Near" means: the same LINE as the token, or the [DIGEST_NEAR]
     * characters right in front of it — ⚠ which is what covers a label
     * written on the line above (`sha256:` and the hash under it).
     *
     * ⚠ The result is a LIST, not one value: a release may publish the
     * digests of more than one file, and the download is accepted when it
     * matches ANY of them. ⚠ A SHA-256 cannot collide by accident, so
     * matching one of them is a statement about THESE bytes.
     */
    internal fun digestsIn(rel: Release): List<String> {
        val out = LinkedHashSet<String>()
        // ⚠ Every field we have EXCEPT the page URL: the body is where a
        // release writes its digest, and the asset's own name is where a
        // project that names files by hash puts it.
        for (text in listOf(rel.notes, rel.tag, rel.apkName, rel.apkUrl.orEmpty())) {
            for (d in digestsIn(text)) out += d
        }
        return out.toList()
    }

    /** ⚠ The digests in one piece of text — the rule itself, on its own. */
    internal fun digestsIn(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val out = LinkedHashSet<String>()
        for (m in HEX64.findAll(text)) {
            val hex = m.groupValues[1].lowercase()
            val from = m.range.first
            val to = m.range.last
            // ⚠ The line the token is on — a label on the same line is the
            // normal way a release writes a digest.
            val lineStart = if (from == 0) 0 else {
                val nl = text.lastIndexOf('\n', from - 1)
                if (nl < 0) 0 else nl + 1
            }
            var lineEnd = text.indexOf('\n', to)
            if (lineEnd < 0) lineEnd = text.length
            val line = text.substring(lineStart, lineEnd).lowercase()
            // ⚠ The characters in front of the token — a label on the line
            // above (`sha256:` and the hash under it) is the other way it is
            // written.
            val before = text.substring(maxOf(0, from - DIGEST_NEAR), from).lowercase()
            if (DIGEST_WORD.containsMatchIn(line) || DIGEST_WORD.containsMatchIn(before)) out += hex
        }
        return out.toList()
    }

    /** ⚠ A 64-hex token, and not a part of a longer one. */
    private val HEX64 = Regex("(?<![0-9a-fA-F])([0-9a-fA-F]{64})(?![0-9a-fA-F])")

    /** ⚠ The words that say "this next token is a digest". */
    private val DIGEST_WORD = Regex("(?<![a-z])(sha-?256|sha\\s+256|digest|checksum|hash)(?![a-z])")

    /** ⚠ How near the word a digest must sit, in characters. */
    private const val DIGEST_NEAR = 120

    /**
     * ⭐⭐⭐ Downloads the release's APK, trying every mirror in turn.
     *
     * ⚠ The length check is the whole point: [UpscalerCatalog.download] streams to EOF and a mirror
     * that answers with an error page would otherwise produce a file of the right NAME. A file that
     * is not exactly [Release.apkBytes] bytes is deleted and the next mirror is tried.
     * ⚠ A partial from a dead mirror is deleted before the next attempt — resuming it could append a
     * whole second copy onto the first.
     *
     * ⚠⚠⚠ **And then the package is PROVEN** ([verify]): the length says the
     * mirror served *something* of that size, and the file comes from a
     * THIRD-PARTY MIRROR. The SIGNATURE check is what says it is this app,
     * and it happens BEFORE the file is published into `Download/` — a file
     * that is not this app never becomes an "update" in the user's folder.
     *
     * ⚠ A file that fails the check is treated exactly like a file of the
     * wrong length: deleted, and the next mirror is tried. ⚠ A mirror may
     * serve something wrong while the next one serves the right thing; a
     * file is accepted only when IT passes, never because a mirror said so.
     *
     * @return the verified APK, ready for [install].
     */
    fun download(
        ctx: Context,
        rel: Release,
        onProgress: (ModelInstaller.Progress) -> Unit,
        isCancelled: () -> Boolean,
    ): Apk {
        val url = rel.apkUrl ?: throw IOException("this release has no APK asset")
        if (rel.apkBytes <= 0L) throw IOException("this release does not say how big its APK is")
        val name = apkName(rel)
        // ⚠ The bytes land in the app's own staging folder first and are
        // PUBLISHED into `Download/` afterwards ([publish]): a half-written
        // file must never be visible in the user's Downloads folder.
        val dest = File(stagingDir(ctx), name)
        if (dest.exists() && dest.length() == rel.apkBytes) {
            // ⚠⚠ A file that is ALREADY there is not trusted either: it was
            // verified when it was downloaded, but "it was verified once" is
            // not a thing that can be checked, and the staged copy outlives
            // the app. ⚠ So it is proved again, and a file that fails is
            // deleted rather than published.
            val refused = runCatching { verify(ctx, rel, dest, isCancelled) }.exceptionOrNull()
            if (refused == null) return publish(ctx, dest, name)
            // ⚠ A cancellation is not a refusal: the person pressed "skip",
            // ⚠ and the file they were about to get must not be deleted for
            // that.
            if (refused is ModelInstaller.Cancelled) throw refused
            Log.w(TAG, "the staged update package does not pass the check; it is deleted and downloaded again")
            dest.delete()
        }
        var last: Throwable? = null
        // ⚠ The refusal is kept apart from the network failures: it is the
        // answer that matters, and it is the one the person must be told.
        var refusal: Refused? = null
        for (base in MIRROR_PREFIXES) {
            if (isCancelled()) throw ModelInstaller.Cancelled()
            if (dest.exists()) dest.delete()
            try {
                UpscalerCatalog.download(base + url, dest, rel.apkBytes, onProgress, isCancelled)
                if (dest.length() != rel.apkBytes) {
                    last = IOException("a mirror served ${dest.length()} bytes, expected ${rel.apkBytes}")
                } else {
                    try {
                        // ⚠⚠⚠ THE CHECK — before the file is published, before
                        // the installer is handed it, before it is called an
                        // update at all.
                        verify(ctx, rel, dest, isCancelled)
                        return publish(ctx, dest, name)
                    } catch (e: Refused) {
                        // ⚠ The mirror served something that is NOT this app.
                        // ⚠ The next mirror gets its chance; the file stays
                        // deleted either way.
                        refusal = e
                        last = e
                    }
                }
            } catch (e: Throwable) {
                last = e
                if (e is ModelInstaller.Cancelled) throw e
            }
            dest.delete()
        }
        // ⚠⚠ A refusal is the LAST word when there was one: "this file is
        // not signed by this app" says more than "every mirror failed", and
        // it is the truth about the bytes.
        throw refusal ?: last ?: IOException("every download mirror failed")
    }

    /**
     * ⭐⭐⭐ **Put the finished APK into the phone's `Download/` folder.**
     *
     * ⚠⚠⚠ Through the **MediaStore**, not a plain file: since Android 10 an
     * app may put a file into the public `Download/` collection WITHOUT "All
     * files access", and the file lands in exactly the folder the user asked
     * for (`/storage/emulated/0/Download/`) — visible in every file manager.
     *
     * ⚠ `IS_PENDING` keeps the entry invisible until the bytes are all there:
     * a half-copied APK that the installer opened would be a corrupt package.
     *
     * ⚠ The last resort — the staged file in the app's own cache — is still
     * handed over, because a working update beats a tidy one.
     */
    private fun publish(ctx: Context, file: File, name: String): Apk {
        val resolver = ctx.contentResolver
        // ⚠⚠ The package of the PREVIOUS update is removed FIRST — while the
        // new bytes are already in hand, so nothing is lost if the publish
        // fails (the staged copy is the fallback). Removing it after the
        // insert would make MediaStore rename the new entry to
        // "Nightmare_1.6.400 (1).apk", because the old one with the same
        // name would still be there.
        clearOld(ctx, name)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, APK_MIME)
            // ⚠ The trailing slash: `RELATIVE_PATH` is a FOLDER path, and
            // "Download" without one is rejected by the system.
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = runCatching {
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        }.getOrNull()
        if (uri != null) {
            val ok = runCatching {
                resolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { it.copyTo(out) }
                } ?: throw IOException("the Download folder would not open for writing")
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null,
                )
            }.isSuccess
            if (ok) {
                // ⚠ The copy is in place in `Download/` — the visible one.
                // ⚠⚠ The STAGED copy is KEPT: it is what the installer
                // reads. The MediaStore entry is for the person to find, the
                // provider URI is for the installer to open — two readers,
                // two copies, and the staged one goes when the app's cache
                // is cleaned or when the next update replaces it.
                rememberPublished(ctx, uri, file.name)
                Log.i(TAG, "update package published to Download/ as ${uri.lastPathSegment}")
                return Apk(
                    uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".share", file),
                    path = "${downloadsDir().absolutePath}/$name",
                    name = name,
                    staged = file,
                    published = uri,
                )
            }
            runCatching { resolver.delete(uri, null, null) }
        }
        Log.w(TAG, "could not publish the update package into Download/; using the staged copy")
        return Apk(
            uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".share", file),
            path = file.absolutePath,
            name = name,
            staged = file,
            published = null,
        )
    }

    /**
     * ⭐⭐ **Remove the update package of an EARLIER update.**
     *
     * ⚠ The user's own words: the package *"不知道定向到哪里去了，可能会导致内存
     * 占用"* — a copy nobody asked for is exactly the thing to not keep. So the
     * next update takes the old one away.
     *
     * ⚠⚠⚠ **Only what THIS app put there.** The published entry is tracked by
     * its own URI, and the staged copies are this app's own files — nothing
     * else in the user's `Download/` is ever touched. A file the person
     * downloaded from the browser is theirs.
     *
     * @param keepName the name of the package that is being published NOW — it stays.
     */
    fun clearOld(ctx: Context, keepName: String? = null) {
        // ⚠ The entry published into `Download/` last time.
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val published = prefs.getString(KEY_PUBLISHED, null)
        val publishedName = prefs.getString(KEY_PUBLISHED_NAME, null)
        if (!published.isNullOrBlank()) {
            // ⭐⭐ The remembered URI can go DEAD while the FILE IS STILL THERE (audit P3-7).
            //
            // ⚠⚠⚠ MediaStore re-indexes the `Download/` collection on its own, and a re-index can
            // give the same file a NEW `_ID` — the old URI then resolves to nothing while the APK the
            // app published is still sitting in the folder, under the user's eyes. A delete by the
            // dead URI is a NO-OP, so the next update's [publish] inserts a SECOND copy and the old
            // one is never taken away: exactly the "an APK nobody can place, taking up space" the
            // user complained about.
            //
            // ⇒ The entry is removed BY ITS NAME when the URI is dead. The name is this app's own
            // file name (`Nightmare_<tag>.apk`), so nothing else in the folder is ever touched.
            val alive = alive(ctx, Uri.parse(published))
            if (alive) {
                runCatching { ctx.contentResolver.delete(Uri.parse(published), null, null) }
            } else if (!publishedName.isNullOrBlank()) {
                Log.i(TAG, "the remembered Download/ entry is dead; removing $publishedName by its name")
                runCatching { deleteDownloadByName(ctx, publishedName) }
            }
            prefs.edit().remove(KEY_PUBLISHED).remove(KEY_PUBLISHED_NAME).apply()
        }
        // ⚠ The staged copies of earlier updates — this app's own cache.
        runCatching {
            stagingDir(ctx).listFiles()?.forEach { f ->
                if (f.isFile && f.name.endsWith(".apk", ignoreCase = true) && f.name != keepName) {
                    f.delete()
                }
            }
        }
    }

    /**
     * ⭐⭐ Remove this app's own package from `Download/` BY ITS NAME.
     *
     * ⚠ Only entries in the `Download/` collection, and only this app's own file name — the person
     * must never lose a file they downloaded themselves.
     */
    private fun deleteDownloadByName(ctx: Context, name: String): Int {
        val resolver = ctx.contentResolver
        val uri = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND " +
            "${MediaStore.MediaColumns.MIME_TYPE} = ?"
        val args = arrayOf(name, APK_MIME)
        val ids = runCatching {
            resolver.query(uri, projection, selection, args, null)?.use { c ->
                buildList {
                    while (c.moveToNext()) add(c.getLong(0))
                }
            }
        }.getOrNull() ?: return 0
        var n = 0
        for (id in ids) {
            if (runCatching { resolver.delete(ContentUris.withAppendedId(uri, id), null, null) }.getOrDefault(0) > 0) n++
        }
        return n
    }

    /** ⭐ Remember the published entry, so the next update can remove it. */
    private fun rememberPublished(ctx: Context, uri: Uri, name: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PUBLISHED, uri.toString())
            // ⚠ The NAME too (audit P3-7): the URI alone cannot find the entry again once MediaStore
            // has re-indexed it — see [clearOld].
            .putString(KEY_PUBLISHED_NAME, name)
            .apply()
    }

    /**
     * ⭐ Hands the APK to the system installer.
     *
     * ⚠ Through a `content://` URI, never a `file://` URI: either the app's own
     * [FileProvider] (`${applicationId}.share`) for a staged file, or the
     * MediaStore entry for a published one.
     * ⚠ Android 8+ asks the user to allow "install unknown apps" for this app the first time; that
     * prompt is the system's, and skipping it just means nothing happens.
     *
     * ⚠⚠⚠ **The entry is checked before it is handed over.** The published
     * entry is remembered by its URI, and a URI that was remembered last week
     * can be DEAD: the person deleted the APK in the file manager, or the
     * system cleaned the collection. ⚠ A dead URI hands the installer
     * nothing, and the failure reads as "the update is broken" — which is
     * not what happened. ⚠ So the entry is probed ([alive]) and, when it is
     * gone, the package is PUBLISHED AGAIN from the staged copy and the new
     * URI is used. ⚠ The staged copy is kept for exactly this.
     */
    fun install(ctx: Context, apk: Apk) {
        val target = live(ctx, apk)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(target, APK_MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /**
     * ⭐⭐⭐ **The URI the installer may open — and the self-healing that
     * makes sure there is one.**
     *
     * ⚠ The installer reads the STAGED copy, through the app's own
     * [FileProvider]. ⚠ The published entry in `Download/` is the copy the
     * PERSON sees. ⚠⚠⚠ Either of the two can go missing under the app's
     * feet: the person deletes the APK in the file manager, or the system
     * clears the app's cache. ⚠ And a missing copy is not a small problem:
     * the installer is handed nothing and the update reads as broken, when
     * in fact the bytes were there a moment ago.
     *
     * ⇒ So both copies are checked, and whichever one is left is used to
     * put the other one back:
     *  * the STAGED copy is there but the published entry is gone → the
     *    package is PUBLISHED AGAIN, so the folder the person was told about
     *    holds the file again;
     *  * the published entry is there but the staged copy is gone → the
     *    bytes are copied BACK into the staging folder, so the installer
     *    has something it can open.
     *
     * ⚠⚠⚠ And the bytes that go back are PROVED again before they are used
     * ([verify]) — ⚠ a file that sat in a folder for a week is a file that
     * something else could have touched. ⚠ We do not know what happened to
     * it in the meantime, so we do not assume it is still the package we
     * checked; we check it again. ⚠ If it cannot be proved, nothing is
     * published and the install is refused — the same rule as a download
     * that fails the check.
     */
    private fun live(ctx: Context, apk: Apk): Uri {
        val staged = apk.staged
        val published = apk.published
        val hasStaged = staged != null && staged.isFile && staged.length() > 0L
        val hasPublished = published != null && alive(ctx, published)

        // ⭐ The ordinary case: the staged copy is there and the person can
        // still see the package in `Download/`.
        if (hasStaged && hasPublished) {
            Log.i(TAG, "the update package is in place and still in Download/")
            return apk.uri
        }

        // ⚠⚠ The staged copy is there, the visible entry is not: the person
        // deleted it. ⚠ The package is put back — the same bytes, the same
        // name, the same place — and the install goes on as before.
        if (hasStaged) {
            Log.i(TAG, "the published update package is gone from Download/; it is put back")
            val again = republish(ctx, staged!!, apk.name)
            return again
        }

        // ⚠⚠ The staged copy is gone (the cache was cleared) but the visible
        // entry is still there: the bytes are copied BACK into the staging
        // folder, because that is where the installer can open them.
        if (hasPublished) {
            Log.i(TAG, "the staged update package is gone; it is restored from Download/")
            val back = restore(ctx, published!!, apk.name)
            return back
        }

        // ⚠⚠⚠ Nothing is left. ⚠ The install is refused with a plain
        // sentence rather than a broken intent: the honest answer is that
        // the package is no longer on the phone, and the answer to that is
        // to download it again.
        Log.w(TAG, "the update package is no longer on this phone; the install is refused")
        throw IOException("the update package is no longer on this phone — download it again")
    }

    /**
     * ⭐⭐ Put the published entry back into `Download/`, after proving the
     * bytes are still this app.
     *
     * @return the URI the installer opens — ⚠ always the app's own
     *   [FileProvider] URI of the staged copy, never the MediaStore one:
     *   the installer is a separate app and cannot open a
     *   `content://media/...` entry for a plain file on every build.
     */
    private fun republish(ctx: Context, staged: File, name: String): Uri {
        verify(ctx, releaseOf(name, staged.length()), staged) { false }
        return publish(ctx, staged, name).uri
    }

    /**
     * ⭐⭐ Copy the bytes of the published entry BACK into the staging
     * folder, after proving they are still this app.
     *
     * ⚠ The copy is proved BEFORE it is used: the entry in `Download/` is a
     * file that sat in a folder where the person — or anything else on the
     * phone — could have touched it.
     */
    private fun restore(ctx: Context, published: Uri, name: String): Uri {
        val staged = File(stagingDir(ctx), name)
        val ok = runCatching {
            ctx.contentResolver.openInputStream(published)?.use { input ->
                staged.outputStream().use { output -> input.copyTo(output) }
            } ?: return@runCatching false
            true
        }.getOrDefault(false)
        if (!ok || !staged.isFile || staged.length() <= 0L) {
            staged.delete()
            throw IOException("the update package is no longer on this phone — download it again")
        }
        verify(ctx, releaseOf(name, staged.length()), staged) { false }
        return FileProvider.getUriForFile(ctx, ctx.packageName + ".share", staged)
    }

    /**
     * ⭐ A [Release] built from what a re-publish knows — the name and the
     * size of the file, and nothing else.
     *
     * ⚠ It carries NO notes and NO digest: a file that is put back is not a
     * release that was just read. ⚠ So the SIGNATURE is the authority for
     * it, exactly as it is for a download whose release publishes no digest.
     */
    private fun releaseOf(name: String, bytes: Long) = Release(
        tag = name.substringBeforeLast('.').substringAfterLast('_').ifBlank { "update" },
        notes = "",
        pageUrl = "",
        apkUrl = null,
        apkName = name,
        apkBytes = bytes,
    )

    /**
     * ⭐⭐ Is this MediaStore entry still there?
     *
     * ⚠ A query is the honest test: it asks the system about the entry
     * itself, and a deleted entry has no row. ⚠ `openFileDescriptor` is
     * tried as well, because an entry that exists but cannot be opened is
     * just as useless to the installer.
     */
    private fun alive(ctx: Context, uri: Uri): Boolean {
        val resolver = ctx.contentResolver
        val rows = runCatching {
            resolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.count > 0 }
        }.getOrNull()
        if (rows == true) return true
        return runCatching {
            resolver.openFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
    }

    /** ⭐ Opens a web page — the release page when there is no downloadable asset. */
    fun openPage(ctx: Context, url: String) {
        runCatching {
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    @Volatile
    private var checkedThisProcess = false

    /**
     * ⭐⭐ "每次打开软件自动检测一次" — true for the FIRST caller in this process only, so a rotation, a
     * relaunch from recents or a second Activity does not ask the network again.
     */
    fun claimAutoCheck(): Boolean = synchronized(this) {
        if (checkedThisProcess) false else {
            checkedThisProcess = true
            true
        }
    }
}
