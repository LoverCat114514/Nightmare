package com.abrah.nightmare.newui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abrah.nightmare.LoraSources
import com.abrah.nightmare.TagDictionary
import com.abrah.nightmare.ModelCatalog
import com.abrah.nightmare.R
import com.abrah.nightmare.SelectedModel
import com.abrah.nightmare.newui.card.ModeCard
import com.abrah.nightmare.newui.card.ModelCard
import com.abrah.nightmare.newui.card.NmCard
import com.abrah.nightmare.newui.card.ParamsCard
import com.abrah.nightmare.newui.card.ResultCard
import com.abrah.nightmare.newui.card.CardTitle
import com.abrah.nightmare.newui.core.Engine
import com.abrah.nightmare.newui.core.PostUpscale
import com.abrah.nightmare.newui.core.RunController
import com.abrah.nightmare.newui.core.Shot
import com.abrah.nightmare.newui.core.WbParams
import com.abrah.nightmare.newui.core.WbSnapshots
import com.abrah.nightmare.newui.core.buildRequest
import com.abrah.nightmare.newui.core.modelLabel
import com.abrah.nightmare.newui.core.queryDisplayName
import com.abrah.nightmare.newui.core.saveShot
import com.abrah.nightmare.newui.core.uriToDataUrl
import com.abrah.nightmare.newui.theme.Nm
import com.abrah.nightmare.ui.BOTTOM_BAR_RESERVE
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * ⭐⭐ fix34 (2026-11-06) — the workbench, rebuilt.
 *
 * ## The contract this refactor is held to
 *
 * The person's requirement, verbatim: **keep the layout and the look, change
 * only the machinery underneath** ("保留目前ui的布局，风格，或者说全部保存，但
 * 前提是要重写底层逻辑"), and **no piling up motion code that costs frames**
 * ("动效就按照目前的动效想法来，但前提是不要堆砌无用代码造成卡顿").
 *
 * So this screen draws the same five cards in the same order with the same
 * padding, the same colours ([com.abrah.nightmare.newui.theme.Nm] is
 * byte-identical to the old palette) and the same strings. What changed is
 * everything a person cannot see:
 *
 * | Old | New |
 * |---|---|
 * | six file-level singletons (`RUN_PROGRESS`, `RUN_LOG`, `RUN_CANCEL`, `LAST_SHOT`(+VERSION), `SESSION`(+VERSION), `NewUiRun.busy`) | [RunController] owns the phase + cancel; the screen owns the shot and the history as ordinary state |
 * | progress polled from atomics every 100 ms | [RunController.phase] is a `StateFlow` the screen collects — no loop, no 100 ms floor |
 * | `loras` a plain list + hand-bumped `modelVer` in six places | every field of [WbParams] is `mutableStateOf`; nothing to bump |
 * | a 1998-line file | five cards, one screen, four core files, one motion table |
 * | `remember { mutableStateOf(s.x) }` mirrors of state | reads go straight to state |
 *
 * ## What is deliberately unchanged
 *
 * - **The signature.** `NewUiScreen(onBrowseLoras, onDeleteLora)` is called from
 *   `MainActivity.kt` and that call is not being touched.
 * - **The scroll container is a `LazyColumn` with keys per card** — that was a
 *   fix31 improvement (viewport-only composition) and it stays.
 * - **The page insets go on `contentPadding`, not `Modifier.padding`** — padding
 *   on a lazy list would clip the scrolled content's edge.
 */
@Composable
fun NewUiScreen(
    onBrowseLoras: ((LoraSources.Target) -> Unit)? = null,
    onDeleteLora: ((String) -> Unit)? = null,
    onSaveWorkflow: (() -> Unit)? = null,
    onOpenSavedWorkflows: (() -> Unit)? = null,
    onImportWorkflow: (() -> Unit)? = null,
    /**
     * ⭐ fix35g: called with every finished (post-processed) picture so the host
     * can register it into the global Results store. Defaults to a no-op so the
     * signature stays backward-compatible.
     */
    /**
     * ⭐⭐ (bitmap, seed, metaJson, elapsedMs) — the wall clock the run took, so
     * Results can say how long a picture cost (the user, 2026-12-08: *"未每张
     * 图片的信息中添加生成时间的参数"*). ⚠ 0 means "not measured", never "instant".
     */
    onKept: ((android.graphics.Bitmap, Long, String?, Long) -> Unit)? = null,
    /**
     * ⭐ fix35k: hosts the workbench prompt bridge while this screen is alive —
     * the host passes `{ vm.wbPromptBridge = it }`. Null on dispose.
     */
    promptBridgeHost: ((com.abrah.nightmare.newui.WbPromptBridge?) -> Unit)? = null,
    /** ⭐ (#28) every known upscaler (built-in + imported), for the post-upscale model chooser. */
    upscalers: List<com.abrah.nightmare.ui.UpscalerRow> = emptyList(),
    /** ⭐ (#28) download one from the model chooser. Null hides the download button. */
    onInstallUpscaler: ((com.abrah.nightmare.UpscalerSpec) -> Unit)? = null,
    /** ⭐⭐ 条目 16：HTP 卡片与运行位置卡片的选择回调（Models 页的 Run on 同一套）。 */
    onRunOn: ((com.abrah.nightmare.ModelSpec, com.abrah.nightmare.RunOn) -> Unit)? = null,
    /** ⭐⭐ 条目 16：HTP 卡片点开设备信息弹窗。 */
    onShowDevice: (() -> Unit)? = null,
) {
    val ctx = LocalContext.current

    // ── The state, owned by this screen ────────────────────────────────────
    //
    // ⭐ The workbench's own pick wins on cold start: the Default UI's init
    // re-selects ITS default into SelectedModel, and blindly copying that here
    // clobbered the saved model (a restart ended on MiaoMiao while the
    // checkpoint showed MOSS). Follow the global only when newui has none.
    val s = remember {
        WbParams.load(ctx).apply {
            if (modelId.isBlank() || ModelCatalog.byId(modelId) == null) {
                modelId = SelectedModel.spec.id
            }
        }
    }

    var positive by remember { mutableStateOf("") }
    var negative by remember { mutableStateOf("") }
    // ⭐ fix35l: declared BEFORE the bridge block — the bridge's onPicture
    // hook writes these, and a forward reference does not compile.
    var srcDataUrl by remember { mutableStateOf<String?>(null) }
    // ⭐ GitHub #159: the source image's URI, kept alongside the data URL so
    // the MOSS layout canvas can read the photo directly (Binder limit — the
    // URI is passed, not the base64).
    var srcUri by remember { mutableStateOf<String?>(null) }
    var srcName by remember { mutableStateOf("") }
    // ⭐ fix35k — publish the prompt boxes to the host while this screen is
    // alive, so the Results "use on the current flow" transfer can land text
    // in them. Set up in a DisposableEffect so a disposed screen can never
    // leave a dangling bridge behind.
    val bridge = remember { com.abrah.nightmare.newui.WbPromptBridge() }
    DisposableEffect(bridge) {
        bridge.onPositive = { positive = it }
        bridge.onNegative = { negative = it }
        bridge.onSeed = { s.seed = it; s.fixedSeed = true }
        bridge.onPicture = { path ->
            val uri = android.net.Uri.fromFile(java.io.File(path))
            srcUri = uri.toString()
            srcDataUrl = uriToDataUrl(ctx, uri)
            srcName = path.substringAfterLast('/')
        }
        // ⭐⭐⭐ (2026-12-05) The MOSS layout canvas reports its size back: the
        // canvas follows the SAMPLER, so a draft that came from the canvas
        // moves the workbench's size to it.
        bridge.onDraftSize = { w, h ->
            if (w > 0 && h > 0) {
                s.w = w
                s.h = h
            }
        }
        // ⭐⭐⭐ (2026-12-05) A draft that IS a layout needs the MOSS switch
        // on, or the layout would be sent as a plain prompt.
        bridge.onMossOn = { on -> s.mossOn = on }
        promptBridgeHost?.invoke(bridge)
        onDispose {
            promptBridgeHost?.invoke(null)
            bridge.onPositive = null
            bridge.onNegative = null
            bridge.onSeed = null
            bridge.onPicture = null
            bridge.onDraftSize = null
            bridge.onMossOn = null
        }
    }
    // ⭐⭐ A recipe a kept picture handed over ("打开流程" in Results, see
    // [WbParams.applyMeta]). ⚠ Taken ONCE — the key is the pending value, so
    // reading it again after the take is a null and does nothing.
    LaunchedEffect(WbParams.pendingMeta) {
        val meta = WbParams.pendingMeta ?: return@LaunchedEffect
        WbParams.takePending()
        if (s.applyMeta(meta)) {
            // ⭐⭐ The prompts are not [WbParams] fields — they live in the boxes above,
            // so [applyMeta] cannot carry them (the user, 2026-12-09: *"结果中打开流程
            // 按钮点击后配方缺失正面与负面提示词"*).
            val (p, n) = WbParams.promptsOf(meta)
            p?.let { positive = it }
            n?.let { negative = it }
            WbParams.save(ctx, s)
            android.widget.Toast.makeText(ctx, ctx.getString(R.string.recipe_opened), android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(positive, negative, s.seed) {
        bridge.positive = positive
        bridge.negative = negative
        bridge.seed = s.seed
    }
    // ⭐⭐⭐ (2026-12-05) Warm the prompt library off the UI thread: the
    // wildcard roll reads it, and the first read is a file. A damaged library
    // must not stop the workbench from coming up.
    LaunchedEffect(Unit) {
        withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.abrah.nightmare.promptlib.PromptLibraryStore.loadCached(ctx) }
        }
    }
    // The one finished shot on show, and this session's strip. ⭐ Ordinary
    // state, not an `AtomicReference` plus a version counter: a write is a
    // recomposition, and there is no way to forget a bump.
    var shot by remember { mutableStateOf<Shot?>(null) }
    var history by remember { mutableStateOf<List<Shot>>(emptyList()) }

    // The engine and the run's lifecycle. ⚠ `remember` + `DisposableEffect`:
    // [RunController.dispose] cancels the scope, which is the teardown the old
    // `object` singletons could not perform.
    val engine = remember { Engine(ctx) }
    val run = remember { RunController(ctx) }
    DisposableEffect(run) {
        onDispose {
            run.dispose()
            // ⚠ And the engine itself: `ApiCore.run` blocks on its own scope, so
            // cancelling the coroutine does not stop the render or free the
            // RunLock. This is the direct stop (it also aborts the in-flight
            // backend request); `run.dispose()`'s flag is the polled one.
            engine.cancel()
        }
    }
    val phase by run.phase.collectAsState()

    // ── The saved parameters ──────────────────────────────────────────────
    //
    // ⭐ Debounced, and keyed on the states themselves. The old version ran
    // `saveState` with NO delay on a `modelVer` key that the width/height
    // sliders bumped every frame — a whole prefs transaction per drag frame on
    // the main thread, which saturated it and made taps land late or never.
    // Every field is state now, so one effect keyed on them all saves 600 ms
    // after the LAST change: one save per burst, off the drag's path.
    LaunchedEffect(
        s.modelId, s.scheduler, s.loras, s.w, s.h, s.steps, s.cfg, s.seed,
        s.fixedSeed, s.denoise, s.mossOn, s.mode, s.autosave, s.pUps, s.pUps2,
        s.pUpsModel, s.pUps2Model,
        s.pFace, s.pColor, s.adjBr, s.adjCo, s.adjSa, s.warm, s.adjOn, s.pHands,
    ) {
        delay(600)
        WbParams.save(ctx, s)
    }

    // ── fix35f: the workbench snapshot dialogs ─────────────────────────────
    //
    // ⭐ "保存工作流" on THIS screen saves the NewUI's own parameters (tags
    // included) as a named snapshot — NOT the canvas graph. The NewUI is its
    // own generation pipeline (WbParams + Engine); the canvas graph holds
    // none of it, which is why the old saveRequest++ path produced a workflow
    // "without even the tags". "已保存" lists and restores the snapshots.
    var showSaveSnapshot by remember { mutableStateOf(false) }
    var showSnapshotList by remember { mutableStateOf(false) }
    var snapshotError by remember { mutableStateOf<String?>(null) }

    if (showSaveSnapshot) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveSnapshot = false; snapshotError = null },
            title = { Text("保存工作流", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "保存当前的全部参数与提示词（tag），可随时恢复。",
                        style = MaterialTheme.typography.bodySmall,
                        color = Nm.sub,
                    )
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("名称") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Nm.pri,
                            unfocusedBorderColor = Nm.fld,
                            cursorColor = Nm.pri,
                            focusedTextColor = Nm.ink,
                            unfocusedTextColor = Nm.ink,
                        ),
                        shape = RoundedCornerShape(12.dp),
                    )
                    snapshotError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val n = name.trim()
                        when {
                            n.isEmpty() -> snapshotError = "请输入名称"
                            WbSnapshots.list(ctx).contains(n) -> snapshotError = "同名快照已存在"
                            else -> {
                                WbSnapshots.save(ctx, n, s, positive, negative)
                                showSaveSnapshot = false
                                snapshotError = null
                            }
                        }
                    },
                ) { Text("保存", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showSaveSnapshot = false; snapshotError = null }) { Text("取消") }
            },
        )
    }

    if (showSnapshotList) {
        var names by remember(showSnapshotList) { mutableStateOf(WbSnapshots.list(ctx)) }
        AlertDialog(
            onDismissRequest = { showSnapshotList = false; snapshotError = null },
            title = { Text("已保存的工作流", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    snapshotError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    if (names.isEmpty()) {
                        Text(
                            "还没有保存过。点结果卡上的「保存工作流」把当前参数与 tag 存为快照。",
                            style = MaterialTheme.typography.bodySmall,
                            color = Nm.sub,
                        )
                    } else {
                        names.forEach { n ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (WbSnapshots.load(ctx, n, s, { positive = it }, { negative = it })) {
                                            showSnapshotList = false
                                            snapshotError = null
                                        } else {
                                            snapshotError = "快照损坏: $n"
                                        }
                                    }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    n,
                                    modifier = Modifier.weight(1f),
                                    color = Nm.ink,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                TextButton(onClick = {
                                    WbSnapshots.delete(ctx, n)
                                    names = WbSnapshots.list(ctx)
                                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showSnapshotList = false; snapshotError = null }) { Text("关闭") }
            },
        )
    }
    // The global follows the workbench's restored pick (symmetric with the
    // picker's double write), so the engine and the Default UI agree.
    // Also warm up installed catalog cache in the background IO thread.
    LaunchedEffect(Unit) {
        if (SelectedModel.spec.id != s.modelId) {
            runCatching { SelectedModel.set(ctx, s.modelId) }
        }
        withContext(Dispatchers.IO) {
            runCatching { ModelCatalog.refreshInstalled(ctx) }
        }
    }

    LaunchedEffect(WbParams.lastPickedMode) {
        val picked = WbParams.lastPickedMode
        if (picked != null) {
            s.mode = picked
            WbParams.lastPickedMode = null
        }
    }

    // ── LoRA import ───────────────────────────────────────────────────────
    var loraEpoch by remember { mutableIntStateOf(0) }
    val loraImport = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val name = queryDisplayName(ctx, uri)
                ?: "lora-" + System.currentTimeMillis() + ".safetensors"
            // ⚠ The copy runs on the SIDE lane, not the render lane: an import
            // tapped mid-generation must not wait for the picture. And [loraEpoch]
            // is bumped AFTER the copy, so the sheet's re-scan sees the file —
            // bumping it on the UI thread first made the picker scan before the
            // write landed and the fresh import stayed invisible.
            run.runSideWork {
                try {
                    val dst = File(
                        com.abrah.nightmare.BackendProcess.lorasDir(ctx),
                        name,
                    )
                    ctx.contentResolver.openInputStream(uri)?.use { inp ->
                        dst.outputStream().use { inp.copyTo(it) }
                    }
                } catch (_: Exception) {
                } finally {
                    loraEpoch++
                }
            }
        }
    }

    // ── The generate tap ──────────────────────────────────────────────────
    //
    // ⭐ Cancellation and starting are the SAME handler, switched on
    // `phase.running` — one button, one handler, so there is no second control
    // that can disagree with the first.
    val onGenerate: () -> Unit = generate@{
        if (phase.running) {
            run.cancel()
            return@generate
        }
        // The saved picker may be blank (first launch): the family's first entry.
        if (ModelCatalog.byId(s.modelId) == null) s.modelId = SelectedModel.spec.id
        if (s.scheduler.isBlank()) {
            s.scheduler = ModelCatalog.schedulersFor(SelectedModel.spec.family)
                .firstOrNull().orEmpty()
        }

        // ⭐⭐⭐ (2026-12-05) The prompt library's wildcards: `{a|b|3::c}`
        // and `__group__` are rolled HERE, so the engine gets a plain prompt
        // while the box keeps the template (the person can roll again).
        // ⚠ The roll is seeded from the run's seed when it is fixed, so the
        // same seed gives the same picture; with a free seed each run rolls
        // anew.
        val rollSeed = if (s.fixedSeed && s.seed > 0L) s.seed else System.nanoTime()
        val effPositive = com.abrah.nightmare.promptlib.WildcardEngine.expand(
            ctx, positive, kotlin.random.Random(rollSeed),
        )
        val effNegative = com.abrah.nightmare.promptlib.WildcardEngine.expand(
            ctx, negative, kotlin.random.Random(rollSeed xor 0x5DEECE66DL),
        )
        val req = try {
            buildRequest(s, effPositive, effNegative, srcDataUrl)
        } catch (e: Exception) {
            run.note(e.message ?: "the request is incomplete")
            return@generate
        }

        // ⚠ Persist BEFORE the run, synchronously: the debounced save above
        // would otherwise fire during the render, and a person who leaves the
        // screen mid-run should still come back to what they asked for.
        WbParams.save(ctx, s)
        // ⭐ fix35p: an upscale run's original is the SOURCE picture, not the
        // engine's output — persist the source to a cache file so the result
        // pager's 原图 page (Shot.sourceFile) can show it. The engine's output
        // is already enlarged; without this both pager pages showed the
        // enlarged copy (reported 2026-11-09).
        val upsSourceFile: java.io.File? = if (s.mode == WbParams.MODE_UPSCALE) {
            runCatching {
                val b64 = req.images["image"].orEmpty()
                val b = android.util.Base64.decode(
                    b64.substringAfter("base64,", ""),
                    android.util.Base64.NO_WRAP,
                )
                // One source file per upscale run: sweep the previous ones so
                // repeated runs do not pile megabytes in the cache dir.
                ctx.cacheDir.listFiles()?.filter { it.name.startsWith("wb-src-") }?.forEach { it.delete() }
                val f = java.io.File(ctx.cacheDir, "wb-src-" + System.currentTimeMillis() + ".png")
                java.io.FileOutputStream(f).use { it.write(b) }
                f
            }.getOrNull()
        } else null
        // ⭐⭐ The clock for the picture's Time row (see [onKept]). Taken here, at
        // the run's edge, so model loading and the queue count as well as the
        // steps — that is what "how long did it take" means to the person asking.
        val startedAt = System.currentTimeMillis()
        run.start(progressKey = s.modelId) { onStep, onRule, isCancelled ->
            // The engine blocks, and [RunController.start] has already moved
            // this to its own single-threaded lane.
            val result = engine.run(
                req = req,
                onStep = onStep,
                onRule = onRule,
                onLog = { line -> run.note(line) },
                isCancelled = isCancelled,
            )
            if (result is RunController.Result.Success) {
                val f = result.file
                val isVideo = f.name.endsWith(".mp4", ignoreCase = true)
                val bmp = if (isVideo) {
                    com.abrah.nightmare.npu.FilmJoin.firstFrame(f)
                } else {
                    android.graphics.BitmapFactory.decodeFile(f.absolutePath)
                }
                if (bmp == null) {
                    RunController.Result.Failure("the result could not be decoded")
                } else {
                    val metaJson = buildMetaJson(s, effPositive, effNegative, s.seed)
                    val willPost = !isVideo && (s.pColor || s.adjOn || s.pUps || s.pUps2)
                    // ⭐ 2026-12-18: the raw render as an [Shot], when post
                    // processing ran, so the history strip keeps the un-enlarged
                    // picture next to the final product.
                    var rawShot: Shot? = null
                    if (willPost) {
                        // ⭐ fix35j (the user's re-order, 2026-11-08): the RAW
                        // render goes on the workbench FIRST, then a TOAST says
                        // the enlarge is running — the old blocking chain left
                        // the square showing the previous run until the whole
                        // post chain finished, and the fix35h dialog interrupted
                        // instead of informing.
                        //
                        // ⭐ 2026-12-18: keep the raw render as [rawShot] too —
                        // the history strip and the pager's 原图 page both need
                        // the UN-enlarged picture, not just the final product.
                        rawShot = Shot(
                            bmp.asImageBitmap(), System.currentTimeMillis(), s.seed, f,
                            meta = metaJson,
                        )
                        shot = rawShot
                        if (s.pUps || s.pUps2) {
                            android.os.Handler(ctx.mainLooper).post {
                                android.widget.Toast.makeText(
                                    ctx,
                                    "原图已完成，正在放大，请耐心等待…",
                                    android.widget.Toast.LENGTH_LONG,
                                ).show()
                            }
                        }
                    }
                    // ⭐ fix35p: the upscale FLOW already enlarged the picture in
                    // the engine — the bilinear post tools must not run on top of
                    // it (a ×4 toggle turned the engine's output into a ×8
                    // blow-up, and the pager's 原图 page showed the enlarged
                    // copy too, because [file] IS the engine output here).
                    val engineUpscaled = s.mode == WbParams.MODE_UPSCALE
                    var out = bmp
                    var processedFile: java.io.File? = null
                    var upscaleError: String? = null
                    if (!isVideo) {
                        if (s.pColor) out = autoColour(out)
                        if (s.adjOn) out = applyAdjust(out, s)
                        // ⭐ 2026-12-17 (#28): real model upscale through the
                        // engine instead of bilinear resize. The processed
                        // bitmap (colour + model upscale) is written to a cache
                        // PNG so the gallery save streams it untouched.
                        val job = PostUpscale.job(s.pUps, s.pUps2, s.pUpsModel, s.pUps2Model, engineUpscaled)
                        if (job != null) {
                            run.note("正在用放大模型 ${job.model} 放大 ×${job.scale}…")
                            val srcTmp = java.io.File(ctx.cacheDir, "wb-ups-src-" + System.currentTimeMillis() + ".png")
                            try {
                                java.io.FileOutputStream(srcTmp).use { fo ->
                                    out.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fo)
                                }
                                val up = engine.upscale(srcTmp, job.model, job.scale, { line -> run.note(line) }, isCancelled)
                                when (up) {
                                    is RunController.Result.Success -> {
                                        val upBmp = android.graphics.BitmapFactory.decodeFile(up.file.absolutePath)
                                        if (upBmp == null) {
                                            upscaleError = "放大结果无法解码"
                                        } else {
                                            out = upBmp
                                            processedFile = up.file
                                        }
                                    }
                                    is RunController.Result.Failure -> upscaleError = up.message
                                    is RunController.Result.Empty -> upscaleError = up.message
                                    RunController.Result.Cancelled -> upscaleError = "已取消放大"
                                }
                            } finally {
                                srcTmp.delete()
                            }
                        }
                    }
                    if (upscaleError != null) {
                        // ⚠ Keep what we have on the workbench (the raw render,
                        // colour/adjust applied) and report the failure — never
                        // pretend a bilinear resize was the model.
                        val partial = Shot(
                            out.asImageBitmap(), System.currentTimeMillis(), s.seed, f,
                            meta = metaJson, postColor = s.pColor, postAdj = s.adjOn,
                            sourceFile = upsSourceFile,
                        )
                        shot = partial
                        // ⭐ The RAW render still belongs in Results even when
                        // the enlarge failed — it was generated, and losing it
                        // was the bug (2026-12-18).
                        if (!isVideo) {
                            onKept?.invoke(bmp, s.seed, metaJson, System.currentTimeMillis() - startedAt)
                        }
                        if (s.autosave) history = (listOf(partial) + history).take(12)
                        return@start RunController.Result.Failure("生成完成，但放大失败：$upscaleError")
                    }
                    val made = Shot(
                        out.asImageBitmap(), System.currentTimeMillis(), s.seed, f,
                        meta = metaJson,
                        // ⭐ fix35g: remember which post tools produced `out`, so
                        // the gallery save can re-apply them to the raw render.
                        // ⭐ fix35p: the upscale toggles did NOT run when the
                        // engine already enlarged — the flags must say so, or the
                        // save path re-applies a second enlargement.
                        postColor = s.pColor,
                        postAdj = s.adjOn,
                        postUps4x = s.pUps && !engineUpscaled,
                        postUps2x = s.pUps2 && !engineUpscaled,
                        // ⭐ (#28) the model-upscaled PNG behind `out`; saves
                        // stream this instead of re-running anything.
                        processedFile = processedFile,
                        // ⭐ fix35p: the pager's 原图 page shows the SOURCE.
                        sourceFile = upsSourceFile,
                    )
                    shot = made
                    // ⭐ fix35j: Results keeps the RAW render, not the enlarged
                    // copy (the user's call — the workbench pager still offers
                    // both). The parameter JSON rides along, so the info sheet
                    // and every copy out of Results read back with parameters.
                    if (!isVideo) {
                        onKept?.invoke(bmp, s.seed, metaJson, System.currentTimeMillis() - startedAt)
                    }
                    if (s.autosave) {
                        // ⭐ 2026-12-18: the raw render AND the final product both
                        // go on the history strip, so the un-enlarged picture
                        // stays reachable even after the post chain finishes.
                        history = (listOf(made) + (rawShot?.let { listOf(it) } ?: emptyList()) + history).take(12)
                    }
                    result
                }
            } else {
                result
            }
        }
    }

    // ── The apply-now post tools ──────────────────────────────────────────
    //
    // ⭐ On the SIDE lane, not the render lane: an "apply now" tapped during a
    // generation used to queue behind the blocking `core.run` and read as a dead
    // button. The tool re-renders from the ORIGINAL file (no compounding).
    val applyPost: (Int) -> Unit = { tool ->
        val cur = shot
        if (cur != null) {
            // ⭐ 2026-12-17 (#28): the upscale tools run their REAL model on the
            // engine lane (queued behind a render, never racing it); colour and
            // adjust stay on the side lane.
            val job = PostUpscale.jobForTool(tool, s.pUpsModel, s.pUps2Model)
            if (job != null) {
                run.runEngineWork {
                    // ⭐ fix35p: an upscale FLOW's output is already enlarged —
                    // [sourceFile] is set exactly then. Re-enlarging it would
                    // compound again; skip instead, the picture is done.
                    if (cur.sourceFile != null) {
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            android.widget.Toast.makeText(
                                ctx,
                                "该图已是放大结果，无需再放大",
                                android.widget.Toast.LENGTH_SHORT,
                            ).show()
                        }
                    } else {
                        run.note("正在用放大模型 ${job.model} 放大 ×${job.scale}…")
                        val up = engine.upscale(cur.file, job.model, job.scale, { line -> run.note(line) }, { false })
                        when (up) {
                            is RunController.Result.Success -> {
                                val upBmp = android.graphics.BitmapFactory.decodeFile(up.file.absolutePath)
                                if (upBmp != null) {
                                    shot = Shot(
                                        upBmp.asImageBitmap(), cur.ms, cur.seed, cur.file,
                                        meta = cur.meta, sourceFile = cur.sourceFile,
                                        processedFile = up.file,
                                    )
                                    run.note("放大完成")
                                } else {
                                    run.note("放大结果无法解码")
                                }
                            }
                            is RunController.Result.Failure -> run.note("放大失败：${up.message}")
                            is RunController.Result.Empty -> run.note("放大失败：${up.message}")
                            RunController.Result.Cancelled -> run.note("已取消放大")
                        }
                    }
                }
            } else {
                run.runSideWork {
                    val src = android.graphics.BitmapFactory.decodeFile(cur.file.absolutePath)
                    if (src != null) {
                        val out = when (tool) {
                            1 -> autoColour(src)
                            2 -> applyAdjust(src, s)
                            else -> return@runSideWork
                        }
                        shot = Shot(
                            out.asImageBitmap(), cur.ms, cur.seed, cur.file,
                            meta = cur.meta, sourceFile = cur.sourceFile,
                            processedFile = cur.processedFile,
                        )
                    }
                }
            }
        }
    }

    val onImportImageParamsCallback = remember(ctx) {
        { uri: android.net.Uri ->
            runCatching {
                // ⭐ ComfyUI / A1111 (GitHub #133): those pictures keep their values inside the graph or the
                // `parameters` line, not in our flat JSON. Read every text chunk first and take the values out of
                // the graph; only when this is not one of those (our own `nightmare` chunk, a JPEG comment) does the
                // old path run.
                var readForeign = false
                val chunks = runCatching {
                    ctx.contentResolver.openInputStream(uri)?.use {
                        com.abrah.nightmare.newui.core.PngMetadata.textChunks(it)
                    } ?: emptyMap()
                }.getOrDefault(emptyMap<String, String>())
                if (chunks["nightmare"].isNullOrBlank()) {
                    val pic = com.abrah.nightmare.canvas.PictureParams.of(chunks)
                    if (pic != null) {
                        pic.prompt?.let { positive = it }
                        pic.negative?.let { negative = it }
                        if (pic.seed != null) {
                            s.seed = pic.seed
                            s.fixedSeed = true
                        }
                        pic.steps?.let { s.steps = it }
                        pic.cfg?.let { s.cfg = it.toFloat() }
                        pic.width?.let { s.w = it }
                        pic.height?.let { s.h = it }
                        // The sampler is only written when this model really has it: a name we do not know would
                        // leave the run with a scheduler the engine cannot build.
                        pic.sampler?.let { name ->
                            val want = name.trim().lowercase().replace(' ', '_')
                            val alias = when (want) {
                                "euler_ancestral" -> "euler_a"
                                "dpmpp_2m" -> "dpm++2m"
                                "dpmpp_2m_sde" -> "dpm++2m_sde"
                                "dpmpp_3m_sde" -> "dpm3_sde"
                                "dpmpp_2m_karras" -> "dpm++2m"
                                else -> want
                            }
                            val hit = com.abrah.nightmare.ModelCatalog.DIT_SAMPLER_IDS.firstOrNull {
                                it.equals(alias, ignoreCase = true)
                            } ?: com.abrah.nightmare.ModelCatalog.SAMPLERS.firstOrNull {
                                it.first.equals(alias, ignoreCase = true)
                            }?.first
                            if (hit != null) s.scheduler = hit
                        }
                        if (pic.loras.isNotEmpty()) {
                            s.loras = pic.loras.map {
                                com.abrah.nightmare.newui.core.LoraPick(it.name, it.strength.toFloat())
                            }
                        }
                        readForeign = true
                        android.widget.Toast.makeText(
                            ctx,
                            "已从 ${pic.from} 参数中恢复提示词、负向提示、种子、步数、CFG、尺寸与 LoRA（模型与采样器按当前设置保留）",
                            android.widget.Toast.LENGTH_LONG,
                        ).show()
                    }
                }
                if (!readForeign) ctx.contentResolver.openInputStream(uri)?.use { stream ->
                    val rawMeta = com.abrah.nightmare.newui.core.PngMetadata.extractMetadata(stream)
                    if (!rawMeta.isNullOrBlank()) {
                        val norm = com.abrah.nightmare.newui.core.PngMetadata.normalizeMetadata(rawMeta)
                        val obj = org.json.JSONObject(norm)
                        if (obj.has("modelId")) s.modelId = obj.getString("modelId")
                        if (obj.has("scheduler")) s.scheduler = obj.getString("scheduler")
                        if (obj.has("positive")) positive = obj.getString("positive")
                        if (obj.has("negative")) negative = obj.getString("negative")
                        if (obj.has("steps")) s.steps = obj.getInt("steps")
                        if (obj.has("cfg")) s.cfg = obj.getDouble("cfg").toFloat()
                        if (obj.has("shift")) s.shift = obj.getDouble("shift").toFloat()
                        if (obj.has("seed")) {
                            s.seed = obj.getLong("seed")
                            s.fixedSeed = true
                        }
                        if (obj.has("width")) s.w = obj.getInt("width")
                        if (obj.has("height")) s.h = obj.getInt("height")
                        if (obj.has("denoise")) s.denoise = obj.getDouble("denoise").toFloat()
                        if (obj.has("mode")) s.mode = obj.getString("mode")
                        if (obj.has("loras")) {
                            val loraStr = obj.getString("loras")
                            if (loraStr.isNotBlank()) {
                                // ⭐ fix35r: the meta's loras field is OUR OWN
                                // `name:weight,name:weight` ([buildMetaJson]) —
                                // NOT a prompt. The old import wrapped every piece
                                // in a <lora:…> tag and joined them with SPACES,
                                // which the comma-splitting [LoraSpec.parse] read
                                // as ONE glued file name ("<lora:a:1.0>
                                // <lora:b:1.0>") and the run refused ("is not in
                                // _loras"). Translate the separator (`:` → `@`)
                                // and let the ONE tokeniser do the parsing.
                                s.loras = com.abrah.nightmare.LoraSpec.parse(
                                    loraStr.split(',').mapNotNull { piece ->
                                        val e = piece.trim()
                                        if (e.isEmpty()) null
                                        else {
                                            val sep = e.lastIndexOf(':')
                                            val w = if (sep > 0) e.substring(sep + 1).trim().toDoubleOrNull() else null
                                            if (sep > 0 && w != null) {
                                                e.substring(0, sep).trim() + "@" +
                                                    e.substring(sep + 1).trim()
                                            } else e
                                        }
                                    }.joinToString(", ")
                                ).map { com.abrah.nightmare.newui.core.LoraPick(it.name, it.strength.toFloat()) }
                            }
                        }
                        if (obj.has("pUps")) s.pUps = obj.getBoolean("pUps")
                        if (obj.has("pUps2")) s.pUps2 = obj.getBoolean("pUps2")
                        if (obj.has("pUpsModel")) s.pUpsModel = obj.optString("pUpsModel", s.pUpsModel).ifBlank { s.pUpsModel }
                        if (obj.has("pUps2Model")) s.pUps2Model = obj.optString("pUps2Model", s.pUps2Model).ifBlank { s.pUps2Model }
                        if (obj.has("pFace")) s.pFace = obj.getBoolean("pFace")
                        if (obj.has("pHands")) s.pHands = obj.getBoolean("pHands")
                        if (obj.has("pColor")) s.pColor = obj.getBoolean("pColor")
                        if (obj.has("adjOn")) s.adjOn = obj.getBoolean("adjOn")
                        if (obj.has("adjBr")) s.adjBr = obj.getInt("adjBr")
                        if (obj.has("adjCo")) s.adjCo = obj.getInt("adjCo")
                        if (obj.has("adjSa")) s.adjSa = obj.getInt("adjSa")
                        if (obj.has("warm")) s.warm = obj.getInt("warm")
                        android.widget.Toast.makeText(ctx, "已成功从图片中解析并恢复全部参数！", android.widget.Toast.LENGTH_SHORT).show()
                    } else {
                        android.widget.Toast.makeText(ctx, "未在该图片中检测到参数元数据", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }.onFailure {
                android.widget.Toast.makeText(ctx, "解析图片参数失败: ${it.message}", android.widget.Toast.LENGTH_SHORT).show()
            }
            Unit
        }
    }

    val listState = rememberLazyListState()
    val family = ModelCatalog.byId(s.modelId)?.family ?: SelectedModel.spec.family

    // ⭐ Stable callbacks: memoized with remember so child cards skip recomposition
    // during scrolling or unrelated state changes.
    val onPickSrcCallback = remember(ctx) {
        { uri: android.net.Uri?, name: String ->
            srcDataUrl = uri?.let { uriToDataUrl(ctx, it) }
            srcName = name
        }
    }
    val onPickControlNetCallback = remember(ctx) {
        { uri: android.net.Uri?, name: String ->
            s.controlNetImagePath = uri?.let { uriToDataUrl(ctx, it) }
            s.controlNetImageName = name
        }
    }
    val onPickIpAdapterCallback = remember(ctx) {
        { uri: android.net.Uri?, name: String ->
            s.ipAdapterImagePath = uri?.let { uriToDataUrl(ctx, it) }
            s.ipAdapterImageName = name
        }
    }
    val onPickVideoCallback = remember(ctx) {
        { uri: android.net.Uri?, name: String ->
            s.driverVideoPath = uri?.let { u ->
                val cacheFile = java.io.File(ctx.cacheDir, "driver_video.mp4")
                ctx.contentResolver.openInputStream(u)?.use { inp ->
                    cacheFile.outputStream().use { inp.copyTo(it) }
                }
                cacheFile.absolutePath
            }
            s.driverVideoName = name
        }
    }
val onSaveCallback = remember(ctx, run, shot) {
        { original: Boolean ->
            shot?.let { currentShot ->
                run.runSideWork {
                    if (original) {
                        // ⭐ fix35q: the workbench pager sat on the 原图 page —
                        // save the untouched original (upscale runs: the source
                        // picture), metadata still spliced in for 导入图参.
                        saveShot(ctx, currentShot, original = true)
                    } else {
                    // ⭐ fix35g: re-apply the post chain the shot was made with,
                    // so the gallery copy matches the on-screen (post-processed)
                    // picture. Order matches the generation path: colour →
                    // adjust → 4x → 2x.
                    saveShot(ctx, currentShot) { raw ->
                        var out = raw
                        if (currentShot.postColor) out = autoColour(out)
                        if (currentShot.postAdj) out = applyAdjust(out, s)
                        if (currentShot.postUps4x) {
                            out = android.graphics.Bitmap.createScaledBitmap(
                                out, out.width * 4, out.height * 4, true,
                            )
                        }
                        if (currentShot.postUps2x) {
                            out = android.graphics.Bitmap.createScaledBitmap(
                                out, out.width * 2, out.height * 2, true,
                            )
                        }
                         out
                     }
                    }
                 }
             }
             Unit
         }
     }
    val onCancelCallback = remember(run) {
        { run.cancel() }
    }
    val onDraftCallback = remember(s) {
        { text: String ->
            positive = text
            // ⭐⭐⭐ (2026-12-05) A layout that comes back from the canvas is a
            // layout, not a plain prompt: the MOSS switch has to be on or the
            // engine would be handed the JSON as if it were words.
            // ⚠ The judge is the compiler's own: a JSON object with an "items"
            // array. A prompt that merely starts with a brace is left alone.
            val t = text.trim()
            if (t.startsWith("{") && t.contains("\"items\"")) {
                s.mossOn = true
            }
        }
    }
    val onDraftSizeCallback = remember(s) {
        { w: Int, h: Int -> s.w = w; s.h = h }
    }
    val onPickedModelCallback = remember(s) {
        { id: String -> s.modelId = id }
    }
    val onImportLoraCallback = remember(loraImport) {
        { loraImport.launch(arrayOf("application/octet-stream", "*/*")) }
    }

    // ⭐⭐ 条目 16：HTP 与运行位置两张小卡片（RunBarCards）的数据。
    val runCaps = com.abrah.nightmare.DeviceProbe.caps()
    val runSpec = ModelCatalog.byId(s.modelId)?.takeIf { com.abrah.nightmare.DitRoute.offered(it, runCaps) }
    var runOnTick by remember { mutableIntStateOf(0) }
    val runCards = com.abrah.nightmare.newui.card.RunCards(
        caps = runCaps,
        spec = runSpec,
        route = remember(runSpec?.id, runOnTick) {
            runSpec?.let { com.abrah.nightmare.ui.routeOf(it, runCaps) }.orEmpty()
        },
        onDevice = { onShowDevice?.invoke() },
        onRunOn = { spec, on -> onRunOn?.invoke(spec, on); runOnTick++ },
        canChoose = !phase.running,
    )

    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        // ⚠ `contentPadding`, not `Modifier.padding`: a lazy list must apply the
        // page insets to the VIEWPORT, or the scrolled content's edge clips.
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 12.dp,
            end = 16.dp,
            bottom = BOTTOM_BAR_RESERVE + 48.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ── Card 1: the result ────────────────────────────────────────────
        item(key = "result", contentType = "result") {
            ResultCard(
                ctx = ctx,
                phase = phase,
                shot = shot,
                history = history,
                srcName = srcName,
                mode = s.mode,
                statusText = when {
                    phase.error != null -> phase.error!!
                    phase.running && phase.stepLabel != null -> "生成中 ${phase.stepLabel}"
                    phase.running && phase.preparing -> "正在生成…"
                    phase.running -> phase.message.ifBlank { "正在生成…" }
                    phase.message.isNotBlank() -> phase.message
                    else -> stringResource(R.string.newui_ready)
                },
                modelLabel = modelLabel(s.modelId),
                videoModel = s.videoModel,
                upscaleModel = s.pUpsModel,
                // ⭐ A `lowram` + `fixedCanvas` QNN model (SDXL, Anima Turbo) maps
                // several GB of graphs onto the NPU before its first step and the
                // backend reports nothing while it does. Warn before the tap.
                coldStart = ModelCatalog.byId(s.modelId)?.let { it.lowram && it.fixedCanvas } == true,
                onPickSrc = onPickSrcCallback,
                onSave = onSaveCallback,
                // fix35f: NewUI's own save — a workbench snapshot (params + tags),
                // not the canvas graph. The outer onSaveWorkflow (canvas saveRequest)
                // is deliberately not invoked from here.
                onSaveWorkflow = { showSaveSnapshot = true },
                onImportImageParams = onImportImageParamsCallback,
                onRun = onGenerate,
                onCancel = onCancelCallback,
                runCards = runCards,
            )
        }

        // ── Card 2: the mode ──────────────────────────────────────────────
        item(key = "mode", contentType = "mode") {
            ModeCard(
                s = s,
                family = family,
                onDraft = onDraftCallback,
                onDraftSize = onDraftSizeCallback,
                // fix35f: opens the workbench snapshot list (restore/delete),
                // which is what "已保存" means on the NewUI screen.
                onOpenSavedWorkflows = { showSnapshotList = true },
                onImportWorkflow = onImportWorkflow,
                // ⭐ GitHub #159: MOSS Inpaint gets the photo behind the layout boxes.
                backdropUri = srcUri,
                // ⭐⭐⭐ (2026-12-05) A prompt that IS a layout opens the MOSS
                // canvas with that layout already on it.
                currentPrompt = positive,
                // ⭐⭐ 2026-12-18 (bug ②): the 超分放大 mode's model chooser.
                upscalers = upscalers,
                onInstallUpscaler = onInstallUpscaler,
            )
        }

        val cat = com.abrah.nightmare.newui.card.categoryForMode(s.mode)

        // ── Flow Specific Functional Cards ─────────────────────────────────
        if (s.mode == "face_edit") {
            item(key = "face_edit_card", contentType = "face_edit") {
                com.abrah.nightmare.newui.card.FaceEditCard(s = s)
            }
        }

        if (s.mode in setOf("animate_portrait", "motion")) {
            item(key = "driver_video_card", contentType = "driver_video") {
                com.abrah.nightmare.newui.card.DriverVideoCard(
                    s = s,
                    onPickVideo = onPickVideoCallback,
                    // ⭐ The person the motion lands on, picked HERE — beside the
                    // driver video — instead of from the row above 保存此工作流.
                    onPickSrc = onPickSrcCallback,
                    srcName = srcName,
                )
            }
        }

        if (cat == "video" && s.mode != "motion") {
            item(key = "video_params_card", contentType = "video_params") {
                com.abrah.nightmare.newui.card.VideoParamsCard(s = s)
            }
        }

        if (cat == "advanced") {
            item(key = "advanced_control_card", contentType = "advanced_control") {
                com.abrah.nightmare.newui.card.AdvancedControlCard(
                    s = s,
                    onPickControlNet = onPickControlNetCallback,
                    onPickIpAdapter = onPickIpAdapterCallback,
                )
            }
        }

        // ── Card 3: the prompts (for prompt-driven flows) ───────────────────
        if (cat in setOf("pictures", "advanced", "edit", "video") && s.mode !in setOf("upscale", "motion")) {
            item(key = "prompts", contentType = "prompts") {
                PromptsCard(
                    positive = positive,
                    negative = negative,
                    onPositiveChange = { positive = it },
                    onNegativeChange = { negative = it },
                )
            }
        }

        // ── Card 4: the model (checkpoint + LoRA) ─────────────────────────
        if ((cat in setOf("pictures", "advanced", "edit") && s.mode != "upscale") || s.mode == "t2v14") {
            item(key = "model", contentType = "model") {
                ModelCard(
                    ctx = ctx,
                    s = s,
                    modelId = s.modelId,
                    family = family,
                    loraEpoch = loraEpoch,
                    onPicked = onPickedModelCallback,
                    onImportLora = onImportLoraCallback,
                    onBrowseLoras = onBrowseLoras,
                    onDeleteLora = onDeleteLora,
                )
            }
        }

        // ── Card 5: the parameters (size, scheduler, steps, cfg) ───────────
        if (cat in setOf("pictures", "advanced") && s.mode != "upscale") {
            item(key = "params", contentType = "params") {
                ParamsCard(
                    ctx = ctx,
                    s = s,
                    family = family,
                    onPicked = {},
                    onApply = applyPost,
                    upscalers = upscalers,
                    onInstallUpscaler = onInstallUpscaler,
                )
            }
        }
    }
}

/**
 * ⭐ The prompts card: positive and negative prompt text fields, isolated in its
 * own composable to keep text-input styling consistent and clean with the Nm theme.
 */
@Composable
fun PromptsCard(
    positive: String,
    negative: String,
    onPositiveChange: (String) -> Unit,
    onNegativeChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // ⭐⭐⭐ (2026-12-05) The library has TWO doors: this pill next to the title
    // (right where the prompt is) and the card in the bottom bar's More sheet.
    // Both open the same Activity, so the person never has to hunt for it.
    val ctx = LocalContext.current
    var libBtnBounds by remember { mutableStateOf<Rect?>(null) }
    // ⭐⭐ Tag autocomplete lives in [PromptFieldWithCompletion] now (the user, 2026-12-09: the
    // pill row was "太丑了", it is an IDE-style popup with keyboard navigation there). Each box still
    // mirrors its string in a [TextFieldValue] — the dictionary needs the CARET to know which word is
    // being typed — and the STRING stays the source of truth (the prompt library, a handed-over recipe
    // and the weight rows all write it).
    val promptLibLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { r ->
        if (r.resultCode == android.app.Activity.RESULT_OK) {
            val text = r.data?.getStringExtra(com.abrah.nightmare.promptlib.PromptLibraryActivity.EXTRA_TEXT)
            val target = r.data?.getStringExtra(com.abrah.nightmare.promptlib.PromptLibraryActivity.EXTRA_TARGET)
            val append = r.data?.getBooleanExtra(com.abrah.nightmare.promptlib.PromptLibraryActivity.EXTRA_APPEND, true) ?: true
            if (!text.isNullOrBlank()) {
                if (target == com.abrah.nightmare.promptlib.PromptTarget.NEGATIVE.name) {
                    val old = negative.trim()
                    onNegativeChange(if (append && old.isNotEmpty()) "$old, $text" else text)
                } else {
                    val old = positive.trim()
                    onPositiveChange(if (append && old.isNotEmpty()) "$old, $text" else text)
                }
            }
        }
    }
    NmCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            CardTitle(stringResource(R.string.newui_prompt))
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Nm.priSoft,
                border = BorderStroke(1.dp, Nm.pri.copy(alpha = 0.25f)),
                modifier = Modifier
                    .onGloballyPositioned { libBtnBounds = it.boundsInRoot() }
                    .clip(RoundedCornerShape(999.dp))
                    .clickable {
                        val intent = Intent(ctx, com.abrah.nightmare.promptlib.PromptLibraryActivity::class.java)
                        with(com.abrah.nightmare.ui.PopOrigin) { intent.putOrigin(libBtnBounds) }
                        val opts = androidx.core.app.ActivityOptionsCompat.makeCustomAnimation(ctx, 0, 0)
                        promptLibLauncher.launch(intent, opts)
                    },
            ) {
                Text(
                    text = "📚 " + stringResource(R.string.promptlib_title),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Nm.pri,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        }
        PromptFieldWithCompletion(
            text = positive,
            onText = onPositiveChange,
            label = stringResource(R.string.newui_positive),
            minHeight = 96.dp,
            placeholder = { Text("1girl, solo, ...") },
        )
        // ⭐⭐ (the user, 2026-12-08: "在提示词区域增添快速调整权重功能使其可以快速
        // 调整个个tag的权重，负面提示词也需要") — one row under EACH field.
        PromptWeightRow(positive, onPositiveChange)
        PromptFieldWithCompletion(
            text = negative,
            onText = onNegativeChange,
            label = stringResource(R.string.newui_negative),
            minHeight = 64.dp,
        )
        PromptWeightRow(negative, onNegativeChange)
    }
}

/**
 * ⭐⭐⭐ A NEWUI prompt box with IDE-style tag completion (the user, 2026-12-09: "目前的样式太丑了，
 * 你应该知道idea等编程软件的tab补全那种展示样式吧？可以做成那种的").
 *
 * The box mirrors its string in a [TextFieldValue] so the caret is known; the string stays the source
 * of truth and an outside write (prompt library, handed-over recipe, weight rows) simply yields a
 * fresh value with the caret at the end — derived, never written during composition.
 *
 * ⚠ The search runs off the main thread: ~140k entries per keystroke is not a frame's work.
 * ⚠ [TagDictionary.active] is read on EVERY pass (a pref and a file length), never remembered: the
 * dictionary is normally downloaded in Settings and the screen comes back without recomposing from
 * scratch — a remembered `false` would keep the popup dead until the next launch.
 * ⚠ Keyboard navigation is a bonus, not the only way in: a soft keyboard sends text, not key
 * events, so every row is also tappable.
 */
// ⚠ `produceState` is flagged because the lint check cannot follow the write into
// the `withContext` block. The assignment below is unconditional: a blank word
// means an empty list, a word means the matches.
@Suppress("ProduceStateDoesNotAssignValue")
@Composable
private fun PromptFieldWithCompletion(
    text: String,
    onText: (String) -> Unit,
    label: String,
    minHeight: androidx.compose.ui.unit.Dp,
    placeholder: (@Composable () -> Unit)? = null,
) {
    val ctx = LocalContext.current
    var field by remember { mutableStateOf(TextFieldValue(text)) }
    val value = if (field.text == text) field else TextFieldValue(text, TextRange(text.length))
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val active = TagDictionary.active(ctx)
    val range = if (focused && active) TagDictionary.wordAt(value.text, value.selection.start) else null
    val word = range?.let { value.text.substring(it) }.orEmpty()
    val found by produceState(emptyList<TagDictionary.Suggestion>(), word, active) {
        // ⚠ `this.value` — the outer `value` (the mirrored TextFieldValue) would shadow the scope's.
        this.value = if (word.isBlank() || !active) emptyList() else withContext(Dispatchers.Default) {
            TagDictionary.ensureLoaded(ctx)
            TagDictionary.suggest(word)
        }
    }
    var selected by remember { mutableIntStateOf(0) }
    // ⭐ Esc closes the popup for THIS word only; typing anything else opens it again.
    var dismissed by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(word, found.size) { selected = 0 }
    val open = focused && range != null && found.isNotEmpty() && dismissed != word

    fun accept(s: TagDictionary.Suggestion) {
        val r = range ?: return
        val (done, caret) = TagDictionary.complete(value.text, r, s.tag)
        field = TextFieldValue(done, TextRange(caret))
        onText(done)
        runCatching { focus.requestFocus() }
    }

    OutlinedTextField(
        value = value,
        onValueChange = { v -> field = v; onText(v.text) },
        label = { Text(label) },
        placeholder = placeholder,
        modifier = Modifier.fillMaxWidth().heightIn(min = minHeight)
            .focusRequester(focus)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { ev ->
                if (!open || ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.DirectionDown -> { selected = (selected + 1) % found.size; true }
                    Key.DirectionUp -> { selected = (selected - 1 + found.size) % found.size; true }
                    Key.Enter, Key.NumPadEnter, Key.Tab -> { accept(found[selected.coerceIn(0, found.lastIndex)]); true }
                    Key.Escape -> { dismissed = word; true }
                    else -> false
                }
            },
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Nm.pri,
            unfocusedBorderColor = Nm.fld,
            focusedLabelColor = Nm.pri,
            unfocusedLabelColor = Nm.sub,
            cursorColor = Nm.pri,
            focusedTextColor = Nm.ink,
            unfocusedTextColor = Nm.ink,
        ),
        shape = RoundedCornerShape(12.dp),
    )
    if (open) TagCompletionPopup(found, selected.coerceIn(0, found.lastIndex), word) { s -> accept(s) }
}

/**
 * ⭐⭐ The completion list, drawn the way an IDE draws its popup: one row per candidate, the typed
 * fragment highlighted, the current row filled, the translation (or the matched alias) on the right
 * and a hint line at the bottom. ⚠ A plain [Column], not a LazyColumn — 12 rows, and a lazy list
 * measures badly next to a text field.
 */
@Composable
private fun TagCompletionPopup(
    found: List<TagDictionary.Suggestion>,
    selected: Int,
    word: String,
    onPick: (TagDictionary.Suggestion) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Nm.card,
        border = BorderStroke(1.dp, Nm.line),
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        // ⭐⭐ (the user, 2026-12-09: "标签补全犯了和权重一样的问题，列表一次滑倒底会导致画布直接滑倒底")
        // — the SAME guard the weight card uses: what the list cannot take stays inside the list.
        Column(Modifier.heightIn(max = 232.dp).nestedScroll(keepScrollInside).verticalScroll(rememberScrollState())) {
            found.forEachIndexed { i, s ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(if (i == selected) Nm.priSoft else androidx.compose.ui.graphics.Color.Transparent)
                        .clickable { onPick(s) }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = tagLine(s, word),
                        fontSize = 13.sp,
                        color = Nm.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1.4f),
                    )
                    val side = s.translation ?: s.alias?.replace('_', ' ')
                    if (!side.isNullOrBlank()) {
                        Text(
                            text = side,
                            fontSize = 11.sp,
                            color = Nm.sub,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(start = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

/** ⭐ One completion row's text: the tag with the typed fragment highlighted. */
private fun tagLine(s: TagDictionary.Suggestion, word: String): AnnotatedString {
    val shown = s.tag.replace('_', ' ')
    val typed = word.trim().replace('_', ' ')
    val at = if (typed.isEmpty()) -1 else shown.indexOf(typed, ignoreCase = true)
    return buildAnnotatedString {
        if (at < 0) {
            append(shown)
        } else {
            append(shown.substring(0, at))
            withStyle(SpanStyle(color = Nm.pri, fontWeight = FontWeight.Bold)) {
                append(shown.substring(at, at + typed.length))
            }
            append(shown.substring(at + typed.length))
        }
    }
}

// ── Prompt tag weights ────────────────────────────────────────────────────
//
// ⭐⭐ (2026-12-08, the user: *"在提示词区域增添快速调整权重功能使其可以快速调整
// 个个tag的权重，负面提示词也需要"*)
//
// ⚠ COLLAPSED BY DEFAULT: the prompt card is the most-read surface in the app,
// and the same request called the LoRA combo UI "太臃肿" — a row that is always
// there is a row that is always in the way. It costs one small pill until opened.

/** ⭐ One weightable piece of a prompt, and where it sits in the string. */
internal data class PromptTag(val start: Int, val end: Int, val text: String, val weight: Float?)

/** `(text:1.2)` / `[text:1.2]` — the two wrappers every prompt tool writes. */
private val WEIGHTED_TAG = Regex("^\\s*[(\\[]\\s*(.+?)\\s*:\\s*([0-9]*\\.?[0-9]+)\\s*[)\\]]\\s*$")

/** ⭐ A word inside a sentence — `(a b:1.2)`, `[a b:1.2]` or bare — so prose can be weighted word by word. */
private val WORD = Regex("""\([^()]*\)|\[[^\[\]]*\]|\S+""")
private val WEIGHTED_WORD = Regex("""^[(\[]\s*(.+?)\s*:\s*([0-9]*\.?[0-9]+)\s*[)\]]$""")

/**
 * ⭐⭐ How many words turn a chunk into a SENTENCE, not a tag (the user, 2026-12-09:
 * *"至于自然语言就不必增加权重了吧？但好像也需要"* — both halves are right: a CLIP
 * encoder weighs TOKENS, so one word of a sentence can be pushed, the whole
 * sentence cannot).
 */
private const val PROSE_WORDS = 6

/**
 * ⭐ Split one chunk of prompt into its tags. ⚠ A comma inside brackets is part
 * of the tag, not a separator — `(a, b:1.2)` is ONE tag, and splitting it would
 * rewrite half of a sentence as a weight.
 * ⚠ [offset] is where [text] starts inside the whole prompt: a tag's
 * [PromptTag.start] is an index into the PROMPT, so a rewrite can never land in
 * the wrong place.
 */
internal fun tagsIn(text: String, offset: Int): List<PromptTag> {
    val out = mutableListOf<PromptTag>()
    var depth = 0
    var start = 0
    fun flush(end: Int) {
        // ⭐ Trim the SPAN, not just the text: a rewrite replaces [start, end), and
        // keeping the spaces outside it is what leaves the rest of the prompt
        // byte-for-byte (`"a, b"` must not come back as `"a,(b:1.2)"`).
        var a = start
        var b = end
        while (a < b && text[a].isWhitespace()) a++
        while (b > a && text[b - 1].isWhitespace()) b--
        if (a >= b) return
        val raw = text.substring(a, b)
        val m = WEIGHTED_TAG.matchEntire(raw)
        if (m != null) {
            out += PromptTag(offset + a, offset + b, m.groupValues[1], m.groupValues[2].toFloatOrNull())
            return
        }
        val words = WORD.findAll(raw).toList()
        if (words.size < PROSE_WORDS) {
            out += PromptTag(offset + a, offset + b, raw, null)
            return
        }
        // ⭐ A sentence: offer its WORDS, so one of them can be pushed.
        for (w in words) {
            val at = offset + a + w.range.first
            val inner = WEIGHTED_WORD.matchEntire(w.value)
            if (inner != null) {
                out += PromptTag(at, at + w.value.length, inner.groupValues[1], inner.groupValues[2].toFloatOrNull())
            } else {
                out += PromptTag(at, at + w.value.length, w.value, null)
            }
        }
    }
    for (i in text.indices) {
        when (text[i]) {
            '(', '[', '{' -> depth++
            ')', ']', '}' -> if (depth > 0) depth--
            ',' -> if (depth == 0) { flush(i); start = i + 1 }
        }
    }
    flush(text.length)
    return out
}

/**
 * ⭐⭐ Where the CAPTION of a pasted MOSS layout draft sits in the prompt.
 *
 * ⚠⚠ A layout draft is NOT prompt (the user, 2026-12-09: *"moss的layout格式下
 * 可能会给格式也识别成一个tag"*). It is a JSON of
 * `"items":[{"label":…,"caption":…,"bbox":[…]}]`, and its commas would become a
 * dozen bogus tags whose "weights" rewrite the LAYOUT.
 *
 * ⚠ Hand-parsed on purpose, NOT through [com.abrah.nightmare.MossLayout.parse]:
 * that one runs on every keystroke here, and `org.json` on the JVM unit tests is
 * a stub — a draft would then silently fall back to "the whole JSON is prompt".
 *
 * @return null when this is not a draft, an EMPTY range when it is a draft with
 *         no caption, otherwise the caption's own span.
 */
internal fun layoutCaptionSpan(prompt: String): IntRange? {
    if ('{' !in prompt) return null
    val summary = prompt.indexOf("\"summary\"")
    if (summary < 0) return null
    val key = prompt.indexOf("\"caption\"", summary)
    if (key < 0) return IntRange.EMPTY
    val colon = prompt.indexOf(':', key)
    val open = if (colon < 0) -1 else prompt.indexOf('"', colon)
    if (open < 0) return IntRange.EMPTY
    var i = open + 1
    while (i < prompt.length) {
        val c = prompt[i]
        if (c == '\\') { i += 2; continue }
        if (c == '"') break
        i++
    }
    if (i >= prompt.length) return IntRange.EMPTY
    return (open + 1) until i
}

/** ⭐⭐ The tags of a whole prompt: the caption alone when a layout draft is pasted in. */
internal fun parseTags(prompt: String): List<PromptTag> {
    val span = layoutCaptionSpan(prompt)
    if (span != null) {
        if (span.isEmpty()) return emptyList()
        return tagsIn(prompt.substring(span.first, span.last + 1), span.first)
    }
    return tagsIn(prompt, 0)
}

/** ⭐ Rewrite ONE tag with [weight] (or bare, when null), leaving the rest byte-for-byte. */
internal fun setTagWeight(prompt: String, tag: PromptTag, weight: Float?): String {
    val core = tag.text.trim()
    if (core.isEmpty()) return prompt
    val piece = if (weight == null) core
    else "($core:" + com.abrah.nightmare.LoraSpec.number(weight.toDouble()) + ")"
    return prompt.substring(0, tag.start) + piece + prompt.substring(tag.end)
}

/** ⭐ A chip in the prompt card's own pill style (the 📚 library button). */
@Composable
private fun WeightChip(label: String, on: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (on) Nm.pri else Nm.priSoft,
        border = BorderStroke(1.dp, Nm.pri.copy(alpha = 0.25f)),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = if (on) androidx.compose.ui.graphics.Color.White else Nm.pri,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

/**
 * ⭐⭐ Keep a drag that STARTED on the tag list inside it (the user, 2026-12-09:
 * *"权重展开后一次性滑倒底会导致整个画布页面划到最下方，滑上同理"*).
 *
 * ⚠ Only the LEFTOVER is swallowed: the list still scrolls its own rows. What must
 * never happen is the chain handing the rest to the PAGE once the list has hit
 * its end — one fling and the whole canvas is at the bottom.
 * ⚠ A drag that starts on the notes, the card's edge or anywhere outside this
 * list is untouched, so the page can still be scrolled from around it.
 */
private val keepScrollInside = object : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = available
    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = available
}

/**
 * ⭐⭐ The weight quick-adjust for ONE prompt field: a pill that opens a CARD
 * listing every tag with its own −/+.
 *
 * ⚠ A card, not the old row of chips (the user, 2026-12-09: *"若是长tag就是一个
 * 问题，建议修改为点击后展开一个卡片，里面是tag这容易找"*): a chip truncates a
 * long tag, and a long tag is exactly the one that is hard to find.
 */
@Composable
private fun PromptWeightRow(prompt: String, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val tags = remember(prompt) { parseTags(prompt) }
    WeightChip(
        stringResource(if (open) R.string.prompt_weight_hide else R.string.prompt_weight_show),
        open,
    ) { open = !open }
    if (!open) return
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Nm.priSoft.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, Nm.line),
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(stringResource(R.string.prompt_weight_note_layout), fontSize = 11.sp, color = Nm.sub)
            Text(stringResource(R.string.prompt_weight_note_prose), fontSize = 11.sp, color = Nm.sub)
            Text(stringResource(R.string.prompt_weight_note_clip), fontSize = 11.sp, color = Nm.sub)
            if (tags.isEmpty()) {
                Text(stringResource(R.string.prompt_weight_empty), fontSize = 12.sp, color = Nm.sub)
                return@Column
            }
            Column(
                modifier = Modifier
                    .heightIn(max = 300.dp)
                    .nestedScroll(keepScrollInside)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                tags.forEach { t ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = t.text,
                            fontSize = 12.sp,
                            color = Nm.ink,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = t.weight?.let { com.abrah.nightmare.LoraSpec.number(it.toDouble()) } ?: "—",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (t.weight == null) Nm.sub else Nm.pri,
                        )
                        WeightChip("−", false) {
                            onChange(setTagWeight(prompt, t, ((t.weight ?: 1.0f) - 0.1f).coerceIn(0.1f, 2.0f)))
                        }
                        WeightChip("+", false) {
                            onChange(setTagWeight(prompt, t, ((t.weight ?: 1.0f) + 0.1f).coerceIn(0.1f, 2.0f)))
                        }
                        if (t.weight != null) {
                            WeightChip(stringResource(R.string.prompt_weight_clear), false) {
                                onChange(setTagWeight(prompt, t, null))
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── The post-processing maths ──────────────────────────────────────────────
//
// ⭐ Moved out of the panel file but NOT rewritten: these are image operations
// whose exact constants a person tuned against the engine's output. A refactor
// that "improves" a colour matrix changes what a picture looks like.

/**
 * The Default UI's auto colour correction: a per-channel percentile stretch —
 * the darks go darker, the brights brighter, a flat cast washes out — with the
 * gain capped so a near-flat picture is not amplified into noise.
 */
internal fun autoColour(src: android.graphics.Bitmap): android.graphics.Bitmap {
    val w = src.width
    val h = src.height
    val px = IntArray(w * h)
    src.getPixels(px, 0, w, 0, 0, w, h)
    val step = maxOf(1, px.size / 80000)
    val rh = IntArray(256); val gh = IntArray(256); val bh = IntArray(256)
    var n = 0
    for (i in px.indices step step) {
        val p = px[i]
        rh[(p shr 16) and 0xFF]++
        gh[(p shr 8) and 0xFF]++
        bh[p and 0xFF]++
        n++
    }
    fun bounds(hist: IntArray): Pair<Int, Int> {
        val loN = (n * 0.004).toInt()
        val hiN = (n * 0.996).toInt()
        var acc = 0
        var lo = 0
        var hi = 255
        for (v in 0..255) { acc += hist[v]; if (acc >= loN) { lo = v; break } }
        acc = 0
        for (v in 0..255) { acc += hist[v]; if (acc >= hiN) { hi = v; break } }
        return lo to hi
    }
    val (rLo, rHi) = bounds(rh)
    val (gLo, gHi) = bounds(gh)
    val (bLo, bHi) = bounds(bh)
    fun gain(lo: Int, hi: Int): Float = (255f / (hi - lo).coerceAtLeast(8)).coerceIn(1f, 2.0f)
    val rg = gain(rLo, rHi); val gg = gain(gLo, gHi); val bg = gain(bLo, bHi)
    val m = android.graphics.ColorMatrix(
        floatArrayOf(
            rg, 0f, 0f, 0f, -rLo * rg,
            0f, gg, 0f, 0f, -gLo * gg,
            0f, 0f, bg, 0f, -bLo * bg,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    val out = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(out).drawBitmap(
        src, 0f, 0f,
        android.graphics.Paint().apply { colorFilter = android.graphics.ColorMatrixColorFilter(m) },
    )
    return out
}

/**
 * The manual sliders: brightness → contrast → saturation → warmth, the ±60
 * maths the page used. Warmth: below 0 cooler (toward blue), above 0 warmer.
 */
internal fun applyAdjust(src: android.graphics.Bitmap, s: WbParams): android.graphics.Bitmap {
    if (s.adjBr == 0 && s.adjCo == 0 && s.adjSa == 0 && s.warm == 0) return src
    val br = android.graphics.ColorMatrix(
        floatArrayOf(
            1f, 0f, 0f, 0f, s.adjBr * 2.55f,
            0f, 1f, 0f, 0f, s.adjBr * 2.55f,
            0f, 0f, 1f, 0f, s.adjBr * 2.55f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    val c = 1f + s.adjCo / 100f
    val off = 127.5f * (1f - c)
    val co = android.graphics.ColorMatrix(
        floatArrayOf(
            c, 0f, 0f, 0f, off,
            0f, c, 0f, 0f, off,
            0f, 0f, c, 0f, off,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    val sa = android.graphics.ColorMatrix().apply { setSaturation(1f + s.adjSa / 100f) }
    val wf = s.warm / 100f
    val wm = android.graphics.ColorMatrix(
        floatArrayOf(
            1f + wf * 0.10f, 0f, 0f, 0f, wf * 6f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f - wf * 0.10f, 0f, -wf * 6f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    val m = android.graphics.ColorMatrix().apply {
        setConcat(br, co); setConcat(this, sa); setConcat(this, wm)
    }
    val out = android.graphics.Bitmap.createBitmap(
        src.width, src.height, android.graphics.Bitmap.Config.ARGB_8888,
    )
    android.graphics.Canvas(out).drawBitmap(
        src, 0f, 0f,
        android.graphics.Paint().apply { colorFilter = android.graphics.ColorMatrixColorFilter(m) },
    )
    return out
}
/**
 * ⭐ Builds JSON metadata of all current generation parameters to embed into PNG tEXt chunks.
 * ComfyUI-style parameter embedding.
 */
private fun buildMetaJson(s: WbParams, positive: String, negative: String, seed: Long): String {
    // ⭐ A fixed-canvas family (SDXL / SDXL Swap / Anima) renders its own square
    // and crops to `aspect`, so the size recorded in the picture must be the one
    // that actually came out — those families no longer send `width`/`height`
    // at all ([Engine.buildRequest]), and a recorded 512x512 next to a 1024x1024
    // picture is a lie the next "导入图参" would restore.
    val fixedSpec = ModelCatalog.byId(s.modelId)?.takeIf { it.fixedCanvas }
    val rendered = fixedSpec?.let { ModelCatalog.aspectTarget(s.aspect, it.native) ?: it.native }
    val obj = org.json.JSONObject().apply {
        put("app", "Nightmare")
        put("version", 1)
        put("modelId", s.modelId)
        put("scheduler", s.scheduler)
        put("positive", positive)
        put("negative", negative)
        put("steps", s.steps)
        put("cfg", s.cfg.toDouble())
        put("shift", s.shift.toDouble())
        put("seed", seed)
        put("width", rendered?.width ?: s.w)
        put("height", rendered?.height ?: s.h)
        put("aspect", s.aspect)
        put("denoise", s.denoise.toDouble())
        put("mode", s.mode)
        put("loras", s.loras.joinToString(",") { "${it.name}:${it.weight}" })
        put("pUps", s.pUps)
        put("pUps2", s.pUps2)
        put("pUpsModel", s.pUpsModel)
        put("pUps2Model", s.pUps2Model)
        put("pFace", s.pFace)
        put("pHands", s.pHands)
        put("pColor", s.pColor)
        put("adjOn", s.adjOn)
        put("adjBr", s.adjBr)
        put("adjCo", s.adjCo)
        put("adjSa", s.adjSa)
        put("warm", s.warm)
    }
    return obj.toString()
}
