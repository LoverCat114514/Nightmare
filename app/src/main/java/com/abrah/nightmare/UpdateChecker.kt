package com.abrah.nightmare

import android.content.Context
import android.content.Intent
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

    /** ⭐ The staging directory, matching the `updates` entry in `res/xml/file_paths.xml`. */
    fun dir(ctx: Context): File = File(ctx.cacheDir, "updates").apply { mkdirs() }

    /**
     * ⭐⭐ Downloads the release's APK, trying every mirror in turn.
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
    ): File {
        val url = rel.apkUrl ?: throw IOException("this release has no APK asset")
        if (rel.apkBytes <= 0L) throw IOException("this release does not say how big its APK is")
        val dest = File(dir(ctx), rel.apkName.ifBlank { "Nightmare_${rel.tag}.apk" })
        if (dest.exists() && dest.length() == rel.apkBytes) return dest
        var last: Throwable? = null
        for (base in MIRROR_PREFIXES) {
            if (isCancelled()) throw ModelInstaller.Cancelled()
            if (dest.exists()) dest.delete()
            try {
                UpscalerCatalog.download(base + url, dest, rel.apkBytes, onProgress, isCancelled)
                if (dest.length() == rel.apkBytes) return dest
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
     * ⭐ Hands the APK to the system installer.
     * ⚠ Through the app's [FileProvider] (`${applicationId}.share`), never a `file://` URI, and the
     * provider must expose `cache-path updates/` — see `res/xml/file_paths.xml`.
     * ⚠ Android 8+ asks the user to allow "install unknown apps" for this app the first time; that
     * prompt is the system's, and skipping it just means nothing happens.
     */
    fun install(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".share", apk)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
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
