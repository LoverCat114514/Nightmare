package com.abrah.nightmare.newui.card

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abrah.nightmare.R
import com.abrah.nightmare.newui.core.PngMetadata
import com.abrah.nightmare.newui.core.RunController
import com.abrah.nightmare.newui.core.Shot
import com.abrah.nightmare.newui.core.WbParams
import com.abrah.nightmare.newui.theme.Nm
import com.abrah.nightmare.ui.SaveIcon

/**
 * ⭐ fix35q: PNG/JPEG dimensions, header-only (`inJustDecodeBounds`) — no
 * pixel decode, so asking for the original's size never defeats the lazy
 * bitmap load. Null when the file cannot be read.
 */
private fun imageDimensions(path: String): Pair<Int, Int>? = runCatching {
    val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(path, opts)
    if (opts.outWidth > 0 && opts.outHeight > 0) opts.outWidth to opts.outHeight else null
}.getOrNull()

/**
 * ⭐ Sleek vector play/generate icon for the primary action button.
 */
val GeneratePlayIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "GeneratePlay",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).run {
        addPath(
            pathData = PathParser().parsePathString("M8 5v14l11-7z").toNodes(),
            fill = SolidColor(Color.White),
        )
        build()
    }
}

/**
 * ⭐⭐ fix34 (2026-11-06) — Card 1: the result.
 *
 * The square frame (the finished shot or the empty hint), the progress bar and
 * cancel while the engine runs, the load/save row, the img2img source line, and
 * this session's history strip.
 */
@Composable
fun ResultCard(
    ctx: Context,
    phase: RunController.Phase,
    shot: Shot?,
    history: List<Shot>,
    srcName: String,
    mode: String,
    statusText: String,
    modelLabel: String,
    /**
     * ⭐ The NEWUI video-model id the flow will run ([WbParams.videoModel]), so
     * the status line names the model that was actually picked. It used to say
     * "Wan 2.2 Turbo" whatever had been chosen (the user, 2026-12-08).
     */
    videoModel: String = "",
    /**
     * ⭐⭐ 2026-12-18 (bug ②): the 超分放大 mode's picked upscaler ([WbParams.pUpsModel]),
     * so the run strip names the model the chooser chose — not a fixed "4x 独立模型".
     */
    upscaleModel: String = "",
    /**
     * ⭐ This model maps several GB of graphs onto the NPU before its first step
     * (a `lowram` + `fixedCanvas` QNN model: SDXL, Anima Turbo). The wait is
     * minutes on a cold start and the backend reports nothing during it, so say
     * so BEFORE the person taps generate instead of leaving them staring at a
     * still screen (荣耀 WIN, 2026-12-08: "五分钟不出图").
     */
    coldStart: Boolean = false,
    onPickSrc: (Uri?, String) -> Unit,
    /** ⭐ fix35q: carries the workbench pager's page — true = the 原图 page was showing. */
    onSave: (original: Boolean) -> Unit,
    onSaveWorkflow: (() -> Unit)? = null,
    onImportImageParams: ((Uri) -> Unit)? = null,
    onRun: () -> Unit,
    onCancel: () -> Unit,
    /** ⭐⭐ 条目 16：HTP 与运行位置两张小卡片，放在显示模型的卡片与生成按钮之间。 */
    runCards: RunCards? = null,
) {
    NmCard {
        // ── The status line (isolated recomposition) ──────────────────────
        GenerationStatusHeader(phase = phase, statusText = statusText)
        // ── The square frame ───────────────────────────────────────────────
        // Fixed 1:1 ratio box with smooth crossfade on new render arrival.
        // Causes zero layout re-measurement because container dimensions are strictly invariant.
        // ⭐ fix35h: full-screen viewer state — tap the picture to open it big.
        // ⭐ fix35q: now an Int (-1 = closed) so the fullscreen viewer OPENS on
        // the page the workbench pager was showing, and its swipes mirror back.
        var viewerPage by remember { mutableIntStateOf(-1) }
        // ⭐ fix35q: which workbench page is showing, mirrored up so the save
        // button can honour it (save what the user SEES: 原图 ⇄ 成品).
        var resultPage by remember { mutableIntStateOf(0) }

        Box(
            Modifier.fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Nm.canvas)
                .border(1.dp, Nm.line, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(
                targetState = shot,
                animationSpec = tween(240),
                label = "resultCrossfade",
            ) { curShot ->
                if (curShot == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            stringResource(R.string.newui_results),
                            color = Nm.sub,
                        )
                    }
                } else if (curShot.file.name.endsWith(".mp4", ignoreCase = true)) {
                    com.abrah.nightmare.ui.ClipPlayer(
                        path = curShot.file.absolutePath,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else if (curShot.hasPost) {
                    // ⭐ fix35h: two pages — the RAW render ⇄ the post-processed
                    // picture — swiped exactly like the canvas fullscreen viewer
                    // (CanvasScreen's Received ⇄ Made pager). The raw bitmap is
                    // decoded lazily on the first swipe, never up front.
                    // ⭐ fix35q: starts on [resultPage] (what was showing before
                    // a new render replaced the shot) and mirrors swipes back
                    // into it — the save button saves what the user SEES.
                    val pager = rememberPagerState(
                        pageCount = { 2 },
                        initialPage = resultPage,
                    )
                    LaunchedEffect(pager) {
                        snapshotFlow { pager.currentPage }.collect { resultPage = it }
                    }
                    HorizontalPager(
                        state = pager,
                        modifier = Modifier.fillMaxSize(),
                    ) { page ->
                        Image(
                            bitmap = if (page == 0) curShot.rawBitmap else curShot.bitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) { viewerPage = pager.currentPage },
                        )
                    }
                    // ⭐ Page dots: with two nearly identical pictures the only
                    // tell is the position, so the dots carry it.
                    // ⭐ fix35i: page LABELS above the dots — with an x8 upscale
                    // the two pages look IDENTICAL inside a Fit frame (same
                    // picture, one is just smoother), so each page names itself.
                    // The multiplier is only computed while the processed page
                    // is shown, where the raw bitmap is already on screen —
                    // asking on page 0 would decode the raw render and defeat
                    // the lazy load.
                    // ⭐ fix35q: labels carry each page's pixel dimensions — the
                    // only way to tell a ×N result from its source at a glance.
                    // The original's size comes from the file header (no pixel
                    // decode), the processed one from the in-memory bitmap.
                    val origDims = remember(curShot.key) {
                        imageDimensions((curShot.sourceFile ?: curShot.file).absolutePath)
                    }
                    val procDims = remember(curShot.key) {
                        val b = curShot.bitmap.asAndroidBitmap()
                        b.width to b.height
                    }
                    val mult = if (pager.currentPage == 1) {
                        val rw = curShot.rawBitmap.asAndroidBitmap().width.coerceAtLeast(1)
                        val pw = curShot.bitmap.asAndroidBitmap().width
                        val m = (pw.toFloat() / rw * 10).toInt() / 10.0
                        m.takeIf { it > 1.0 }
                    } else null
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 28.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PageLabel(
                            origDims?.let { "原图 ${it.first}×${it.second}" } ?: "原图",
                            pager.currentPage == 0,
                        )
                        PageLabel(
                            (mult?.let { "放大 ×" + if (it == it.toInt().toDouble()) "${it.toInt()}" else "$it" }
                                ?: "成品") + " ${procDims.first}×${procDims.second}",
                            pager.currentPage == 1,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        repeat(2) { i ->
                            Box(
                                Modifier
                                    .size(7.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (pager.currentPage == i) Nm.pri
                                        else Nm.sub.copy(alpha = 0.35f),
                                    ),
                            )
                        }
                    }
                } else {
                    Image(
                        bitmap = curShot.bitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { viewerPage = 0 },
                    )
                }
            }
        }
        // ⭐ fix35h: the full-screen viewer. Same two-page pager inside, so the
        // swipe continues in fullscreen; tap anywhere to close.
        // ⭐ fix35q: opens on the page that was showing (viewerPage), and the
        // fullscreen pager mirrors its swipes back into [resultPage] so the
        // save button keeps tracking what the user last looked at.
        if (viewerPage >= 0 && shot != null && !shot.file.name.endsWith(".mp4", ignoreCase = true)) {
            val fsShot = shot
            Dialog(
                onDismissRequest = { viewerPage = -1 },
                properties = DialogProperties(usePlatformDefaultWidth = false),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.92f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { viewerPage = -1 },
                ) {
                    if (fsShot.hasPost) {
                        val fsPager = rememberPagerState(
                            pageCount = { 2 },
                            initialPage = viewerPage,
                        )
                        LaunchedEffect(fsPager) {
                            snapshotFlow { fsPager.currentPage }.collect { resultPage = it }
                        }
                        HorizontalPager(state = fsPager, modifier = Modifier.fillMaxSize()) { page ->
                            Image(
                                bitmap = if (page == 0) fsShot.rawBitmap else fsShot.bitmap,
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        // ⭐ fix35q: fullscreen labels carry dimensions too — the big
                        // view is exactly where you compare the two resolutions.
                        val fsOrigDims = remember(fsShot.key) {
                            imageDimensions((fsShot.sourceFile ?: fsShot.file).absolutePath)
                        }
                        val fsProcDims = remember(fsShot.key) {
                            val b = fsShot.bitmap.asAndroidBitmap()
                            b.width to b.height
                        }
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 40.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PageLabel(
                                fsOrigDims?.let { "原图 ${it.first}×${it.second}" } ?: "原图",
                                fsPager.currentPage == 0,
                            )
                            val m = if (fsPager.currentPage == 1) {
                                val rw = fsShot.rawBitmap.asAndroidBitmap().width.coerceAtLeast(1)
                                val pw = fsShot.bitmap.asAndroidBitmap().width
                                (pw.toFloat() / rw * 10).toInt() / 10.0
                            } else null
                            PageLabel(
                                (m?.takeIf { it > 1.0 }
                                    ?.let { "放大 ×" + if (it == it.toInt().toDouble()) "${it.toInt()}" else "$it" }
                                    ?: "成品") + " ${fsProcDims.first}×${fsProcDims.second}",
                                fsPager.currentPage == 1,
                            )
                        }
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 22.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            repeat(2) { i ->
                                Box(
                                    Modifier
                                        .size(8.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            if (fsPager.currentPage == i) Nm.pri
                                            else Color.White.copy(alpha = 0.4f),
                                        ),
                                )
                            }
                        }
                    } else {
                        Image(
                            bitmap = fsShot.bitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }

        // ── Progress + cancel (isolated recomposition) ────────────────────
        GenerationProgressSection(phase = phase, onCancel = onCancel)

        // ── Load source (img2img only) & Save rendered image ───────────────
        // ⭐ fix35h: the stray `onImportImageParams?.invoke(uri)` that used to
        // sit here was the package author's slip — loading an img2img source
        // ALSO fired the import-params flow, so "加载图片" and "导入图参" were
        // wired together. Loading a source loads the source, nothing else.
        val pickSrc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                onPickSrc(uri, queryDisplayName(ctx, uri) ?: "image")
            }
        }
        val pickParamImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) onImportImageParams?.invoke(uri)
        }
        // ⚠ NOT "motion": that flow's picture is picked on its own card
        // ([DriverVideoCard]), beside the driver video it is posed from. It used
        // to be listed here too, so "加载图片" sat above 保存此工作流 with a second
        // load-video control further down — two loaders for one flow, the top one
        // in the wrong place (the user, 2026-12-08).
        val needsSource = mode in setOf(
            WbParams.MODE_IMG2IMG, WbParams.MODE_INPAINT, WbParams.MODE_UPSCALE,
            "face_edit", "animate_portrait", "swap_i2i", "flux_edit", "i2v",
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (needsSource) {
                OutlinedButton(onClick = { pickSrc.launch(arrayOf("image/*")) }) {
                    Text(stringResource(R.string.newui_load))
                }
            }
            Spacer(Modifier.weight(1f))
            // ⭐ fix35q: save what the user SEES — the 原图 page saves the untouched
            // original (upscale runs: the source picture), the 成品 page saves
            // the processed result. A single-page (no-post) shot always saves
            // as-is.
            IconButton(
                onClick = { shot?.let { onSave(it.hasPost && resultPage == 0) } },
                enabled = shot != null,
            ) {
                Icon(
                    SaveIcon,
                    contentDescription = stringResource(R.string.save),
                    tint = if (shot != null) Nm.sub else Nm.sub.copy(alpha = 0.4f),
                )
            }
        }

        // ── ⭐ Dedicated Independent Action Buttons: 保存工作流 & 导入图参 ──────────
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (onSaveWorkflow != null) {
                OutlinedButton(
                    onClick = onSaveWorkflow,
                    modifier = Modifier.weight(1f).height(44.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Nm.priLine),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Nm.priSoft.copy(alpha = 0.45f),
                        contentColor = Nm.pri,
                    ),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(SaveIcon, contentDescription = null, modifier = Modifier.size(16.dp), tint = Nm.pri)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(R.string.save_workflow),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
            }
            if (onImportImageParams != null) {
                OutlinedButton(
                    onClick = { pickParamImage.launch(arrayOf("image/*")) },
                    modifier = Modifier.weight(1f).height(44.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Nm.fld),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Nm.card,
                        contentColor = Nm.ink,
                    ),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(com.abrah.nightmare.ui.FlowsIcon, contentDescription = null, modifier = Modifier.size(16.dp), tint = Nm.ink)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "导入图参",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // ── The source line ────────────────────────────────────────────────
        val sourceLabel = when (mode) {
            WbParams.MODE_INPAINT -> "重绘源图"
            WbParams.MODE_UPSCALE -> "放大原图"
            "face_edit" -> "人脸底图"
            "animate_portrait" -> "人像底图"
            "i2v" -> "视频首帧图"
            "motion" -> "迁移人物图"
            "flux_edit" -> "待编辑图"
            "swap_i2i" -> "图生图源"
            else -> stringResource(R.string.newui_src)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$sourceLabel: ",
                style = MaterialTheme.typography.labelMedium,
                color = Nm.sub,
            )
            Text(
                srcName.ifBlank { stringResource(R.string.newui_src_empty) },
                style = MaterialTheme.typography.labelMedium,
                color = if (srcName.isBlank()) Nm.sub else Nm.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (srcName.isNotBlank()) {
                TextButton(onClick = { onPickSrc(null, "") }) { Text("✕") }
            }
        }

        // ── The history strip ──────────────────────────────────────────────
        if (history.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(history, key = { it.key }) { sh ->
                    Image(
                        bitmap = sh.thumbnail,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(84.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, Nm.pri, RoundedCornerShape(12.dp)),
                    )
                }
            }
        }

        // ── The run strip: time · model ────────────────────────────────────
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Nm.soft2)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "⏱ " + (phase.message.takeIf { !phase.running && phase.error == null } ?: "—"),
                style = MaterialTheme.typography.labelMedium,
                color = Nm.sub,
                modifier = Modifier.weight(1f),
            )
            val modelDesc = when {
                // ⭐⭐ 2026-12-18 (bug ②): name the model the chooser picked, not a fixed string.
                mode == WbParams.MODE_UPSCALE -> "超分模型: " + upscaleModelLabel(upscaleModel)
                mode in setOf("face_edit", "animate_portrait") -> "人像模型: LivePortrait"
                // ⭐ The model that will RUN, named the way the Models tab names
                // it ([videoModelLabel]) — not a fixed "Wan 2.2 Turbo".
                mode == "motion" -> "视频模型: " + videoModelLabel("wan22_fun", mode)
                mode == "t2v14" -> "视频模型: " + videoModelLabel("wan22_14b", mode)
                mode in setOf("t2v", "i2v") -> "视频模型: " + videoModelLabel(videoModel, mode)
                else -> stringResource(R.string.newui_model, modelLabel)
            }
            Text(
                modelDesc,
                style = MaterialTheme.typography.labelMedium,
                color = Nm.sub,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // ── ⭐⭐ 条目 16：HTP 与运行位置两张小卡片，夹在显示模型的卡片与生成按钮之间 ──
        if (runCards != null) {
            RunBarCards(runCards)
        }

        // ── Cold-start heads-up (only while idle; the progress section says it
        //    with a clock once the run is on) ───────────────────────────────
        if (coldStart && !phase.running) {
            Text(
                stringResource(R.string.newui_cold_start_hint),
                style = MaterialTheme.typography.labelSmall,
                color = Nm.sub,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // ── Generate / Cancel ──────────────────────────────────────────────
        Button(
            onClick = if (phase.running) onCancel else onRun,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Nm.pri,
                contentColor = Color.White,
            ),
        ) {
            if (phase.running) {
                Text(
                    stringResource(R.string.cancel_run),
                    fontWeight = FontWeight.ExtraBold,
                    style = MaterialTheme.typography.titleMedium,
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = GeneratePlayIcon,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = Color.White,
                    )
                    Spacer(Modifier.width(8.dp))
                    val actionLabel = when (mode) {
                        WbParams.MODE_UPSCALE -> "开始超分放大"
                        WbParams.MODE_INPAINT -> "开始局部重绘"
                        "face_edit" -> "开始人脸微调"
                        "animate_portrait" -> "开始动态人像"
                        "flux_edit" -> "开始智能编辑"
                        "t2v", "i2v", "t2v14", "motion" -> "开始生成视频"
                        else -> stringResource(R.string.newui_generate)
                    }
                    Text(
                        actionLabel,
                        fontWeight = FontWeight.ExtraBold,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }
}

/** The display name of a picked document, or null when it cannot be read. */
private fun queryDisplayName(ctx: Context, uri: Uri): String? = try {
    ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
    }
} catch (_: Exception) {
    null
}

/**
 * ⭐ fix35i — a pill naming which page of the raw/processed pager is showing.
 * An upscale keeps the PICTURE identical and only the pixels finer, so inside
 * a Fit frame the two pages are indistinguishable without a name.
 */
@Composable
private fun PageLabel(text: String, active: Boolean) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (active) Nm.pri.copy(alpha = 0.85f)
                else Color.Black.copy(alpha = 0.45f),
            )
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            color = if (active) Color.White else Color.White.copy(alpha = 0.75f),
        )
    }
}
/**
 * ⭐ A once-a-second tick, so a multi-minute model load reads as ALIVE rather
 * than frozen. ⚠ The backend sends no progress frame while it maps graphs onto
 * the NPU, so without this the only thing moving is an indeterminate bar.
 */
@Composable
private fun rememberElapsedSeconds(startedAt: Long, active: Boolean): Int {
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(startedAt, active) {
        if (!active || startedAt <= 0L) {
            seconds = 0
            return@LaunchedEffect
        }
        while (true) {
            seconds = ((System.currentTimeMillis() - startedAt) / 1000L).toInt()
            delay(1000L)
        }
    }
    return seconds
}

private fun mmss(seconds: Int): String = "%d:%02d".format(seconds / 60, seconds % 60)

/**
 * ⭐ The 超分放大 mode's model, as the run strip names it: the picked spec's label, or the
 * catalogue name for a slot id — never blank.
 */
private fun upscaleModelLabel(id: String): String {
    val spec = com.abrah.nightmare.UpscalerCatalog.byId(id)
    return spec?.model ?: spec?.label ?: id.ifBlank { "4x 独立模型" }
}

/**
 * ⭐ Isolated status header: only this leaf recomposes on step updates during generation,
 * preventing expensive recomposition of the preview box and entire card hierarchy.
 */
@Composable
private fun GenerationStatusHeader(
    phase: RunController.Phase,
    statusText: String,
) {
    val waited = mmss(rememberElapsedSeconds(phase.startedAt, phase.loading))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (phase.running) {
            CircularProgressIndicator(
                modifier = Modifier.size(13.dp),
                strokeWidth = 2.dp,
                color = Nm.pri,
            )
            val progressText = when {
                // ⭐ A percentage, not "step n/m" — the backend's denominator counts
                // pipeline phases (see RunLogState.step). Prep gets its own word.
                phase.stepLabel != null -> "生成中 ${phase.stepLabel}"
                phase.preparing -> stringResource(R.string.run_preparing) + if (phase.loading) " · $waited" else ""
                phase.message.isNotBlank() -> phase.message
                else -> "正在生成…"
            }
            Text(
                progressText,
                style = MaterialTheme.typography.labelSmall,
                color = Nm.pri,
                fontWeight = FontWeight.Bold,
            )
        } else {
            Text(
                statusText,
                style = MaterialTheme.typography.labelSmall,
                color = Nm.sub,
            )
        }
    }
}

/**
 * ⭐ Isolated progress bar section: steps and fraction stay within this leaf composable.
 */
@Composable
private fun GenerationProgressSection(
    phase: RunController.Phase,
    onCancel: () -> Unit,
) {
    if (phase.running) {
        val waited = mmss(rememberElapsedSeconds(phase.startedAt, phase.loading))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        phase.stepLabel != null -> phase.stepLabel!!
                        phase.preparing -> stringResource(R.string.run_preparing) + if (phase.loading) " · $waited" else ""
                        phase.message.isNotBlank() -> phase.message
                        else -> "…"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = Nm.ink,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onCancel) {
                    Text(stringResource(R.string.cancel_run))
                }
            }
            // ⭐ The same fraction the canvas run bar draws (RunProgress), but only once a real step
            // has come: while the engine is still preparing there is no trustworthy number, so the
            // bar stays indeterminate instead of inventing one (reported 2026-12-21).
            val fraction = phase.fractionAt(phase.elapsedMs)
            if (fraction != null) {
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                    color = Nm.pri,
                    trackColor = Nm.line,
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = Nm.pri,
                    trackColor = Nm.line,
                )
            }
        }
    }
}
