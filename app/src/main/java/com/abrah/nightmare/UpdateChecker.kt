package com.abrah.nightmare

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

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
 *    name must never be handed to the package installer.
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
        for (base in MIRROR_PREFIXES) {
            val body = get(base + API) ?: continue
            val parsed = runCatching { parse(body) }.getOrNull() ?: continue
            return parsed
        }
        val tag = latestTagFromRedirect() ?: return null
        return Release(
            tag = tag,
            notes = "",
            pageUrl = "https://github.com/$REPO/releases/tag/$tag",
            apkUrl = null,
            apkName = "",
            apkBytes = 0L,
        )
    }

    /** ⚠ Blocking GET; null on any non-2xx or IO failure. */
    private fun get(url: String): String? = runCatching {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            if (c.responseCode !in 200..299) null else c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    /** ⚠ Blocking; null unless the redirect names a tag. */
    private fun latestTagFromRedirect(): String? {
        for (base in MIRROR_PREFIXES) {
            val tag = runCatching {
                val c = (URL(base + PAGE).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 8_000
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
            if (!tag.isNullOrBlank()) return tag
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
     */
    class Apk(val uri: Uri, val path: String)

    /**
     * ⭐⭐⭐ Downloads the release's APK, trying every mirror in turn.
     *
     * ⚠ The length check is the whole point: [UpscalerCatalog.download] streams to EOF and a mirror
     * that answers with an error page would otherwise produce a file of the right NAME. A file that
     * is not exactly [Release.apkBytes] bytes is deleted and the next mirror is tried.
     * ⚠ A partial from a dead mirror is deleted before the next attempt — resuming it could append a
     * whole second copy onto the first.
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
        if (dest.exists() && dest.length() == rel.apkBytes) return publish(ctx, dest, name)
        var last: Throwable? = null
        for (base in MIRROR_PREFIXES) {
            if (isCancelled()) throw ModelInstaller.Cancelled()
            if (dest.exists()) dest.delete()
            try {
                UpscalerCatalog.download(base + url, dest, rel.apkBytes, onProgress, isCancelled)
                if (dest.length() == rel.apkBytes) return publish(ctx, dest, name)
                last = IOException("a mirror served ${dest.length()} bytes, expected ${rel.apkBytes}")
            } catch (e: Throwable) {
                last = e
                if (e is ModelInstaller.Cancelled) throw e
            }
            dest.delete()
        }
        throw last ?: IOException("every download mirror failed")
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
                rememberPublished(ctx, uri)
                Log.i(TAG, "update package published to Download/ as ${uri.lastPathSegment}")
                return Apk(
                    FileProvider.getUriForFile(ctx, ctx.packageName + ".share", file),
                    "${downloadsDir().absolutePath}/$name",
                )
            }
            runCatching { resolver.delete(uri, null, null) }
        }
        Log.w(TAG, "could not publish the update package into Download/; using the staged copy")
        return Apk(
            FileProvider.getUriForFile(ctx, ctx.packageName + ".share", file),
            file.absolutePath,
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
        if (!published.isNullOrBlank()) {
            runCatching { ctx.contentResolver.delete(Uri.parse(published), null, null) }
            prefs.edit().remove(KEY_PUBLISHED).apply()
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

    /** ⭐ Remember the published entry, so the next update can remove it. */
    private fun rememberPublished(ctx: Context, uri: Uri) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_PUBLISHED, uri.toString()).apply()
    }

    /**
     * ⭐ Hands the APK to the system installer.
     *
     * ⚠ Through a `content://` URI, never a `file://` URI: either the app's own
     * [FileProvider] (`${applicationId}.share`) for a staged file, or the
     * MediaStore entry for a published one.
     * ⚠ Android 8+ asks the user to allow "install unknown apps" for this app the first time; that
     * prompt is the system's, and skipping it just means nothing happens.
     */
    fun install(ctx: Context, apk: Apk) {
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(apk.uri, APK_MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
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
