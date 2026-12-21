package com.abrah.nightmare.manga

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.abrah.nightmare.reverse.SharedApiPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * ⭐⭐⭐ Manga Studio Activity (漫画工坊) — Pure prompt & storyboard studio for MOSS-Image.
 *
 * - Never loads diffusion models or triggers rendering directly (prevents mobile OOM).
 * - Automatically syncs canvas width/height from the workbench on open.
 * - Shares custom OpenAI-compatible API Base URL & API Key with Reverse Prompt via [SharedApiPrefs],
 *   while maintaining its own independently selected model (`manga_model_id`) fetched live from `/models`.
 * - Compiles pages into Nightmare's exact MOSS Layout JSON (`summary`, `items`, `abs_centralized`, `yxyx`)
 *   and returns the prompt to the workbench for user-confirmed generation.
 */
class MangaStudioActivity : ComponentActivity() {

    companion object {
        const val EXTRA_WIDTH = "manga_width"
        const val EXTRA_HEIGHT = "manga_height"
        const val EXTRA_PROMPT = "manga_compiled_prompt"
    }

    private var webView: WebView? = null
    private var closeHandler: (() -> Unit)? = null
    private var pendingPageImageId: String? = null

    private lateinit var refImagePicker: ActivityResultLauncher<String>
    private lateinit var pageImagePicker: ActivityResultLauncher<String>

    private val studioDir: File
        get() = File(filesDir, "manga_studio").apply { mkdirs() }

    private val pageImagesDir: File
        get() = File(studioDir, "images").apply { mkdirs() }

    private val stateFile: File
        get() = File(studioDir, "state.json")

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        with(com.abrah.nightmare.ui.PopOrigin) { disableWindowTransitions() }
        WindowCompat.setDecorFitsSystemWindows(window, false)

        refImagePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) handleRefImagePicked(uri)
        }
        pageImagePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            val pageId = pendingPageImageId
            pendingPageImageId = null
            if (uri != null && !pageId.isNullOrBlank()) {
                handlePageImagePicked(pageId, uri)
            }
        }

        com.abrah.nightmare.Prefs.load(this)
        val syncW = intent.getIntExtra(EXTRA_WIDTH, 832).coerceAtLeast(256)
        val syncH = intent.getIntExtra(EXTRA_HEIGHT, 1216).coerceAtLeast(256)

        setContent {
            val theme = com.abrah.nightmare.Prefs.theme
            val isDark = when (theme) {
                com.abrah.nightmare.Prefs.Theme.DARK, com.abrah.nightmare.Prefs.Theme.BLACK -> true
                com.abrah.nightmare.Prefs.Theme.LIGHT -> false
                com.abrah.nightmare.Prefs.Theme.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
            }
            com.abrah.nightmare.ui.NightmareTheme(
                darkTheme = isDark,
                black = theme == com.abrah.nightmare.Prefs.Theme.BLACK,
                accent = com.abrah.nightmare.Prefs.accent,
                customColor = com.abrah.nightmare.Prefs.customAccentColor,
                customBackgroundActive = com.abrah.nightmare.Prefs.customBackgroundPath != null,
                cardOpacity = com.abrah.nightmare.Prefs.cardOpacity,
            ) {
                com.abrah.nightmare.ui.PopExpandContainer(
                    intent = intent,
                    onFinish = {
                        finish()
                        with(com.abrah.nightmare.ui.PopOrigin) { disableWindowTransitions() }
                    },
                ) { requestClose ->
                closeHandler = requestClose
                BackHandler {
                    val wv = webView
                    if (wv != null) {
                        wv.evaluateJavascript("window.__nmHandleBack ? window.__nmHandleBack() : false") { res ->
                            if (res != "true") {
                                requestClose()
                            }
                        }
                    } else {
                        requestClose()
                    }
                }
                SideEffect {
                    val insetsCtrl = WindowInsetsControllerCompat(window, window.decorView)
                    insetsCtrl.isAppearanceLightStatusBars = !isDark
                    insetsCtrl.isAppearanceLightNavigationBars = !isDark
                }
                val bgColor = if (isDark) Color(0xFF0F0E15) else Color(0xFFF2F0F7)
                val headerSurfaceColor = if (isDark) Color(0xFF1A1824) else Color(0xFFFFFFFF)
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(bgColor)
                        .navigationBarsPadding()
                        .imePadding(),
                ) {
                    // Status bar strip seamlessly matches the top header bar
                    Spacer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(headerSurfaceColor)
                            .windowInsetsTopHeight(WindowInsets.statusBars),
                    )
                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                alpha = 0f
                                overScrollMode = View.OVER_SCROLL_NEVER
                                isVerticalScrollBarEnabled = false
                                isHorizontalScrollBarEnabled = false
                                setBackgroundColor(
                                    android.graphics.Color.parseColor(if (isDark) "#0F0E15" else "#F2F0F7"),
                                )
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.setSupportZoom(false)
                                settings.builtInZoomControls = false
                                settings.displayZoomControls = false
                                addJavascriptInterface(MangaBridge(), "MangaHost")
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView, url: String) {
                                        val js = buildString {
                                            append("try{")
                                            append("if(window.__nmSetTheme)window.__nmSetTheme(").append(isDark).append(");")
                                            append("if(window.__nmSyncCanvasSize)window.__nmSyncCanvasSize(")
                                            append(syncW).append(",").append(syncH).append(");")
                                            append("if(window.__nmHydrateFromHost)window.__nmHydrateFromHost();")
                                            append("}catch(e){}")
                                        }
                                        view.evaluateJavascript(js) {
                                            view.post {
                                                view.animate().alpha(1f).setDuration(140L).start()
                                            }
                                        }
                                    }
                                }
                                loadUrl("file:///android_asset/manga_studio/index.html")
                                webView = this
                            }
                        },
                    )
                }
            }
            }
        }
    }

    override fun onDestroy() {
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    private fun evalJs(js: String) {
        runOnUiThread {
            webView?.evaluateJavascript(js, null)
        }
    }

    private fun handleRefImagePicked(uri: Uri) {
        lifecycleScope.launch(Dispatchers.IO) {
            val dataUrl = encodeUriToDataUrl(uri, maxSide = 960, quality = 80)
            if (dataUrl != null) {
                val quoted = JSONObject.quote(dataUrl)
                evalJs("try{if(window.__nmOnRefImage)window.__nmOnRefImage($quoted);}catch(e){}")
            } else {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MangaStudioActivity, "无法读取参考底图", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun handlePageImagePicked(pageId: String, uri: Uri) {
        lifecycleScope.launch(Dispatchers.IO) {
            val safeId = pageId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val dst = File(pageImagesDir, "$safeId.jpg")
            val thumb = runCatching {
                val bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    ?: return@runCatching null
                try {
                    FileOutputStream(dst).use { out ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
                    }
                    encodeBitmapToDataUrl(bmp, maxSide = 200, quality = 75)
                } finally {
                    bmp.recycle()
                }
            }.getOrNull()
            if (thumb != null) {
                evalJs(
                    "try{if(window.__nmOnPageImageLinked)window.__nmOnPageImageLinked(${JSONObject.quote(pageId)},${JSONObject.quote(thumb)});}catch(e){}",
                )
            } else {
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@MangaStudioActivity, "关联成图失败", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun encodeUriToDataUrl(uri: Uri, maxSide: Int, quality: Int): String? = runCatching {
        val bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            ?: return@runCatching null
        try {
            encodeBitmapToDataUrl(bmp, maxSide, quality)
        } finally {
            bmp.recycle()
        }
    }.getOrNull()

    private fun encodeBitmapToDataUrl(src: Bitmap, maxSide: Int, quality: Int): String {
        val longest = maxOf(src.width, src.height)
        val scaled = if (longest > maxSide) {
            val ratio = maxSide.toFloat() / longest.toFloat()
            Bitmap.createScaledBitmap(
                src,
                (src.width * ratio).toInt().coerceAtLeast(1),
                (src.height * ratio).toInt().coerceAtLeast(1),
                true,
            )
        } else {
            src
        }
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        if (scaled !== src) scaled.recycle()
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        return "data:image/jpeg;base64,$b64"
    }

    private fun runAiStoryboardCall(
        story: String,
        useChars: Boolean,
        charsJson: String,
        width: Int,
        height: Int,
    ) {
        lifecycleScope.launch(Dispatchers.IO) {
            val baseUrl = SharedApiPrefs.getBaseUrl(applicationContext)
            val apiKey = SharedApiPrefs.getApiKey(applicationContext)
            val modelId = SharedApiPrefs.getMangaModel(applicationContext)

            if (baseUrl.isBlank()) {
                notifyAiResult(false, "请先填写自定义 API Base URL")
                return@launch
            }
            if (modelId.isBlank()) {
                notifyAiResult(false, "请先获取并选择 AI 分镜模型")
                return@launch
            }

            try {
                val url = SharedApiPrefs.joinUrl(baseUrl, "/chat/completions")
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15_000
                    readTimeout = 120_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    setRequestProperty("Accept", "application/json")
                    if (apiKey.isNotBlank()) {
                        setRequestProperty("Authorization", "Bearer $apiKey")
                    }
                }

                val charContext = if (useChars && charsJson.isNotBlank() && charsJson != "[]") {
                    "\n项目角色表（请将相关角色外貌特征融入对应分镜描述）：$charsJson"
                } else {
                    ""
                }

                val systemPrompt = """
你是专业的日漫分镜编剧与 MOSS-Image 排版助手。
根据用户的单页剧情，在画布尺寸 ${width}x${height}（像素，原点在左上角）内规划 3~5 个漫画分镜格（panel），并按剧情搭配对话气泡（bubble）、旁白（text）或拟声词（sfx）。
严格输出一个纯 JSON 数组，不要包含 markdown 代码块或任何多余解释。每个元素格式如下：
{"type":"panel"|"bubble"|"text"|"sfx","x":整数,"y":整数,"w":整数,"h":整数,"tags":["可选镜头或气泡标签"],"caption":"画面描述或台词文案"}
要求：
1. 所有 x,y,w,h 为 16 的倍数，且 0 <= x, 0 <= y, x+w <= $width, y+h <= $height，w >= 96, h >= 64。
2. 分镜格之间留 16~32px 间距且尽量不重叠；气泡/文字/拟声放在对应分镜格内部的合适角落。
3. caption 使用自然流畅的中文描述（分镜写构图、人物动作、光影氛围；气泡直接写台词）。
                """.trimIndent()

                val userPrompt = "本页剧情：${story.trim()}$charContext\n请直接输出纯 JSON 数组："

                val reqBody = JSONObject().apply {
                    put("model", modelId)
                    put("temperature", 0.7)
                    put(
                        "messages",
                        JSONArray().apply {
                            put(JSONObject().put("role", "system").put("content", systemPrompt))
                            put(JSONObject().put("role", "user").put("content", userPrompt))
                        },
                    )
                }.toString()

                conn.outputStream.use { it.write(reqBody.toByteArray(Charsets.UTF_8)) }

                val code: Int
                val respText: String
                try {
                    code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    respText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                } finally {
                    conn.disconnect()
                }

                if (code !in 200..299) {
                    notifyAiResult(false, "API 请求失败（HTTP $code）：${respText.take(160)}")
                    return@launch
                }

                val root = JSONObject(respText)
                val choices = root.optJSONArray("choices")
                val rawContent = choices?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.trim()
                    .orEmpty()

                if (rawContent.isEmpty()) {
                    notifyAiResult(false, "模型返回内容为空，请重试")
                    return@launch
                }

                val cleaned = extractJsonArray(rawContent)
                val parsed = JSONArray(cleaned)
                val sanitized = JSONArray()

                fun snap16(v: Int): Int = ((v + 8) / 16) * 16

                for (i in 0 until parsed.length()) {
                    val o = parsed.optJSONObject(i) ?: continue
                    val type = when (o.optString("type").lowercase()) {
                        "panel", "bubble", "text", "sfx" -> o.optString("type").lowercase()
                        else -> "panel"
                    }
                    val rawW = snap16(o.optInt("w", 320)).coerceIn(96, width)
                    val rawH = snap16(o.optInt("h", 240)).coerceIn(64, height)
                    val rawX = snap16(o.optInt("x", 32)).coerceIn(0, (width - rawW).coerceAtLeast(0))
                    val rawY = snap16(o.optInt("y", 32)).coerceIn(0, (height - rawH).coerceAtLeast(0))
                    val caption = o.optString("caption").trim()
                    val tagsArr = o.optJSONArray("tags") ?: JSONArray()

                    sanitized.put(
                        JSONObject().apply {
                            put("type", type)
                            put("x", rawX)
                            put("y", rawY)
                            put("w", rawW)
                            put("h", rawH)
                            put("tags", tagsArr)
                            put("caption", caption)
                        },
                    )
                }

                if (sanitized.length() == 0) {
                    notifyAiResult(false, "未解析出有效分镜元素，请重试或换用更强模型")
                } else {
                    notifyAiResult(true, sanitized.toString())
                }
            } catch (t: Throwable) {
                notifyAiResult(false, "生成分镜失败：${t.message ?: t.javaClass.simpleName}")
            }
        }
    }

    private fun extractJsonArray(raw: String): String {
        val noThink = raw.replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "").trim()
        val start = noThink.indexOf('[')
        val end = noThink.lastIndexOf(']')
        if (start >= 0 && end > start) {
            return noThink.substring(start, end + 1)
        }
        throw IOException("模型输出未包含合法 JSON 分镜数组")
    }

    private fun notifyAiResult(ok: Boolean, payload: String) {
        evalJs(
            "try{if(window.__nmOnAiStoryboard)window.__nmOnAiStoryboard($ok,${JSONObject.quote(payload)});}catch(e){}",
        )
    }

    private fun doExportZip(projectName: String, pagesJson: String) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val pages = JSONArray(pagesJson)
                if (pages.length() == 0) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(this@MangaStudioActivity, "没有可导出的页面", Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }
                val shareDir = File(cacheDir, "share").apply { mkdirs() }
                val safeName = projectName.trim().ifBlank { "manga_project" }
                    .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                val zipFile = File(shareDir, "${safeName}_${System.currentTimeMillis() / 1000}.zip")

                ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
                    for (i in 0 until pages.length()) {
                        val p = pages.optJSONObject(i) ?: continue
                        val pageId = p.optString("id")
                        val title = p.optString("title", "page_${i + 1}")
                            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                        val prefix = String.format("%02d_%s", i + 1, title)

                        val compiled = p.optString("compiledJson")
                        if (compiled.isNotBlank()) {
                            zos.putNextEntry(ZipEntry("$prefix.json"))
                            zos.write(compiled.toByteArray(Charsets.UTF_8))
                            zos.closeEntry()
                        }

                        val safeId = pageId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                        val imgFile = File(pageImagesDir, "$safeId.jpg")
                        if (imgFile.exists()) {
                            zos.putNextEntry(ZipEntry("$prefix.jpg"))
                            FileInputStream(imgFile).use { it.copyTo(zos) }
                            zos.closeEntry()
                        }
                    }
                }

                val uri = FileProvider.getUriForFile(
                    this@MangaStudioActivity,
                    "${packageName}.share",
                    zipFile,
                )
                withContext(Dispatchers.Main) {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/zip"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, "$safeName.zip")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(shareIntent, "导出漫画 ZIP 包"))
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@MangaStudioActivity,
                        "导出 ZIP 失败：${t.message ?: t.javaClass.simpleName}",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    private inner class MangaBridge {

        @JavascriptInterface
        fun close() {
            runOnUiThread { closeHandler?.invoke() ?: finish() }
        }

        @JavascriptInterface
        fun sendToWorkbench(compiledJson: String) {
            runOnUiThread {
                val res = Intent().apply {
                    putExtra(EXTRA_PROMPT, compiledJson)
                }
                setResult(Activity.RESULT_OK, res)
                closeHandler?.invoke() ?: finish()
            }
        }

        @JavascriptInterface
        fun copyText(text: String) {
            runOnUiThread {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("MOSS Layout Prompt", text))
                Toast.makeText(this@MangaStudioActivity, "已复制编译后的 MOSS 提示词", Toast.LENGTH_SHORT).show()
            }
        }

        @JavascriptInterface
        fun loadState(): String = runCatching {
            if (stateFile.exists()) stateFile.readText(Charsets.UTF_8) else ""
        }.getOrDefault("")

        @JavascriptInterface
        fun saveState(json: String) {
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching { stateFile.writeText(json, Charsets.UTF_8) }
            }
        }

        /** ⭐ 2026-12-20: the studio starts blank — drop any saved content and page images. */
        @JavascriptInterface
        fun clearState() {
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching { if (stateFile.exists()) stateFile.delete() }
                runCatching { pageImagesDir.listFiles()?.forEach { it.delete() } }
            }
        }

        @JavascriptInterface
        fun getApiConfig(): String {
            return JSONObject().apply {
                put("baseUrl", SharedApiPrefs.getBaseUrl(applicationContext))
                put("apiKey", SharedApiPrefs.getApiKey(applicationContext))
                put("modelId", SharedApiPrefs.getMangaModel(applicationContext))
            }.toString()
        }

        @JavascriptInterface
        fun saveApiConfig(baseUrl: String, apiKey: String, modelId: String) {
            SharedApiPrefs.saveMangaConfig(applicationContext, baseUrl, apiKey, modelId)
        }

        @JavascriptInterface
        fun fetchApiModels(baseUrl: String, apiKey: String) {
            SharedApiPrefs.saveSharedCredentials(applicationContext, baseUrl, apiKey)
            lifecycleScope.launch {
                val res = SharedApiPrefs.fetchModels(baseUrl, apiKey)
                res.onSuccess { list ->
                    val arr = JSONArray(list).toString()
                    evalJs("try{if(window.__nmOnModelsFetched)window.__nmOnModelsFetched(true,${JSONObject.quote(arr)});}catch(e){}")
                }.onFailure { err ->
                    val msg = err.message ?: "获取模型列表失败"
                    evalJs("try{if(window.__nmOnModelsFetched)window.__nmOnModelsFetched(false,${JSONObject.quote(msg)});}catch(e){}")
                }
            }
        }

        @JavascriptInterface
        fun generateStoryboard(story: String, useChars: Boolean, charsJson: String, width: Int, height: Int) {
            runAiStoryboardCall(story, useChars, charsJson, width, height)
        }

        @JavascriptInterface
        fun pickRefImage() {
            runOnUiThread { refImagePicker.launch("image/*") }
        }

        @JavascriptInterface
        fun pickPageImage(pageId: String) {
            runOnUiThread {
                pendingPageImageId = pageId
                pageImagePicker.launch("image/*")
            }
        }

        @JavascriptInterface
        fun unlinkPageImage(pageId: String) {
            lifecycleScope.launch(Dispatchers.IO) {
                val safeId = pageId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                runCatching { File(pageImagesDir, "$safeId.jpg").delete() }
            }
        }

        @JavascriptInterface
        fun exportZip(projectName: String, pagesJson: String) {
            doExportZip(projectName, pagesJson)
        }
    }
}
