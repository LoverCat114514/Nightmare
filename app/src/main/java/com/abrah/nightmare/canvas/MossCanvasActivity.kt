package com.abrah.nightmare.canvas

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.abrah.nightmare.R

/**
 * The MOSS layout canvas, INSIDE the app (user ask 2026-11-04): a fullscreen
 * WebView over the single-file editor, with a one-method JS bridge. "写回提示词"
 * in the page hands the COMPILED prompt through [Bridge.saveDraft]; the result
 * goes back to the inspector's ActivityResultLauncher, which writes it into the
 * prompt node wired to the sampler that opened this screen. The
 * browser-then-copy-paste loop is gone.
 *
 * ⚠ The editor persists its draft in localStorage, which the WebView keeps on
 * DISK — so a killed app replayed yesterday's words AND boxes into a canvas the
 * user meant to start fresh (user ask 2026-11-10). fix35x tried clearing the
 * origin once per process, but it did not survive contact with reality: ROMs
 * tear down the task without killing the process (the once-flag then skips the
 * clear), and WebStorage.deleteOrigin is an async REQUEST whose ordering
 * against the page's own restoreState() is not guaranteed. fix35y therefore
 * moves the draft to sessionStorage by REWRITING the page on load
 * ([shouldInterceptRequest] swaps localStorage→sessionStorage; the asset file
 * itself stays untouched, so external package merges cannot lose this):
 * sessionStorage belongs to the WebView INSTANCE — every open of this screen
 * starts EMPTY, no matter how the process got there, while the draft still
 * survives within one open session (backgrounding and coming back included).
 * The bridge adds a return path, it does not change the editor.
 *
 * ⚠ No draft is parsed here. The page compiles; this Activity only carries the
 * compiled string back. Size hints come in as extras and are injected into the
 * page, which knows how to apply them (`__nmSetSize`).
 */
class MossCanvasActivity : ComponentActivity() {

    companion object {
        const val EXTRA_SAMPLER = "sampler_id"
        const val EXTRA_WIDTH = "sampler_width"
        const val EXTRA_HEIGHT = "sampler_height"
        const val EXTRA_DRAFT = "compiled_draft"

        /**
         * ⭐ GitHub #159 (MOSS Inpaint): the photo the layout boxes are drawn on, as a URI
         * (never the base64 itself — a 1024 px PNG is ~1.4 MB and would blow the Binder
         * transaction limit). The page is handed the data URL over `evaluateJavascript`,
         * which has no such cap. Null or absent = no backdrop, the dark grid stays.
         */
        const val EXTRA_BACKDROP = "backdrop_uri"

        /**
         * ⭐⭐⭐ (2026-12-05) A layout that is ALREADY a layout: the reverse
         * prompt hands one over, and the canvas opens with it on the sheet.
         * The page judges it the way the compiler does (a JSON object with an
         * "items" array), so a plain prompt never lands here.
         */
        const val EXTRA_INITIAL_DRAFT = "initial_draft"

        /**
         * ⭐⭐⭐ (2026-12-05) The photo the boxes are drawn over — the REVERSE
         * prompt's own picture, as a file in the cache. ⚠ Only a file inside
         * [android.content.Context.getCacheDir] is accepted: an extra is a
         * plain string, so an outside path would let the page read whatever
         * the app can read. The file is read here and handed over as a data
         * URL (the WebView has no file access of its own).
         */
        const val EXTRA_REF_IMAGE_PATH = "ref_image_path"
    }

    private lateinit var web: WebView
    // Typed size reported live by the page (Nightmare.setSize). -1 = no report
    // yet; saveDraft then falls back to the size the page passes with the draft.
    private var sizeW = -1
    private var sizeH = -1

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_moss_canvas)
        hideSystemBars()

        web = findViewById(R.id.moss_canvas_web)
        web.setBackgroundColor(android.graphics.Color.parseColor("#F2F0F7"))
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.addJavascriptInterface(Bridge(), "Nightmare")
        web.webViewClient = object : WebViewClient() {
            // ⭐ fix35y: serve the editor with localStorage rewritten to sessionStorage, so the draft
            // lives only as long as THIS WebView instance — every open of the canvas starts empty
            // (process cold or warm alike), and nothing persists on disk to come back later. The
            // page uses localStorage for exactly one key ("mossDraft"), so the blanket swap is safe.
            override fun shouldInterceptRequest(
                view: WebView,
                request: android.webkit.WebResourceRequest,
            ): android.webkit.WebResourceResponse? {
                if (request.url.toString() != "file:///android_asset/moss_canvas/index.html") return null
                return runCatching {
                    val html = assets.open("moss_canvas/index.html").use { it.readBytes() }
                        .toString(Charsets.UTF_8)
                    android.webkit.WebResourceResponse(
                        "text/html", "utf-8", java.io.ByteArrayInputStream(html.toByteArray(Charsets.UTF_8))
                    )
                }.getOrNull()
            }
            override fun onPageFinished(view: WebView, url: String) {
                // Size hint: the sampler's current width/height widgets, so the
                // canvas opens already matched to what will be generated. The
                // page's own __nmSetSize guards its types.
                val w = intent.getStringExtra(EXTRA_WIDTH)?.filter { it.isDigit() }.orEmpty()
                val h = intent.getStringExtra(EXTRA_HEIGHT)?.filter { it.isDigit() }.orEmpty()
                val js = "try{__nmSetSize(" +
                    (if (w.isEmpty()) "null" else w) + "," +
                    (if (h.isEmpty()) "null" else h) + ")}catch(e){}"
                view.evaluateJavascript(js, null)
                // ⭐ GitHub #159 (MOSS Inpaint): hand the photo over as a data URL so the
                // boxes are drawn on it. Read on the UI thread (the data URL is a large
                // string and must not be built on the WebView thread), then the JS below
                // runs it on the page. No URI → the page keeps its dark grid.
                val backdropUri = intent.getStringExtra(EXTRA_BACKDROP)
                if (!backdropUri.isNullOrBlank()) {
                    val dataUrl = com.abrah.nightmare.newui.core.uriToDataUrl(this@MossCanvasActivity, android.net.Uri.parse(backdropUri))
                    if (dataUrl != null) {
                        val safe = dataUrl.replace("\\", "\\\\").replace("\"", "\\\"")
                        view.post { view.evaluateJavascript("try{__nmSetBackdrop(\"" + safe + "\")}catch(e){}", null) }
                    }
                }
                // ⭐⭐⭐ (2026-12-05) A layout that is already a layout: load it
                // onto the sheet. The draft travels as a JSON string, so it is
                // quoted for JS (the page reads it back with JSON.parse).
                val initial = intent.getStringExtra(EXTRA_INITIAL_DRAFT)
                if (!initial.isNullOrBlank()) {
                    val quoted = org.json.JSONObject.quote(initial)
                    view.post { view.evaluateJavascript("try{__nmLoadDraft(" + quoted + ")}catch(e){}", null) }
                }
                // ⭐⭐⭐ (2026-12-05) The reverse prompt's own picture, as the
                // underlay the boxes are drawn over. ⚠ Only a file inside the
                // cache dir is read — an extra is a plain string, so an outside
                // path would let the page see whatever the app can see.
                val refPath = intent.getStringExtra(EXTRA_REF_IMAGE_PATH)
                if (!refPath.isNullOrBlank()) {
                    val cacheDir = cacheDir?.canonicalPath
                    val file = java.io.File(refPath).canonicalFile
                    val inside = cacheDir != null && file.path.startsWith(cacheDir + java.io.File.separator)
                    if (inside && file.exists()) {
                        // The file is a picture and may be big: read it off the
                        // UI thread and hand it over when it is ready.
                        Thread {
                            val dataUrl = runCatching {
                                val mime = android.webkit.MimeTypeMap.getSingleton()
                                    .getMimeTypeFromExtension(file.extension.lowercase()) ?: "image/jpeg"
                                val b64 = android.util.Base64.encodeToString(file.readBytes(), android.util.Base64.NO_WRAP)
                                "data:$mime;base64,$b64"
                            }.getOrNull()
                            if (dataUrl != null) {
                                val safe = dataUrl.replace("\\", "\\\\").replace("\"", "\\\"")
                                view.post {
                                    view.evaluateJavascript("try{__nmSetRefImage(\"" + safe + "\")}catch(e){}", null)
                                }
                            }
                        }.start()
                    }
                }
            }
        }
        // ⭐ [2026-11-25] moss_clear_on_restart removed entirely — the legacy disk sweep
        // for old sessionStorage state is gone too; the canvas draft now always persists.
        web.loadUrl("file:///android_asset/moss_canvas/index.html")
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.hide(WindowInsetsCompat.Type.systemBars())
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    /**
     * The one bridge method. Runs on a WebView thread — setResult/finish are
     * marshalled to the UI thread. A cancel (back gesture) finishes with no
     * result and nothing is written.
     *
     * ⭐ (2026-11-04 fix) The draft's canvas size rides home beside the compiled
     * prompt: the inspector writes it back to the sampler's own width/height, so
     * the canvas and the sampler's widgets no longer drift apart.
     */
    private inner class Bridge {
        @JavascriptInterface
        fun close() = runOnUiThread { finish() }

        @JavascriptInterface
        fun setSize(w: Int, h: Int) = runOnUiThread { sizeW = w; sizeH = h }

        @JavascriptInterface
        fun saveDraft(compiled: String, width: Int, height: Int) {
            runOnUiThread {
                // Prefer the live-typed size (kept current by setSize) over the
                // value captured when the draft was compiled, so edits made
                // after compiling still land back on the sampler widgets.
                val w = if (sizeW > 0) sizeW else width
                val h = if (sizeH > 0) sizeH else height
                val data = Intent()
                    .putExtra(EXTRA_DRAFT, compiled)
                    .putExtra(EXTRA_WIDTH, w)
                    .putExtra(EXTRA_HEIGHT, h)
                setResult(RESULT_OK, data)
                finish()
            }
        }
    }
}
