package com.abrah.nightmare.newui.core

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File

/**
 * ⭐⭐ fix34 (2026-11-06) — one finished picture of this session.
 *
 * The decoded bitmap plus the meta the strip shows. Promoted from a
 * file-private class in `NewUiPanel.kt` to a real type in `core`, because the
 * cards now take it as a **parameter** instead of reading a file-level
 * `AtomicReference` (`LAST_SHOT`) plus a hand-rolled `LAST_SHOT_VERSION`
 * counter. That pair was an observable whose correctness depended on every
 * writer remembering to bump the version — one missed bump and the frame
 * showed a stale picture forever, with no way to tell from the code.
 *
 * [key] is the strip's `LazyRow` identity. `LazyRow` keyed by position
 * re-composes every thumbnail whenever one is inserted at the head, and a new
 * shot always is; keyed by identity, only the new one composes. ⚠ The path
 * alone is NOT unique: a raw render and its post-processed product are two
 * [Shot]s over the SAME engine file, and keying both by `file.absolutePath`
 * crashed the strip with "Key … was already used" (reported 2026-12-20). The
 * key is the path plus a serial that is fixed at construction, so it stays
 * stable across recompositions.
 *
 * [meta] holds the serialized JSON parameters of this generation so it can be
 * injected into the PNG tEXt metadata when saving and extracted upon import.
 */
class Shot(
    val bitmap: ImageBitmap,
    val ms: Long,
    val seed: Long,
    val file: File,
    val meta: String? = null,
    /**
     * ⭐ fix35g — the post-processing chain that produced [bitmap], as flags.
     * The on-screen bitmap is post-processed but [file] is the RAW render, so
     * the gallery save used to lose every toggle. The save path re-applies this
     * chain to the raw file; [com.abrah.nightmare.newui.core.saveShot] receives
     * it via its `post` lambda.
     */
    val postColor: Boolean = false,
    val postAdj: Boolean = false,
    val postUps4x: Boolean = false,
    val postUps2x: Boolean = false,
    /**
     * ⭐ 2026-12-17 (#28): the real model-upscaled PNG behind [bitmap], when a
     * post upscale ran. [file] stays the RAW render (Results and the original
     * page depend on that); saving the processed page streams THIS instead of
     * re-running a bilinear resize or the model. Null for colour-only posts.
     */
    val processedFile: File? = null,
    /**
     * ⭐ fix35p — the picture the run STARTED from, when it differs from the
     * render: an upscale engine outputs the ENLARGED picture, so [file] is
     * already the ×N result and a pager page named 原图 showing [file] would
     * be a lie (both pages showed the enlarged copy — reported 2026-11-09).
     * The pager's original page decodes THIS when set; null keeps [file].
     */
    val sourceFile: File? = null,
) {
    private val serial: Long = nextSerial.getAndIncrement()

    val key: String get() = "${file.absolutePath}#$serial"

    private companion object {
        private val nextSerial = java.util.concurrent.atomic.AtomicLong(0L)
    }

    /**
     * ⭐ fix35h — whether ANY post tool touched [bitmap]. The workbench pager
     * then offers two pages: the RAW render and the post-processed picture.
     * [file] is always the raw render — the engine writes it once and never
     * rewrites it — so the original needs no extra storage.
     *
     * ⭐ 2026-12-18: the upscale FLOW also sets [sourceFile] (the picture the
     * run started from) while every post flag stays false — the engine already
     * enlarged [file]. Without [sourceFile] here the pager rendered as a SINGLE
     * page, so the un-upscaled picture never appeared and could not be saved.
     */
    val hasPost: Boolean
        get() = postColor || postAdj || postUps4x || postUps2x || processedFile != null || sourceFile != null

    /**
     * ⭐ fix35h — the raw render, decoded lazily on first page swipe so an
     * upscaled x8 session never holds two giant bitmaps from the start.
     * ⭐ fix35p — an upscale run's original is the SOURCE picture
     * ([sourceFile]), not [file] (the engine's already-enlarged output).
     */
    val rawBitmap: ImageBitmap by lazy {
        val bmp = android.graphics.BitmapFactory.decodeFile((sourceFile ?: file).absolutePath)
            ?: bitmap.asAndroidBitmap()
        bmp.asImageBitmap()
    }

    /**
     * ⭐ Cached 256 px thumbnail for the 84 dp history strip.
     * Evaluated lazily once on demand, avoiding main-thread bitmap scaling during list scroll.
     */
    val thumbnail: ImageBitmap by lazy { bitmap.thumb(256) }
}

/**
 * ⭐ fix33/fix34: a downscaled copy for the 84 dp history strip.
 */
fun ImageBitmap.thumb(maxPx: Int): ImageBitmap {
    val src = asAndroidBitmap()
    val long = maxOf(src.width, src.height)
    if (long <= maxPx) return this
    val scale = maxPx.toFloat() / long
    val w = (src.width * scale).toInt().coerceAtLeast(1)
    val h = (src.height * scale).toInt().coerceAtLeast(1)
    val scaled = android.graphics.Bitmap.createScaledBitmap(src, w, h, true)
    return scaled.asImageBitmap()
}
