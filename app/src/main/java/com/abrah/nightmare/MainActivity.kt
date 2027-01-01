package com.abrah.nightmare
import android.graphics.BitmapFactory

import com.abrah.nightmare.ui.StudioButton
import com.abrah.nightmare.ui.StudioOutlinedButton
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import com.abrah.nightmare.ui.LoraBrowserContent
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.abrah.nightmare.canvas.CanvasScreen
import com.abrah.nightmare.ui.MeasureTextStyle
import com.abrah.nightmare.ui.NoteTextStyle
import com.abrah.nightmare.ui.NightmareTheme
import com.abrah.nightmare.ui.ScreenHeader
import com.abrah.nightmare.ui.LibraryScreen
import com.abrah.nightmare.ui.ModelsScreen
import com.abrah.nightmare.ui.WorkflowsScreen

/** What the header shows: the build that produced this APK. */
val HARNESS_VERSION: String =
    "harness " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")"

/** ⚠ A [LanguageActivity]: the screen is drawn in the language chosen in Settings, whatever the phone hands it. */
class MainActivity : LanguageActivity() {

    /**
     * An op requested by intent, and a counter so the SAME op twice in a row
     * still fires twice.
     *
     * ⚠ This exists because driving the harness by tapping is genuinely unsafe:
     * the phone is in someone's hand, and a tap aimed at a screenshot taken
     * seconds ago lands wherever the screen has moved on to -- once, into the
     * user's Telegram. `mCurrentFocus` must be re-checked before every tap, and
     * the only way to make that rule cheap is to not need taps. See
     * notes/HANDOFF.md section 5.
     */
    private var pending by mutableStateOf<String?>(null)
    private var pendingNonce by mutableIntStateOf(0)

    /**
     * ⭐ Memory pressure, or the app leaving the screen: the segment models go
     * now rather than at their idle timeout (`segment/IdleRelease`). ⚠ Their
     * cached results stay, so nothing already drawn changes.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // ⭐ The resident checkpoint: out of sight arms [BackendIdle]'s grace
        // period — ⚠ a backstop only: [onStop] is what actually arrives on this
        // phone, UI_HIDDEN was never seen. Real pressure skips it. ⚠ TRIM_MEMORY_BACKGROUND is NOT
        // pressure — it is routine on leaving the screen, and treating it as
        // pressure would defeat the grace period for a trip to the photo picker.
        if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) BackendIdle.hidden()
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
            level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        ) {
            BackendIdle.pressure()
        }
        // ⭐ On the way out as well as under pressure: the pictures kept for a quick return are
        // exactly what the next app in the background needs, and the Activity is still attached here
        // ([AppViewModels]) — later, in a background process, it no longer is.
        if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
            level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        ) runCatching {
            androidx.lifecycle.ViewModelProvider(
                AppViewModels, androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.getInstance(application),
            )[HarnessViewModel::class.java].trimImagesForMemory()
        }
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        ) {
            // ⭐ All five, IP-Adapter included — it was missing here ([PictureModels]).
            PictureModels.releaseAll()
        }
    }

    /** ⭐ Back in front: a resident checkpoint stays ([BackendIdle]). */
    override fun onStart() {
        super.onStart()
        BackendIdle.visible()
        RunNotice.foreground = true
    }

    /**
     * ⭐⭐ Off the screen — Home, another app, the photo picker, recents: arms
     * [BackendIdle]'s grace period, the counterpart of [onStart]'s cancel.
     *
     * ⚠⚠ This used to be `onTrimMemory(TRIM_MEMORY_UI_HIDDEN)` alone, and on this
     * One UI phone that never arrived: with per-decision logging, 2026-09-28,
     * not one `hidden:` line in two sessions of leaving the app — so the
     * one-minute release shipped in 1.6.049 had never fired (a swipe on 1.6.052
     * held the model 3+ minutes). `onStop` is the activity's own callback and
     * always comes. ⚠ Not on a rotation, which stops and restarts at once.
     */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) BackendIdle.hidden()
        // ⭐ The autosave, flushed here: the view model outlives the activity ([AppViewModels]), so its onCleared no
        // longer runs when the app is closed.
        if (!isChangingConfigurations) runCatching {
            androidx.lifecycle.ViewModelProvider(
                AppViewModels, androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.getInstance(application),
            )[HarnessViewModel::class.java].flushAutosave()
        }
        RunNotice.foreground = false
    }

    /**
     * ⭐ Closed, not stepped away from — backed out of, or swiped from recents
     * with the process still up: the model goes now ([BackendIdle.exited]).
     * ⚠ Not on a rotation or other configuration change, which also destroys
     * this activity and comes straight back.
     */
    override fun onDestroy() {
        if (isFinishing && !isChangingConfigurations) BackendIdle.exited("the app was closed")
        super.onDestroy()
    }

    // ⭐ TouchProbe layer 1 (2026-11-06): the whole dispatch cost per event, in
    // the activity itself — a large `took=` while the screen refuses to scroll
    // means the main thread was saturated inside event dispatch.
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        val t0 = android.os.SystemClock.elapsedRealtimeNanos()
        val out = super.dispatchTouchEvent(ev)
        // ⭐ fix31 (friend's audit P1-1): the probe is diagnostic-only — release
        // builds skip the timestamp work and the log call entirely.
        if (com.abrah.nightmare.BuildConfig.PROBE) {
            com.abrah.nightmare.newui.TouchProbe.dispatch(ev, (android.os.SystemClock.elapsedRealtimeNanos() - t0) / 1000)
        }
        return out
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // ⭐ First: a Java crash's stack for the next launch's report ([CrashReport.installHandler]).
        CrashReport.installHandler(this)
        // ⭐⭐ The log archive, installed before anything can log: the
        // backend's output, the app's own lines and every run's log are
        // written to disk as they happen, so the exported report carries the
        // WHOLE history instead of the last few hundred lines (the user,
        // 2026-12-09: "导出的日志数据还是不够用").
        com.abrah.nightmare.LogArchive.install(this)
        // ⭐ TouchProbe (2026-11-06): the problem-4 black box — dispatch costs,
        // frame stalls, workbench scroll. Writes Download/NightmareProbe/touch.log
        // from one background thread; never blocks, never crashes the app.
        // ⭐ fix31 (friend's audit P1-1): PROBE-gated — release builds run with
        // no probe, no file writes, no Choreographer callback.
        if (com.abrah.nightmare.BuildConfig.PROBE) {
            com.abrah.nightmare.newui.TouchProbe.install(this)
            // ⭐ fix28 (external review): idempotent — onCreate can run again on
            // activity recreation, and the old direct postFrameCallback stacked one
            // never-ending self-reposting callback per recreation.
            com.abrah.nightmare.newui.TouchProbe.ensureFrameProbe()
        }
        enableEdgeToEdge()
        // ⭐ Enable High Refresh Rate (120Hz / 144Hz high refresh rates)
        runCatching {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                val disp = display
                if (disp != null) {
                    val maxMode = disp.supportedModes
                        .filter { it.refreshRate >= 89f }
                        .maxByOrNull { it.refreshRate }
                    if (maxMode != null) {
                        window.attributes = window.attributes.apply {
                            preferredDisplayModeId = maxMode.modeId
                        }
                    }
                }
            } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                window.attributes = window.attributes.apply {
                    preferredRefreshRate = 120f
                }
            }
        }
        // ⚠ Before anything composes or any op runs: NODE_TYPES reads
        // SelectedModel for its `model` default, and the backend launches
        // against it. Loading late would render the first graph against the
        // previous selection.
        SelectedModel.load(this)
        DeviceProbe.loadHmxVerdict(this)
        DitGpu.load(this)
        com.abrah.nightmare.canvas.RunProgress.load(this)
        // ⭐ The API, if it was left on (`api/ApiService.kt`).
        runCatching { com.abrah.nightmare.api.ApiService.syncWith(this) }
        // ⚠ Before NODE_TYPES is touched: the upscale node's default and its
        // dropdown read this cache, and an empty one makes a new node default to
        // an upscaler that may not be installed.
        UpscalerCatalog.refresh(this)
        // ⭐ Which checkpoints are on the phone, for the RECIPES: they are
        // built with no `Context` and must still prefer an installed model
        // over a 1 GB download (`Workflows.ctxKeyParams`).
        ModelCatalog.refreshInstalled(this)
        com.abrah.nightmare.segment.Segmenter.refresh(this)
        // ⚠⚠ The parser's twin of the line above, which was MISSING: without
        // it `Parser.installed` stayed false on every phone, so the mask window
        // never resolved a pick in the background and nothing auto-picked.
        com.abrah.nightmare.segment.Parser.refresh(this)
        com.abrah.nightmare.pose.PoseDetector.refresh(this)
        com.abrah.nightmare.detail.PartDetector.refresh(this)
        com.abrah.nightmare.pose.DepthEstimator.refresh(this)
        MaskDefaults.load(this)
        // ⭐ The DiT engine is a download too, since 1.5.502 — and an app
        // update wipes the older, APK-shipped copy out of the native dir.
        DitEngine.refresh(this)
        // ⭐ The video gate's remembered answer, before anything composes, so a
        // phone that cannot run video never draws a Video card for one frame.
        com.abrah.nightmare.npu.VideoGate.load(this, BuildConfig.VERSION_CODE)
        // ⚠ Before setContent: the theme decides the FIRST frame, and loading it
        // afterwards means a flash of the wrong palette on every cold start.
        Prefs.load(this)
        // ⚠ Off the main thread: the first load parses a ~3.6 MB tokenizer.json.
        // Nothing waits on it — the counts appear when it lands.
        val appCtx = applicationContext
        Thread { PromptTokens.ensureLoaded(appCtx) }.start()
        // ⚠ Only a fresh launch: a rotation or a relaunch from recents hands back the
        // SAME intent, which replayed the last adb op (`model_delete X`) every time.
        if (savedInstanceState == null) { takeOp(intent); takeExit(intent) }
        setContent {
            // ⚠⚠ Read from the view model, not from `Prefs` directly: the object
            // is a plain singleton with no Compose state, so a write to it would
            // change the value and recompose nothing.
            // ⭐ Process-scoped ([AppViewModels]): a finished activity no longer cancels a download or a render.
            val vm: HarnessViewModel = viewModel(
                viewModelStoreOwner = AppViewModels,
                factory = androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.getInstance(application),
            )
            // ⭐ Ask the chip once, at first launch (the user's call, 2026-09-17).
            androidx.compose.runtime.LaunchedEffect(Unit) { vm.probeVideoSupport() }
            // ⭐⭐ (the user, 2026-12-09: "每次打开软件自动检测一次是否有新版本，有的话提醒，没有的话就不提醒")
            // ⚠ Once per PROCESS ([UpdateChecker.claimAutoCheck]), so a rotation or a relaunch from
            // recents does not ask the network again, and a phone with no connection just gets null.
            val updateFound = remember { androidx.compose.runtime.mutableStateOf<com.abrah.nightmare.UpdateChecker.Release?>(null) }
            androidx.compose.runtime.LaunchedEffect(Unit) {
                if (!com.abrah.nightmare.UpdateChecker.claimAutoCheck()) return@LaunchedEffect
                val rel = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.abrah.nightmare.UpdateChecker.latest()
                }
                if (rel != null && com.abrah.nightmare.UpdateChecker.isNewer(rel.tag)) updateFound.value = rel
            }
            val dark = when (vm.theme) {
                Prefs.Theme.DARK, Prefs.Theme.BLACK -> true
                Prefs.Theme.LIGHT -> false
                Prefs.Theme.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
            }
            // ⚠⚠ The bar ICONS follow the app's theme, not the system's:
            // `enableEdgeToEdge` picks them from the system setting, so Light in
            // Settings on a dark-mode phone drew white icons on a white bar.
            val view = androidx.compose.ui.platform.LocalView.current
            androidx.compose.runtime.SideEffect {
                androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            NightmareTheme(
                darkTheme = dark,
                black = vm.theme == Prefs.Theme.BLACK,
                accent = vm.accent,
                customColor = vm.customAccentColor,
                customBackgroundActive = vm.customBackgroundPath != null,
                cardOpacity = vm.cardOpacity,
            ) {
                Box(Modifier.fillMaxSize()) {
                    if (vm.customBackgroundPath != null) {
                        val bgFile = androidx.compose.runtime.remember(vm.customBackgroundPath) { java.io.File(vm.customBackgroundPath ?: "") }
                        val bgBitmap = androidx.compose.runtime.remember(vm.customBackgroundPath) {
                            if (bgFile.exists()) android.graphics.BitmapFactory.decodeFile(bgFile.absolutePath)?.asImageBitmap() else null
                        }
                        if (bgBitmap != null) {
                            androidx.compose.foundation.Image(
                                bitmap = bgBitmap,
                                contentDescription = null,
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            androidx.compose.foundation.layout.Box(
                                Modifier
                                    .fillMaxSize()
                                    .background(
                                        if (dark) androidx.compose.ui.graphics.Color.Black.copy(alpha = vm.backgroundDim)
                                        else androidx.compose.ui.graphics.Color.White.copy(alpha = vm.backgroundDim)
                                    )
                            )
                        }
                    }
                    Surface(
                        Modifier.fillMaxSize(),
                        color = if (vm.customBackgroundPath != null) androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.colorScheme.background,
                    ) {
                        // ⭐ What a reportable ErrorNotice's share icon opens.
                        androidx.compose.runtime.CompositionLocalProvider(
                            com.abrah.nightmare.ui.LocalErrorReport provides vm::errorReport,
                            com.abrah.nightmare.ui.LocalBlankDiagnose provides vm::diagnoseBlank,
                            com.abrah.nightmare.ui.LocalUseEnabled provides vm.canUse,
                            // ⭐⭐⭐ The WHOLE log, written to a file for the share.
                            com.abrah.nightmare.ui.LocalFullLogFile provides vm::fullLogFile,
                        ) {
                            ExitGuard(vm)
                            HarnessScreen(op = pending, nonce = pendingNonce, vm = vm)
                            // ⭐⭐ The new-version card (the user, 2026-12-09): never forced — the
                            // card itself carries "skip" and "update".
                            updateFound.value?.let { rel ->
                                com.abrah.nightmare.ui.UpdateDialog(rel) { updateFound.value = null }
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * ⚠ Required, not belt-and-braces. `am start` on an activity that is already
     * running delivers here and NOT to onCreate, so without this the second
     * scripted op of a session is silently dropped -- which looks exactly like
     * an op that ran and did nothing.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeOp(intent)
        takeExit(intent)
    }

    private fun takeOp(intent: Intent?) {
        intent ?: return
        // ⚠⚠ Ops arrive ONLY through the `.HarnessEntry` alias, which the manifest guards
        // with DUMP (the shell holds it, no installed app can): this activity is the
        // exported launcher, so any app could otherwise send `op model_delete`.
        if (intent.component?.className != "$packageName.HarnessEntry") return
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val op = intent.getStringExtra(EXTRA_OP) ?: return
        intent.removeExtra(EXTRA_OP)
        // ⚠ The `arg` extra too, as `OpService` reads it — it was dropped here,
        // so a foreground `dit_bench t2i,20` arrived with no arguments (2026-10-06).
        pending = op + (intent.getStringExtra(OpService.EXTRA_ARG)?.let { "$it" } ?: "")
        pendingNonce++
    }

    companion object {
        /**
         * `adb shell am start -n com.abrah.nightmare/.HarnessEntry --es op start`
         *
         * Ops: start, stop, health, encode_text, vae_decode, sample, graph.
         */
        const val EXTRA_OP = "op"

        /** The notification's Exit ([BackendKeepAliveService]). */
        const val EXTRA_EXIT = "exit"
    }

    /** ⭐ The notification's Exit ([BackendKeepAliveService]): handed to the composition, which asks if busy. */
    private val exitRequest = androidx.compose.runtime.mutableIntStateOf(0)

    private fun takeExit(intent: Intent?) {
        intent ?: return
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (!intent.getBooleanExtra(EXTRA_EXIT, false)) return
        intent.removeExtra(EXTRA_EXIT)
        exitRequest.intValue++
    }

    /** ⭐ Closed for real: the task leaves recents and [onDestroy] lets the model go ([BackendIdle.exited]). */
    private fun closeApp() = finishAndRemoveTask()

    /**
     * ⭐ Back on the home screen while a download or render runs, and the notification's Exit (a tester, 2026-12-01:
     * "pressing back just exits the app … I was downloading WAN and it got nuked"). Back used to finish the activity,
     * which cleared the view model and cancelled its download. Now, busy, Back goes to the background like Home, with
     * no question (the user, 2026-12-02: "it will run in background with notif anyway"): the activity and its jobs
     * live on under the keep-alive. Idle, Back leaves as before. Only the notification's Exit asks, when busy:
     * Keep running, or Stop and exit.
     *
     * ⚠ Composed BEFORE the screen, so its Back callback is registered first and every sheet, dialog and drawer
     * handler composed after it wins over it.
     */
    @Composable
    private fun ExitGuard(vm: HarnessViewModel) {
        var asking by remember { mutableStateOf(false) }
        BackHandler(enabled = vm.working) { moveTaskToBack(true) }
        val request = exitRequest.intValue
        androidx.compose.runtime.LaunchedEffect(request) {
            if (request == 0) return@LaunchedEffect
            if (vm.working) asking = true else closeApp()
        }
        if (asking) androidx.compose.material3.AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.exit_busy_title)) },
            text = { Text(stringResource(R.string.exit_busy_body)) },
            confirmButton = {
                com.abrah.nightmare.ui.StudioButton(onClick = { asking = false; moveTaskToBack(true) }) {
                    Text(stringResource(R.string.exit_keep_running))
                }
            },
            dismissButton = {
                androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    com.abrah.nightmare.ui.StudioOutlinedButton(onClick = { asking = false }) { Text(stringResource(R.string.cancel)) }
                    com.abrah.nightmare.ui.StudioOutlinedButton(onClick = { asking = false; vm.stopAll(); closeApp() }) {
                        Text(stringResource(R.string.exit_stop_and_exit))
                    }
                }
            },
        )
    }
}

@Composable
fun HarnessScreen(
    op: String? = null,
    nonce: Int = 0,
    vm: HarnessViewModel = viewModel(),
) {
    // ⭐ The "Save flow" ask, which opens the canvas's own save dialog (the drawer it served is gone, 2026-11-04).
    var saveRequest by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    // ⭐ …and the "Save, then open" answer of the unsaved-flow dialog raises the same one.
    // ⚠ Against the last ask HANDLED, saved across recreation: `saveAsk` only grows and the
    // VM outlives a rotation, so `> 0` reopened the Save dialog on every config change.
    var seenSaveAsk by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(vm.saveAsk) }
    LaunchedEffect(vm.saveAsk) { if (vm.saveAsk > seenSaveAsk) { seenSaveAsk = vm.saveAsk; saveRequest++ } }
    // ⭐⭐ A sidebar tap's destination is composed two frames later, after the sidebar has gone
    // (the user, 2026-10-09: "delay when i click models … i can see it disappear late").
    val shellScope = androidx.compose.runtime.rememberCoroutineScope()
    val openLater: (() -> Unit) -> Unit = { open ->
        shellScope.launch {
            androidx.compose.runtime.withFrameNanos { }
            androidx.compose.runtime.withFrameNanos { }
            open()
        }
    }
    // One probe on open. A harness that makes you press a button to learn
    // whether anything is running wastes the first second of every session.
    // ⚠ Skipped when this composition was started BY an op. Both effects run on
    // first composition, checkBackend() takes the view model's `busy` latch
    // first, and runOp then loses it -- the op is dropped with "already
    // running" and the harness looks like it ignored the intent. Measured
    // 2026-09-08: this is exactly what "start backend ignored" was. An op
    // supersedes the opening probe rather than racing it.
    LaunchedEffect(Unit) { if (nonce == 0 || op == null) vm.checkBackend() }
    // Keyed on the nonce, not the op: the same op asked for twice is two
    // requests, and a LaunchedEffect keyed on the string alone would run once.
    LaunchedEffect(nonce) { if (nonce > 0 && op != null) vm.runOp(op) }

    // ⚠ Two screens behind one switch rather than two activities: the canvas
    // and the harness share a view model, and therefore one executor, one image
    // store and one backend. Two activities would mean two of each, and a graph
    // run from the canvas would not be cached for the harness or the reverse.
    // ⚠ Loaded when the canvas is first shown, not at app start: reading the
    // file needs the node types, and resolving those builds the QuickJS runtime.
    LaunchedEffect(vm.showCanvas) { if (vm.showCanvas) vm.restoreWorkflow() }

    // ⭐⭐ The load readout, polled while the canvas is up.
    //
    // ⚠⚠ POLLED rather than pushed, because the number worth seeing is the one
    // DURING a render — free RAM falls as the UNet stages in, and that is the
    // whole point of showing it. A value refreshed only on backend up/down
    // would sit still through the twenty-four seconds it is describing.
    //
    // ⚠ Every 2 s, and it is one `ActivityManager.getMemoryInfo` plus a
    // `File.length()`. ⚠ Stops when the canvas is not showing, so it costs
    // nothing behind the library or in the background.
    LaunchedEffect(vm.showCanvas, vm.canvasView) {
        // ⭐ fix28 (external review): NEWUI draws no RAM readout, and refreshLoad
        // does main-thread system calls (ActivityManager.getMemoryInfo) plus a
        // graph walk — a recurring 2 s hitch on the very screen whose scrolls
        // were under investigation. Skip the poll there entirely.
        if (vm.canvasView == com.abrah.nightmare.MainView.NEWUI) return@LaunchedEffect
        while (vm.showCanvas) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                vm.refreshLoad()
            }
            kotlinx.coroutines.delay(2_000)
        }
    }

    // ⭐ Notifications asked once, after the view choice: a download's progress and its keep-alive live there.
    com.abrah.nightmare.ui.AskNotifyOnceAtLaunch(ready = !vm.askView && vm.startOffer == null)

    // ⭐ Send a picture into a flow — from the canvas viewer or Results, so drawn
    // here, above both. ⚠ Before the unsaved-flow confirm in the view model's
    // order of events: choosing a flow here may raise that one next.
    // ⭐⭐ First launch: which view to open on (the user's call, 2026-10-08). Changeable in Settings.
    // ⭐ GitHub #101: a finished sweep offers to go through its pictures, keep or delete each; Results' Review does
    // the same for a selection. Over every screen, as a sweep ends wherever the person is.
    vm.reviewOffer?.let { ids ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = vm::dismissReviewOffer,
            title = { Text(stringResource(R.string.review_offer_title, ids.size)) },
            text = { Text(stringResource(R.string.review_offer_body)) },
            confirmButton = {
                com.abrah.nightmare.ui.StudioButton(onClick = { vm.startReview(ids) }) { Text(stringResource(R.string.review_offer_yes)) }
            },
            dismissButton = {
                com.abrah.nightmare.ui.StudioOutlinedButton(onClick = vm::dismissReviewOffer) { Text(stringResource(R.string.review_offer_later)) }
            },
        )
    }
    vm.reviewing?.let { ids ->
        com.abrah.nightmare.ui.ReviewSheet(
            ids = ids,
            imageFor = vm::resultImage,
            onDelete = vm::deleteReviewed,
            onClose = vm::closeReview,
        )
    }
    if (vm.askView) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.view_ask_title)) },
            text = { Text(stringResource(R.string.view_ask_body)) },
            confirmButton = {
                com.abrah.nightmare.ui.StudioButton(onClick = { vm.chooseDefaultView(MainView.NEWUI) }) {
                    Text(stringResource(R.string.view_ask_newui))
                }
            },
        )
    } else vm.startOffer?.let {
        com.abrah.nightmare.ui.StartModelDialog(it, DeviceProbe.caps(), vm::chooseStartModel)
    }

    vm.pendingSend?.let { s ->
        com.abrah.nightmare.ui.SendToDialog(
            choices = s,
            onCurrent = vm::sendToCurrent,
            onRecipe = vm::sendToRecipe,
            onSaved = vm::sendToSaved,
            onDismiss = vm::cancelSend,
        )
    }

    // ⭐⭐ A model's licence, asked before its download starts ([HarnessViewModel.installModel]): MiniMax H3's
    // territories and terms, the full text one tap away. Over every screen, as the download can start from any.
    vm.pendingLicence?.let { spec ->
        val licence = spec.licence ?: return@let
        val uri = androidx.compose.ui.platform.LocalUriHandler.current
        androidx.compose.material3.AlertDialog(
            onDismissRequest = vm::declineLicence,
            title = { Text(stringResource(licence.titleRes)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(licence.termsRes))
                    com.abrah.nightmare.ui.StudioTextButton(onClick = { uri.openUri(licence.url) }) {
                        Text(stringResource(R.string.licence_read))
                    }
                }
            },
            confirmButton = {
                com.abrah.nightmare.ui.StudioButton(onClick = vm::acceptLicence) { Text(stringResource(R.string.licence_accept)) }
            },
            dismissButton = {
                com.abrah.nightmare.ui.StudioOutlinedButton(onClick = vm::declineLicence) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    // ⚠ Checked BEFORE the canvas: the models screen is reachable from both,
    // and a user who has no model at all needs it before either is any use.
    // ⭐⭐ ONE library screen, two tabs. Models and Flows were separate full
    // screens reached from separate buttons, so moving between them cost three
    // taps -- and they are the same question asked twice.
    // ⭐⭐⭐ **The canvas is ALWAYS drawn** — the library and Settings are
    // pull-down SHEETS over it since 2026-09-26 (the user's call: no ✕,
    // "pull down to close" like the node sheet — [com.abrah.nightmare.ui.PullDownSheet]).
    // ⚠ They used to REPLACE the canvas, so it was torn down and rebuilt on
    // every trip to Models; now it stays composed underneath.
        // ⭐⭐ The LoRA import, launched from a node's picker rather than from
        // the Settings tab — `canvas/LoraPicker.kt`'s Add button. ⚠ Same wide
        // filter and the same validator as the Settings one: `.safetensors` has
        // no registered MIME type, so the EXTENSION is what validates
        // ([HarnessViewModel.importLora]).
        val canvasLoraPicker = rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
        ) { uri -> if (uri != null) vm.importLora(uri) }
        val scrambleLauncher = rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
        ) { /* Return from Scramble */ }
        val reversePromptLauncher = rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
        ) { r ->
            if (r.resultCode == android.app.Activity.RESULT_OK) {
                val prompt = r.data?.getStringExtra(com.abrah.nightmare.reverse.ReversePromptActivity.EXTRA_PROMPT)
                if (!prompt.isNullOrBlank()) {
                    vm.wbPromptBridge?.let { bridge ->
                        bridge.onPositive?.invoke(prompt)
                        // ⭐⭐⭐ (2026-12-05) A layout that came back from the
                        // canvas is sized by the canvas: move the workbench's
                        // size to it, or the boxes land on a different shape.
                        val w = r.data?.getIntExtra(com.abrah.nightmare.reverse.ReversePromptActivity.EXTRA_WIDTH, -1) ?: -1
                        val h = r.data?.getIntExtra(com.abrah.nightmare.reverse.ReversePromptActivity.EXTRA_HEIGHT, -1) ?: -1
                        if (w > 0 && h > 0) bridge.onDraftSize?.invoke(w, h)
                        // ⚠ A prompt that IS a layout needs the MOSS switch on,
                        // or it would be sent as a plain prompt.
                        val trimmed = prompt.trim()
                        if (trimmed.startsWith("{") && trimmed.contains("\"items\"")) {
                            bridge.onMossOn?.invoke(true)
                        }
                        vm.toast("✨ 已将反推提示词填入画布！")
                    }
                }
            }
        }
        // ⭐⭐⭐ The prompt library (2026-12-05): the person picks a preset (or
        // rolls a wildcard) and it lands in the prompt box — the negative box
        // when the snippet is marked negative.
        val promptLibraryLauncher = rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
        ) { r ->
            if (r.resultCode == android.app.Activity.RESULT_OK) {
                val text = r.data?.getStringExtra(com.abrah.nightmare.promptlib.PromptLibraryActivity.EXTRA_TEXT)
                if (!text.isNullOrBlank()) {
                    val target = r.data?.getStringExtra(com.abrah.nightmare.promptlib.PromptLibraryActivity.EXTRA_TARGET)
                    val append = r.data?.getBooleanExtra(com.abrah.nightmare.promptlib.PromptLibraryActivity.EXTRA_APPEND, false) ?: false
                    val negative = target == com.abrah.nightmare.promptlib.PromptTarget.NEGATIVE.name
                    vm.wbPromptBridge?.let { bridge ->
                        if (negative) {
                            val old = bridge.negative.trim()
                            bridge.onNegative?.invoke(if (append && old.isNotEmpty()) "$old, $text" else text)
                        } else {
                            val old = bridge.positive.trim()
                            bridge.onPositive?.invoke(if (append && old.isNotEmpty()) "$old, $text" else text)
                        }
                        vm.toast(
                            if (negative) "✨ 已将词库内容填入负面提示词！"
                            else "✨ 已将词库内容填入提示词！",
                        )
                    }
                }
            }
        }
        // ⭐⭐⭐ 漫画工坊 (Manga Studio): the studio compiles a MOSS Layout storyboard
        // and hands it back, so it lands in the workbench prompt with the MOSS switch on.
        val mangaStudioLauncher = rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
        ) { r ->
            if (r.resultCode == android.app.Activity.RESULT_OK) {
                val prompt = r.data?.getStringExtra(com.abrah.nightmare.manga.MangaStudioActivity.EXTRA_PROMPT)
                if (!prompt.isNullOrBlank()) {
                    vm.wbPromptBridge?.let { bridge ->
                        bridge.onPositive?.invoke(prompt)
                        // ⚠ A compiled layout is NOT a plain prompt: without the MOSS
                        // switch it would be sent as prose.
                        bridge.onMossOn?.invoke(true)
                        vm.toast("✨ 已将漫画分镜提示词填入工作台，请确认后点击生成")
                    }
                }
            }
        }
        val galleryLauncher = rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
        ) { r ->
            if (r.resultCode == android.app.Activity.RESULT_OK) {                val prompt = r.data?.getStringExtra(com.abrah.nightmare.gallery.OnlineGalleryActivity.EXTRA_PROMPT)
                val negative = r.data?.getStringExtra(com.abrah.nightmare.gallery.OnlineGalleryActivity.EXTRA_NEGATIVE)
                var applied = false
                if (!prompt.isNullOrBlank()) {
                    vm.wbPromptBridge?.let { bridge ->
                        val old = bridge.positive.trim()
                        bridge.onPositive?.invoke(if (old.isNotEmpty()) "$old, $prompt" else prompt)
                        applied = true
                    }
                }
                if (!negative.isNullOrBlank()) {
                    vm.wbPromptBridge?.let { bridge ->
                        val old = bridge.negative.trim()
                        bridge.onNegative?.invoke(if (old.isNotEmpty()) "$old, $negative" else negative)
                        applied = true
                    }
                }
                if (applied) {
                    vm.toast("✨ 已将画廊提示词应用到画布！")
                }
            }
        }
        // ⭐⭐ How the app died last time, if it did — null on an ordinary
        // launch, which is nearly every launch (`CrashReport`). Drawn on the
        // FIRST screen, because the person who needs it is the one who just
        // watched the app vanish.
        vm.crashReport?.let { r ->
            com.abrah.nightmare.ui.CrashNotice(r, onDismiss = vm::dismissCrashReport, resumable = vm.resumePending)
        }
        vm.missingModel?.let { m -> MissingModelDialog(m, vm) }
        // ⭐⭐ 条目 16：HTP 卡片点开的设备信息弹窗（与设置页的 DeviceSheet 同一个）。
        if (vm.showDeviceInfo) {
            com.abrah.nightmare.ui.DeviceSheet(vm.deviceCaps, onDismiss = { vm.setDeviceInfoVisible(false) })
        }
        // ⭐ Saved #8051: the face editor a Results picture asked for, once its model landed ([HarnessViewModel.askFaceModel]).
        vm.faceEditReady?.let { r ->
            com.abrah.nightmare.ui.FaceEditFor(r, vm::resultImage, vm::faceEditResult, vm::toast) { vm.faceEditShown() }
        }
        vm.diagnosis?.let { d ->
            com.abrah.nightmare.ui.DiagnoseDialog(d.step, d.total, d.what, d.report, onCancel = vm::cancelDiagnose, onClose = vm::closeDiagnosis)
        }
        // ⭐ GitHub #33: a kept picture's parts matched to the open flow's nodes.
        vm.pendingTransfer?.let { items ->
            com.abrah.nightmare.ui.TransferDialog(
                items = items,
                targetsFor = vm::transferTargets,
                onApply = vm::applyTransfer,
                onDismiss = vm::cancelTransfer,
            )
        }
        // ⭐⭐ Which upscaler, asked on the canvas — the SAME chooser Results
        // opens ([com.abrah.nightmare.ui.UpscalePicker]), so a person meets one
        // dialog wherever they start an upscale from.
        vm.upscaleNodePick?.let { node ->
            com.abrah.nightmare.ui.UpscalePicker(
                upscalers = vm.upscalerRows,
                onPick = { id, scale -> vm.upscaleFromNode(node, id, scale) },
                // ⭐ So the scales past the cap are dimmed, as Results' are.
                width = vm.upscaleNodeSize?.first,
                height = vm.upscaleNodeSize?.second,
                // ⚠ No `askToNotify` here: that helper is scoped to the library
                // branch, and this dialog is on the canvas. An upscale started
                // here shows its progress on the canvas, not in a notification.
                onInstall = vm::installUpscaler,
                onDismiss = vm::cancelUpscaleNode,
            )
        }
        // ⭐⭐ Get LoRAs — opened from a node's LoRA list, on that node's family
        // (`docs/LORA-BROWSER.md`). The SAME pull-down sheet as Models and
        // Settings; it opens over the picker, which re-reads `_loras` on
        // [HarnessViewModel.loraEpoch] when it comes back.
        vm.loraBrowser?.let { target ->
            com.abrah.nightmare.ui.PullDownSheet(onDismiss = vm::closeLoraBrowser) {
                LoraBrowserContent(
                    initialTarget = target,
                    installed = vm.loraRows.map { it.name }.toSet(),
                    fetch = vm.loraFetch,
                    fetchError = vm.loraFetchError,
                    // ⚠ One download at a time, whatever is downloading (§8.1).
                    busy = vm.working,
                    civitaiKey = vm.civitaiKey,
                    mature = vm.matureContent,
                    onSaveKey = vm::chooseCivitaiKey,
                    onDownload = vm::downloadLora,
                    onCancel = vm::cancelModelInstall,
                )
            }
        }
        // ⭐⭐ Every picture the graph can make without the NPU, kept current
        // as the user works -- the chosen photo on `load_image`, the framed one
        // on `crop`. ⚠ The trigger lives in `HarnessViewModel.updateCanvas`
        // rather than in a `LaunchedEffect` here, because a canvas edit can
        // arrive from the headless ops too, and a preview that was only correct
        // when a screen happened to be composed would be a second answer to
        // "what does this node hold".
        // ⚠ `busy` too: a run that ends while the question is up leaves nothing to stop.
        if (vm.confirmCancel && vm.busy) {
            com.abrah.nightmare.canvas.StopRunDialog(
                elapsedMs = vm.runElapsedMs(), onStop = vm::cancelRun, onKeep = vm::dismissCancel,
            )
        }
        CanvasScreen(
            state = vm.canvas,
            types = vm.nodeTypes,
            // ⭐⭐ The SAME import the Settings tab runs, reachable from the
            // node that wants it — `canvas/LoraPicker.kt`. ⚠ A second launcher
            // rather than a shared one because `rememberLauncherForActivityResult`
            // is composition-scoped and these two screens are never composed
            // together; both call the one `HarnessViewModel.importLora`.
            onImportLora = { canvasLoraPicker.launch(arrayOf("application/octet-stream", "*/*")) },
            onBrowseLoras = vm::openLoraBrowser,
            // ⭐ The SAME delete Settings → Add-ons runs, from the node's ⋮.
            onDeleteLora = vm::deleteLora,
            loraEpoch = vm.loraEpoch,
            // ⭐⭐ Enlarge what an output made — it opens the SAME upscaler
            // chooser Results uses, then edits the flow and Runs.
            onUpscaleNode = vm::offerUpscaleNode,
            onApplyPostNow = vm::applyPostNow,
            detailsOfNode = vm::detailsOfNode,
            onDropEnlargement = vm::dropEnlargement,
            onDropReceived = vm::dropReceived,
            // ⭐⭐ The segmenter, offered where the checkbox that needs it is.
            // ⚠ Re-read on `vm.working`, which is what changes while an install
            // runs — without a dependency the row would still say "not
            // installed" after the download finished.
            onInstallSegmenter = vm::installSegmenter,
            onDeleteSegmenter = vm::deleteSegmenter,
            onCancelSegmenter = vm::cancelModelInstall,
            // ⭐⭐⭐ **Read off `segmenterRow`, which is STATE.**
            //
            // ⚠⚠⚠ It was `remember(vm.working) { Segmenter.isInstalled(…) }`,
            // and neither `installSegmenter` nor `deleteSegmenter` touches
            // `working` — so the key never changed, the snapshot never
            // recomputed, and the row went on saying "not downloaded" after a
            // download and "Delete" after a delete. Reported from the phone
            // 2026-09-22 as *"not even the delete btn works"*: it worked, and
            // nothing on screen said so. ⇒ `segmenterRow` is a
            // `mutableStateOf` that `refreshSegmenter()` rewrites, and both
            // paths call it.
            segmenterRow = vm.segmenterRow,
            segmenterInstalled = vm.segmenterRow?.installed == true,
            // ⭐⭐ The parser, on exactly the same terms — STATE, not a
            // `remember` snapshot. The note above is why.
            onInstallParser = vm::installParser,
            onDeleteParser = vm::deleteParser,
            onCancelParser = vm::cancelModelInstall,
            parserRow = vm.parserRow,
            poseRow = vm.poseRow,
            onInstallPose = vm::installPose,
            onDeletePose = vm::deletePose,
            wholeBody = com.abrah.nightmare.canvas.ToolHandle(vm.wholeBodyRow, vm::installWholeBody, vm::deleteWholeBody),
            depthRow = vm.depthRow,
            onInstallDepth = vm::installDepth,
            onDeleteDepth = vm::deleteDepth,
            cnRows = vm.cnRows,
            onInstallControlNet = vm::installControlNet,
            onDeleteControlNet = vm::deleteControlNet,
            parserInstalled = vm.parserRow?.installed == true,
            // ⭐ Video hidden from Add node where the chip refused it (VideoGate).
            paletteTypes = if (com.abrah.nightmare.npu.VideoGate.hidden) {
                vm.nodeTypes.filterKeys { it != com.abrah.nightmare.npu.VideoGate.VIDEO_TYPE }
            } else vm.nodeTypes,
            status = vm.canvasStatus,
            busy = vm.busy,
            image = vm.image,
            onGesture = vm::updateCanvas,
            onRun = vm::runCanvasOrBatch,
            onBatch = vm::openBatch,
            batchProgress = vm.batchProgress,
            onCancelBatch = vm::cancelBatchRun,
            armedSweeps = vm.armedSweeps,
            onReleaseSweep = vm::releaseSweep,
            onBack = { vm.setCanvasVisible(false) },
            runError = vm.runError,
            onDismissRunError = vm::dismissRunError,
            runLog = vm.runLog,
            onCloseRunLog = vm::clearRunLog,
            modelLabel = vm.modelLabel,
            backendUp = vm.backend == BackendState.UP,
            // ⚠ A flow opened from Results has a name now, so the run bar
            // stops reading "unsaved flow" for a graph that plainly came from
            // somewhere. Saved name first, then the result's, then neither.
            flowName = vm.activeFlow.name ?: vm.openedResultName ?: "unsaved flow",
            flowDirty = vm.activeFlow.dirty,
            ram = vm.load?.let { l ->
                com.abrah.nightmare.ui.ramLine(shellLoadOf(l, vm.modelLabel))
            },
            saveRequest = saveRequest,
            onModels = { vm.setModelsVisible(true) },
            onWorkflows = { vm.setWorkflowsVisible(true) },
            onResults = { vm.setResultsVisible(true) },
            // ⚠ The FLOW view, also while a library sheet is up: the canvas stays itself behind it.
            mainView = vm.canvasView,
            // A library destination is up (canvasView then differs from mainView), Settings, or the LoRA browser.
            covered = !vm.mainView.isCanvas || !vm.showCanvas || vm.loraBrowser != null,
            onView = vm::openDestination,
            nodesVertical = vm.nodesVertical,
            hideChat = vm.hideChat,
            // [LOCAL-NEWUI 2026-11-05] the web workbench, mounted as the fourth view's body.
            // ⭐ (2026-11-05, ninth round, re-re-marking) The top bar is gone on
            // NEWUI; the Results entry moved into the workbench's source row.
            newUiContent = {
                val flowImporter = rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                ) { uri -> if (uri != null) vm.importWorkflow(uri) }
                com.abrah.nightmare.newui.NewUiScreen(
                    onBrowseLoras = vm::openLoraBrowser,
                    onDeleteLora = vm::deleteLora,
                    onSaveWorkflow = { saveRequest++ },
                    // ⭐⭐ 条目 16：HTP 与运行位置卡片（RunBarCards）的回调。
                    onRunOn = vm::setRunOn,
                    onShowDevice = { vm.setDeviceInfoVisible(true) },
                    onKept = { bmp, seed, meta, ms -> vm.keepResultFromNewUi(bmp, seed, meta, ms) },
                    promptBridgeHost = { vm.wbPromptBridge = it },
                    onOpenSavedWorkflows = {
                        vm.closeSettingsMenu()
                        vm.setCanvasVisible(true)
                        vm.setWorkflowsVisible(true)
                    },
                    onImportWorkflow = {
                        flowImporter.launch(arrayOf("application/json", "application/octet-stream", "*/*"))
                    },
                    // ⭐ (#28) the workbench's post-upscale model chooser.
                    // ⚠ No `askToNotify` here: that helper is scoped to the library
                    // branch; this row is on the canvas, like UpscalePicker at :748.
                    upscalers = vm.upscalerRows,
                    onInstallUpscaler = vm::installUpscaler,
                )
            },
            // [LOCAL-NEWUI 2026-11-05, ninth round] the workbench's flows entry.
            onFlows = { vm.showView(com.abrah.nightmare.MainView.FLOWS) },
            // ⭐⭐ AGENT view retired (the user, 2026-11-25): no agentContent.
            imageFor = vm::imageFor,
            // ⚠⚠ Not `onGesture` for these: a whole state captured at composition
            // time and written back late REVERTS the graph. See
            // `HarnessViewModel.editCanvas` -- it cost the chosen photo and the
            // dragged crop rect, both on sheet dismissal.
            onEdit = vm::editCanvas,
            onEditMask = vm::editMask,
            onTapMask = vm::tapMask,
            onPickMask = vm::pickMask,
            onTranslate = vm::translatePrompt,
            onDescribe = vm::describePicture,
            onEnhance = if (com.abrah.nightmare.vlm.VisionDescriber.offered) vm::enhancePrompt else null,
            onCancelRun = vm::requestCancelRun,
            onSetResolution = vm::setNodeResolution,
            onSetAspect = vm::selectAspect,
            validateWorkflowName = vm::workflowNameError,
            onClearImage = vm::clearImage,
            onSaveDrawing = vm::saveDrawing,
            onBlankPicture = { vm.blankPicture(it) },
            onSetVideoModel = vm::setVideoModel,
            swapFlows = androidx.compose.runtime.remember(vm.canvas.workflow.graph, vm.openedRecipeId) { vm.swapFlows() },
            onSwapFlow = vm::swapFlow,
            onInspectNode = vm::inspectNode,
            onSaveImage = vm::saveImage,
            onShareImage = vm::shareNodeImage,
            onSendImage = vm::offerSendImage,
            onKeepImage = vm::toggleKeepResult,
            // ⭐ Same action, one flag different — [PictureActions] has the table.
            onStarImage = { id -> vm.toggleKeepResult(id, favourite = true) },
            isFavourite = { id -> vm.isFavourite(id) },
            keepDisabledReason = vm.keepDisabledReason,
            // ⚠⚠ Toasted as well as logged: a dimmed button whose reason
            // reached only the run log did nothing visible when tapped
            // (2026-09-27) — Results already toasts its own refusals.
            onDisabledAction = { why -> vm.say(why); vm.toast(why) },
            isKept = vm::isKept,
            onClearOutput = vm::clearOutput,
            onSave = { name -> vm.saveWorkflowAs(name) },
            onSaveDismiss = vm::cancelOpenAfterSave,
            savedAs = vm.currentWorkflowName,
            suggestedName = vm.suggestedFlowName(),
            // ⚠⚠⚠ **INSTALLED only** — downloaded or imported, nothing else.
            //
            // ⚠⚠ This is a REVERSAL, and both halves were the user's call on the
            // same day. It first listed every catalogue entry with the absent
            // ones labelled `· not installed`, so that someone looking for SDXL
            // could tell a missing FEATURE from a missing MODEL. With fifteen
            // checkpoints and two installed, that made a picker where thirteen
            // of fifteen entries were refusals — asked for as *"only show
            // downloaded/imported models thank you very much"*, 2026-09-15.
            //
            // ⚠ What that reasoning was protecting is now carried by the Models
            // tab, which lists the whole catalogue and is one tap away; a node's
            // picker is for choosing between what the phone can actually run.
            installedModels = vm.modelRows
                .filter { it.installed }
                .map {
                    com.abrah.nightmare.canvas.CheckpointChoice(
                        it.spec.id, it.spec.label, it.spec.family,
                    )
                },
            onSetModel = vm::setNodeModel,
            plannedLoads = vm.plannedLoads,
            pendingSwap = vm.pendingSwap,
            onConfirmSwap = vm::confirmSwap,
            onCancelSwap = vm::cancelSwap,
        )
        // ⭐ The sweep builder. ⚠ A dialog over the canvas for the same reason
        // the device sheet is one: it is answering a question about the graph
        // you are looking at.
        if (vm.batch != null) {
            com.abrah.nightmare.canvas.BatchSheet(
                graph = vm.canvas.workflow.graph,
                types = vm.nodeTypes,
                onDismiss = vm::closeBatch,
                onRun = { spec -> vm.closeBatch(); vm.runBatch(spec) },
            )
        }

    // ⭐⭐⭐ The sidebar. ⚠ Drawn by whatever is on top: the canvas, or — through the sheet's
    // `overlay` — the open sheet, which is its own window and covers anything the activity draws.
    // One lambda, so the places cannot differ. ⚠⚠ Every destination CLOSES the other sheet first:
    // Settings asked for from inside Models used to open behind it and look dead (the user,
    // 2026-10-10: "settings cant be opened from models/flows/results").
    // ⭐⭐⭐ Which slot the bottom bar lights: derived from the SAME state the
    // screens read (mainView + showCanvas), so the bar can never disagree with
    // what is on screen. The canvas views (AGENT/NODES/GRAPH) all light CANVAS:
    // they are three views of one flow, not three destinations.
    val dest = when {
        vm.settingsMenuOpen || vm.settingsPage != null -> com.abrah.nightmare.ui.BottomDest.SETTINGS
        vm.mainView == com.abrah.nightmare.MainView.MODELS -> com.abrah.nightmare.ui.BottomDest.MODELS
        vm.mainView == com.abrah.nightmare.MainView.FLOWS -> com.abrah.nightmare.ui.BottomDest.FLOWS
        vm.mainView == com.abrah.nightmare.MainView.RESULTS -> com.abrah.nightmare.ui.BottomDest.RESULTS
        else -> com.abrah.nightmare.ui.BottomDest.CANVAS
    }
    // ⭐⭐ THE SHELL NAVIGATION, now the bar alone (2026-11-04: "将侧边的抽屉栏删掉
    // 吧，不需要了"). The drawer is retired: its three destinations live on the
    // bar, Settings and Device moved there too (Device from Settings, ⭐
    // below), and Save flow stays on the canvas top bar where it always was.
    val sidebar: @Composable () -> Unit = {
        // ⭐⭐⭐ The floating pill bottom bar (the user's mock, 2026-11-04: exteraGram's
        // capsule) — the PRIMARY navigation, now the ONLY shell. Composed here so
        // every surface draws it: the canvas composes this lambda directly, and
        // every sheet passes it as its `overlay` (a sheet is its own window, so
        // the bar must ride INSIDE it to be visible).
        //
        // ⭐  The old shell navigation rules apply unchanged: every destination
        // closes the other sheet first (2026-10-10), and the open is deferred two
        // frames via openLater so the sheet's close animation is not seen late.
        //
        // ⭐⭐ The Settings menu's scrim and the menu itself are composed around the bar,
        // so the bar draws OVER the dimmed canvas and stays live: a tap on another slot
        // both closes this menu and does that slot's job.
        com.abrah.nightmare.ui.SettingsMenuScrim(
            open = vm.settingsMenuOpen,
            onDismiss = vm::closeSettingsMenu,
        )
        com.abrah.nightmare.ui.MoreMenuScrim(
            open = vm.moreMenuOpen,
            onDismiss = { vm.closeMoreMenu() },
        )
        com.abrah.nightmare.ui.NightmareBottomBar(
            selected = dest,
            // ⚠⚠ Every slot closes the menu FIRST: a tap on another slot means
            // "leave Settings", not "leave Settings open behind Models".
            onCanvas = { vm.closeSettingsMenu(); vm.closeMoreMenu(); vm.closeLibrary(); vm.setCanvasVisible(true) },
            onModels = { vm.closeSettingsMenu(); vm.closeMoreMenu(); vm.setCanvasVisible(true); vm.setModelsVisible(true) },
            onFlows = { vm.closeSettingsMenu(); vm.closeMoreMenu(); vm.setCanvasVisible(true); vm.setWorkflowsVisible(true) },
            onResults = { vm.closeSettingsMenu(); vm.closeMoreMenu(); vm.setCanvasVisible(true); vm.setResultsVisible(true) },
            onSettings = {
                // ⭐ Close any open card/sheet before opening settings, eliminating overlap!
                vm.closeLibrary()
                vm.closeMoreMenu()
                vm.openSettingsMenu()
            },
            onAnchor = { vm.noteBarAnchor(it) },
            modelsBusy = vm.importing != null,
            hideFlows = (vm.canvasView == com.abrah.nightmare.MainView.NEWUI),
            onMore = {
                vm.closeSettingsMenu()
                vm.closeLibrary()
                vm.openMoreMenu()
            },
        )
        // ⭐⭐ The list itself, over the bar's Settings slot and clear of it.
        com.abrah.nightmare.ui.SettingsMenu(
            open = vm.settingsMenuOpen,
            onPick = { page -> vm.openSettingsPage(page) },
            onFull = { vm.openSettingsPage(null) },
            onAnchor = { vm.noteSettingsAnchor(it) },
        )
        // ⭐⭐ The More menu card over the bar's More slot (aitag.win online gallery).
        // ⚠ HarnessScreen is a top-level composable — `this@MainActivity` does not
        // resolve here; capture the context from the CompositionLocal instead.
        val galleryCtx = androidx.compose.ui.platform.LocalContext.current
        val popOpts = androidx.core.app.ActivityOptionsCompat.makeCustomAnimation(galleryCtx, 0, 0)
        com.abrah.nightmare.ui.MoreMenu(
            open = vm.moreMenuOpen,
            onDismiss = { vm.closeMoreMenu() },
            onOpenGallery = { rect ->
                vm.closeMoreMenu()
                val intent = android.content.Intent(galleryCtx, com.abrah.nightmare.gallery.OnlineGalleryActivity::class.java)
                with(com.abrah.nightmare.ui.PopOrigin) { intent.putOrigin(rect) }
                galleryLauncher.launch(intent, popOpts)
            },
            onOpenScramble = { rect ->
                vm.closeMoreMenu()
                val intent = android.content.Intent(galleryCtx, com.abrah.nightmare.scramble.ImageScrambleActivity::class.java)
                with(com.abrah.nightmare.ui.PopOrigin) { intent.putOrigin(rect) }
                scrambleLauncher.launch(intent, popOpts)
            },
            onOpenReversePrompt = { rect ->
                vm.closeMoreMenu()
                val intent = android.content.Intent(galleryCtx, com.abrah.nightmare.reverse.ReversePromptActivity::class.java)
                with(com.abrah.nightmare.ui.PopOrigin) { intent.putOrigin(rect) }
                reversePromptLauncher.launch(intent, popOpts)
            },
            onOpenPromptLibrary = { rect ->
                vm.closeMoreMenu()
                val intent = android.content.Intent(galleryCtx, com.abrah.nightmare.promptlib.PromptLibraryActivity::class.java)
                with(com.abrah.nightmare.ui.PopOrigin) { intent.putOrigin(rect) }
                promptLibraryLauncher.launch(intent, popOpts)
            },
            // ⭐⭐⭐ 漫画工坊: the studio syncs the canvas size, so the storyboard it
            // plans fits the very canvas the workbench will render.
            onOpenMangaStudio = { rect ->
                vm.closeMoreMenu()
                val wb = com.abrah.nightmare.newui.core.WbParams.load(galleryCtx)
                val intent = android.content.Intent(galleryCtx, com.abrah.nightmare.manga.MangaStudioActivity::class.java)
                    .putExtra(com.abrah.nightmare.manga.MangaStudioActivity.EXTRA_WIDTH, wb.w)
                    .putExtra(com.abrah.nightmare.manga.MangaStudioActivity.EXTRA_HEIGHT, wb.h)
                with(com.abrah.nightmare.ui.PopOrigin) { intent.putOrigin(rect) }
                mangaStudioLauncher.launch(intent, popOpts)
            },
        )
    }
    // ⭐⭐ Models / Flows / Results are SHEETS over the canvas again, like Settings (the user's call
    // 2026-10-10, reversing Violet Studio's destinations-under-the-shell of 2026-10-08).
    // ⚠ The sheet handles Back itself (its Dialog's dismiss), so the gesture never leaves the app.
    com.abrah.nightmare.ui.DestCardSheet(visible = vm.libraryOpen, onDismiss = vm::closeLibrary) {
            // ⭐⭐ Asked AT the first Download, not at launch: that is the
            // moment the answer means something. Android 13+ drops every
            // notification silently without it, and the shade is where a
            // 4 GB download is watched once the screen is off.
            val askToNotify = com.abrah.nightmare.ui.rememberNotifyAsk()
            // ⭐ The flow importer, for the Flows "+" in the sheet's header (the user, 2026-10-23: the + like Models,
            // not a card at the end of the list). ⚠ Its own launcher: a flow and a model accept different files.
            val flowPicker = rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
            ) { uri -> if (uri != null) vm.importWorkflow(uri) }
            LibraryScreen(
                tab = vm.libraryTab,
                onTab = vm::switchLibraryTab,
                showTabs = false,
                modelsAction = {
                    com.abrah.nightmare.ui.ImportButton(enabled = !vm.working) { vm.importOpen = true }
                },
                // ⚠ `application/octet-stream` alongside the real type: plenty of providers hand a file over as
                // octet-stream, and filtering on the exact type greys out the file the user came to pick.
                flowsAction = {
                    com.abrah.nightmare.ui.ImportButton(enabled = !vm.working) {
                        flowPicker.launch(arrayOf("application/json", "application/octet-stream"))
                    }
                },
                models = {
                    // ⭐⭐ The ONE import picker (the Models "+", 2026-10-14): the file says what it is
                    // ([HarnessViewModel.importAny]). ⚠⚠ The NAME is captured before the picker
                    // opens and held here, because `rememberLauncherForActivityResult` hands back
                    // only a `Uri`. ⚠ `OpenDocument` rather than `GetContent`: a durable,
                    // re-readable Uri for a copy that takes minutes. ⚠ `*/*`: `.safetensors`,
                    // `.gguf` and `.bin` have no registered MIME type, and a zip often arrives as
                    // `application/octet-stream`.
                    // ⚠ Saveable: the picker round trip can recreate the activity.
                    var importName by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
                    val importPicker = rememberLauncherForActivityResult(
                        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                    ) { uri ->
                        // ⚠ Null is a CANCEL, not a failure. Saying nothing is right.
                        if (uri != null) vm.importAny(uri, importName)
                    }
                    // ⚠ `.safetensors` has no registered MIME type, so providers
                    // hand it back as `application/octet-stream` at best — same
                    // reasoning as the zip picker above.
                    val embeddingPicker = rememberLauncherForActivityResult(
                        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                    ) { uri -> if (uri != null) vm.importEmbedding(uri) }
                    // ⚠ Same reasoning: `.bin` has no registered MIME type either.
                    ModelsScreen(
                        onRename = vm::renameModel,
                        onFreeSpace = vm::cleanDuplicates,
                        onRunOn = vm::setRunOn,
                        onTestNpu = { vm.diagnoseBlank(it.id) },
                        onToggleSpeed = vm::toggleMossSpeed,
                        rows = vm.modelRows,
                        // ⚠ Read again with the rows: the first backend start measures the chip, a Run on pick moves a route.
                        recommended = remember(vm.modelRows) { Recommended.picks() },
                        // ⚠ The OR: this screen's buttons mean "the app is doing
                        // something long", which is what [working] is for.
                        busy = vm.working,
                        error = vm.modelError,
                        onDismissError = vm::dismissModelError,
                        onInstall = { askToNotify(); vm.installModel(it) },
                        onCancel = vm::cancelModelInstall,
                        onDelete = vm::deleteModel,
                        onSelect = vm::askUse,
                        pendingUse = vm.pendingUse,
                        recipes = com.abrah.nightmare.canvas.RECIPES,
                        onConfirmUse = vm::confirmUse,
                        onCancelUse = vm::cancelUse,
                        // ⭐ Use on the other two KINDS of model. Neither selects
                        // anything globally; both open a flow that uses them.
                        onUseUpscaler = { vm.askUseUpscaler(it) },
                        onUseVideo = vm::askUseVideo,
                        importing = vm.importing,
                        importProgress = vm.importProgress,
                        importOpen = vm.importOpen,
                        onCloseImport = { vm.importOpen = false },
                        onImportFile = { name ->
                            importName = name
                            vm.importOpen = false
                            importPicker.launch(arrayOf("*/*"))
                        },
                        familyAsk = vm.familyAsk != null,
                        onAnswerFamily = vm::importAsFamily,
                        upscalers = vm.upscalerRows,
                        onInstallUpscaler = { askToNotify(); vm.installUpscaler(it) },
                        onDeleteUpscaler = vm::deleteUpscaler,
                        segmenter = vm.segmenterRow,
                        onInstallSegmenter = { askToNotify(); vm.installSegmenter() },
                        onDeleteSegmenter = vm::deleteSegmenter,
                        parser = vm.parserRow,
                        onInstallParser = { askToNotify(); vm.installParser() },
                        onDeleteParser = vm::deleteParser,
                        pose = vm.poseRow,
                        onInstallPose = { askToNotify(); vm.installPose() },
                        onDeletePose = vm::deletePose,
                        interp = vm.interpRow,
                        onInstallInterp = { askToNotify(); vm.installInterp() },
                        onDeleteInterp = vm::deleteInterp,
                        wholeBody = vm.wholeBodyRow,
                        onInstallWholeBody = { askToNotify(); vm.installWholeBody() },
                        filter = vm.filterRow,
                        onInstallFilter = { askToNotify(); vm.installFilter() },
                        onDeleteFilter = vm::deleteFilter,
                        onDeleteWholeBody = vm::deleteWholeBody,
                        detailer = vm.detailerRow,
                        onInstallDetailer = { askToNotify(); vm.installDetailer() },
                        onDeleteDetailer = vm::deleteDetailer,
                        livePortrait = vm.livePortraitRow,
                        onInstallLivePortrait = { askToNotify(); vm.installLivePortrait() },
                        onUseLivePortrait = vm::askUseLivePortrait,
                        onDeleteLivePortrait = vm::deleteLivePortrait,
                        depth = vm.depthRow,
                        onInstallDepth = { askToNotify(); vm.installDepth() },
                        onDeleteDepth = vm::deleteDepth,
                        describe = vm.describeRows,
                        onInstallDescribe = { askToNotify(); vm.installDescribe(it) },
                        onDeleteDescribe = vm::deleteDescribe,
                        controlnets = vm.cnRows,
                        onInstallControlNet = { askToNotify(); vm.installControlNet(it) },
                        onDeleteControlNet = vm::deleteControlNet,
                        // ⭐ Mr.J's tab: his Hugging Face read live ([MrjCatalog]).
                        mrjRows = vm.mrjRows,
                        mrjStatus = vm.mrjStatus,
                        mrjStale = vm.mrjStale,
                        onLoadMrj = vm::loadMrj,
                        onInstallMrj = { askToNotify(); vm.installMrj(it) },
                        onDeleteMrj = vm::deleteMrj,
                        onUseMrj = vm::useMrj,
                        video = vm.videoRow.takeIf { !com.abrah.nightmare.npu.VideoGate.hidden },
                        wans = vm.wanRows,
                        onUseWan = vm::askUseWan,
                        onInstallVideo = { askToNotify(); vm.installVideoModels() },
                        onDeleteVideo = vm::deleteVideoModels,
                        onProbeVideo = vm::probeVideoSupport,
                    )
                },
                results = {
                    com.abrah.nightmare.ui.ResultsScreen(
                        // ⭐⭐ What the filter beside Favourites reads.
                        tagsOf = vm::resultTags,
                        groups = vm.keptGroups,
                        results = vm.kept,
                        favouritesOnly = vm.favouritesOnly,
                        onFavouritesOnly = vm::showFavouritesOnly,
                        onToggleFavourite = vm::toggleResultFavourite,
                        thumbnailFor = vm::thumbnailFor,
                        onOpenFlow = { vm.openResultFlow(it.id) },
                        transferFor = vm::infoTransferFor,
                        diagnoseFor = vm::diagnoseFor,
                        logFor = vm::runLogOf,
                        onView = { r, shown -> vm.viewResult(r, shown) },
                        onDelete = { vm.deleteResult(it.id) },
                        onDiskBytes = vm.keptBytes,
                        selected = vm.selectedResults,
                        onToggleSelect = { vm.toggleResultSelected(it.id) },
                        onSelectAll = vm::toggleSelectAllResults,
                        onRetainSelection = vm::retainResultSelection,
                        onClearSelection = vm::clearResultSelection,
                        onDeleteSelected = vm::deleteSelectedResults,
                        onDeleteGroup = vm::deleteResultGroup,
                        onSaveSelected = vm::saveSelectedResults,
                        onSave = { vm.saveResultsToGallery(listOf(it.id)) },
                        onSaveGroup = { g -> vm.saveResultsToGallery(g.items.map { it.id }) },
                        onShareFlow = { vm.shareResultFlow(it.id) },
                        imageFor = vm::resultImage,
                        unreadable = vm::resultUnreadable,
                        detailsFor = vm::detailsOf,
                        onUpscale = { r, u, s -> vm.upscaleResult(r.id, u, s) },
                        onUltraFix = vm::ultrafixResult,
                        onEditFace = vm::faceEditResult,
                        onEditFaceAsk = vm::askFaceModel,
                        upscalers = vm.upscalerRows,
                        onInstallUpscaler = { askToNotify(); vm.installUpscaler(it) },
                        upscaling = vm.upscalingResult,
                        onShareResults = { ids, asFlow -> vm.shareResults(ids, asFlow) },
                        onToast = vm::toast,
                        onStarSelected = vm::starSelectedResults,
                        onSendTo = { vm.offerSendResult(it.id) },
                    )
                },
                flows = {
                    WorkflowsScreen(
                        recipes = com.abrah.nightmare.canvas.RECIPES.filter {
                            !com.abrah.nightmare.npu.VideoGate.hidden ||
                                it.id !in com.abrah.nightmare.npu.VideoGate.VIDEO_RECIPES
                        },
                        saved = vm.savedWorkflows,
                        error = vm.workflowError,
                        onDismissError = vm::dismissWorkflowError,
                        onOpenRecipe = { r ->
                            vm.openRecipe(r)
                            com.abrah.nightmare.newui.core.WbParams.lastPickedMode = r.id
                            vm.setWorkflowsVisible(false)
                        },
                        onOpenSaved = vm::openSaved,
                        onDeleteSaved = vm::deleteSaved,
                        onRenameSaved = vm::renameWorkflow,
                        onShareSaved = vm::shareSavedWorkflow,
                    )
                },
            )
            // ⭐ A kept picture full screen, over the library. ⚠ Inside the
            // library branch, because that is where it is opened from and back
            // must return to the list rather than to the canvas.
            //
            // ⚠⚠⚠ **In its OWN WINDOW (a `Dialog`), not beside LibraryScreen.**
            // Since the library became a [PullDownSheet] (1.6.014–1.6.042) this
            // block is a `ModalBottomSheet`'s content, which is a COLUMN: the
            // viewer was laid out BELOW a LibraryScreen that already fills the
            // height, so tapping a picture composed a viewer nobody could see.
            // Reported 2026-09-27 as *"the fullscreen isnt working"*. The sheet
            // is itself a window, so nothing in the activity can draw over it;
            // a Dialog can. Back is the Dialog's `onDismissRequest`.
            vm.viewingResult?.let { _ ->
                if (vm.viewingSet.isNotEmpty()) androidx.compose.ui.window.Dialog(
                    onDismissRequest = { vm.closeResult() },
                    properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
                ) {
                    // ⚠ Sized by the window's real frame, not the display —
                    // the full-height Dialog trap ([rememberDialogHeight]).
                    val viewerHeight = com.abrah.nightmare.canvas.rememberDialogHeight()
                    Box(Modifier.fillMaxWidth().height(viewerHeight)) { com.abrah.nightmare.ui.ResultViewer(
                        onToggleFavourite = vm::toggleResultFavourite,
                        items = vm.viewingSet,
                        startIndex = vm.viewingIndex,
                        // ⚠ The FULL picture, not the list thumbnail: this is the
                        // surface where the detail is the point.
                        imageFor = { id -> vm.resultImage(id) },
                        // ⭐ Shown while the full decode is still in flight —
                        // both are async now, so this fills the gap rather than
                        // leaving a blank page for however long that takes.
                        thumbnailFor = { id -> vm.thumbnailFor(id) },
                        unreadable = vm::resultUnreadable,
                        detailsFor = vm::detailsOf,
                        transferFor = vm::infoTransferFor,
                        diagnoseFor = vm::diagnoseFor,
                        logFor = vm::runLogOf,
                        onDismiss = { vm.closeResult() },
                        onOpenFlow = { r -> vm.closeResult(); vm.openResultFlow(r.id) },
                        onDelete = { r -> vm.deleteResult(r.id) },
                        onSave = { r -> vm.saveResultsToGallery(listOf(r.id)) },
                        onShare = { r -> vm.shareResultImage(r.id) },
                        onSendTo = { r -> vm.offerSendResult(r.id) },
                        // ⭐⭐ The same upscale the Results row offers, from the
                        // viewer — one picker, one refusal, one in-flight name.
                        upscalers = vm.upscalerRows,
                        upscaling = vm.upscalingResult,
                        onUpscale = { r, u, s -> vm.upscaleResult(r.id, u, s) },
                        onUltraFix = vm::ultrafixResult,
                        onEditFace = vm::faceEditResult,
                        onEditFaceAsk = vm::askFaceModel,
                        onInstallUpscaler = { askToNotify(); vm.installUpscaler(it) },
                        onToast = vm::toast,
                    ) }
                }
            }
        }

    val settingsPage = vm.settingsPage
    com.abrah.nightmare.ui.SettingsCardSheet(
        visible = settingsPage != null,
        anchorY = vm.settingsAnchor,
        onDismiss = { vm.setCanvasVisible(true) },
    ) { if (settingsPage != null) SettingsSheetBody(vm = vm, onlyPage = settingsPage) }
    com.abrah.nightmare.ui.DestCardSheet(
        visible = !vm.showCanvas && settingsPage == null && !vm.libraryOpen,
        onDismiss = { vm.setCanvasVisible(true) },
    ) { SettingsSheetBody(vm = vm, onlyPage = null) }
    // ⭐ The bar, composed ONCE, in the main window (2026-11-06): every
    // destination is a card in THIS window — the bar keeps its real position
    // (no sheet window, no sunken insets).
    // ⭐ fix32: composed AFTER the two card sheets — composition order IS
    // hit-test order (later siblings are hit first), so the bar stays live
    // while a card is up: one tap on a slot both switches the destination and
    // drops the card (the card's `visible` flag falls by state; no scrim tap
    // needed). Before, the card layers won the hit test over the bar's slots.
    sidebar()
    if (vm.showCanvas) {
        return
    }
}

/**
 * ⭐⭐⭐ The Settings sheet's BODY, extracted so the SAME body can be drawn two ways
 * (the user, 2026-11-05): inside the pull-down [com.abrah.nightmare.ui.PullDownSheet]
 * for the whole screen, and inside the floating [com.abrah.nightmare.ui.SettingsCardSheet]
 * for one page the menu picked.
 *
 * ⚠⚠ **The pickers are declared HERE, not by the caller.** A sheet is its own
 * window and its own composition; a launcher hoisted out of it would be
 * re-registered on every open and its result could land after the sheet was gone.
 * Declared inside, each open gets its own and the result returns to the composition
 * that asked for it.
 */
@Composable
private fun SettingsSheetBody(vm: HarnessViewModel, onlyPage: Int?) {
        val settingsEmbeddingPicker = rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
        ) { uri -> if (uri != null) vm.importEmbedding(uri) }
        // ⚠ Same reasoning again: `.safetensors` has no registered MIME type, so
        // the filter has to be wide and the EXTENSION is what validates
        // ([HarnessViewModel.importLora]).
        // ⭐ Tag autocomplete's CSVs: which dictionary the picker is for, captured before it opens.
        // ⚠ Saveable: lost across a recreation mid-pick, a translation CSV imported as the main dictionary.
        var tagPickTranslation by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        val tagPicker = rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
        ) { uri -> if (uri != null) vm.importTags(uri, tagPickTranslation) }
        LaunchedEffect(Unit) { vm.refreshTags() }
        val settingsLoraPicker = rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
        ) { uri -> if (uri != null) vm.importLora(uri) }
        // ⭐ Whether this app is exempt from Doze/App Standby battery
        // optimisation — the belt-and-suspenders half of the background-kill fix
        // ([BackendKeepAliveService]'s foreground service is the main one). Not a
        // ViewModel field: it is OS state this app does not own, so it is read
        // fresh from PowerManager rather than cached and drifting.
        // ⚠ Re-read on RESUME, not just once: the only way it changes is the user
        // granting it from the system dialog this screen launches, and that
        // dialog closes back into this same Activity.
        val appCtx = androidx.compose.ui.platform.LocalContext.current
        var batteryUnrestricted by androidx.compose.runtime.remember {
            mutableStateOf(
                (appCtx.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager)
                    .isIgnoringBatteryOptimizations(appCtx.packageName)
            )
        }
        val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
        androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                    vm.storageAccessReturned()
                    vm.refreshApi()
                    batteryUnrestricted =
                        (appCtx.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager)
                            .isIgnoringBatteryOptimizations(appCtx.packageName)
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
        androidx.compose.runtime.LaunchedEffect(Unit) { vm.refreshApi(); vm.refreshUpscalers() }
        val askApiNotify = com.abrah.nightmare.ui.rememberNotifyAsk()
        val allowLan = com.abrah.nightmare.ui.rememberLanAsk(settings = true) { vm.refreshApi() }
        val bgPicker = rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.GetContent(),
        ) { uri -> if (uri != null) vm.processAndSetBackground(appCtx, uri) }
        com.abrah.nightmare.ui.SettingsScreen(
            theme = vm.theme,
            onTheme = vm::chooseTheme,
            accent = vm.accent,
            onAccent = vm::chooseAccent,
            customColor = vm.customAccentColor,
            onCustomColor = vm::chooseCustomAccent,
            onResetCustomColor = vm::resetCustomAccent,
            customBackgroundPath = vm.customBackgroundPath,
            backgroundDim = vm.backgroundDim,
            cardOpacity = vm.cardOpacity,
            onPickBackground = { bgPicker.launch("image/*") },
            onClearBackground = { vm.clearCustomBackground(appCtx) },
            onBackgroundDim = vm::setBackgroundDim,
            onCardOpacity = vm::setCardOpacity,
            batteryUnrestricted = batteryUnrestricted,
            onRequestBatteryUnrestricted = {
                // ⚠⚠ The DIRECT request, not just a link to the settings list —
                // sideload distribution means the Play policy gating this intent
                // does not apply (CLAUDE.md), and the whole point is to save the
                // user from hunting through Battery settings for this app by name.
                val intent = android.content.Intent(
                    android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    android.net.Uri.parse("package:${appCtx.packageName}"),
                )
                // ⚠ Some ROMs removed this screen: ActivityNotFoundException, as the storage-access sibling guards.
                runCatching { appCtx.startActivity(intent) }
            },
            loras = vm.loraRows,
            onImportLora = {
                settingsLoraPicker.launch(arrayOf("application/octet-stream", "*/*"))
            },
            onDeleteLora = vm::deleteLora,
            embeddings = vm.embeddingRows,
            onImportEmbedding = {
                settingsEmbeddingPicker.launch(arrayOf("application/octet-stream", "*/*"))
            },
            onDeleteEmbedding = vm::deleteEmbedding,
            downloadBase = vm.downloadBase,
            onDownloadBase = vm::chooseDownloadBase,
            // ⭐ The LoRA browser's two settings (`docs/LORA-BROWSER.md`).
            civitaiKey = vm.civitaiKey,
            onCivitaiKey = vm::chooseCivitaiKey,
            // ⭐ GitHub #189: the model behind each upscale button.
            upscalerChoices = vm.upscalerChoices,
            upscalerRows = vm.upscalerRows,
            onChooseUpscaler = vm::chooseUpscaler,
            shareName = vm.shareName,
            onShareName = vm::chooseShareName,
            matureContent = vm.matureContent,
            onMatureContent = vm::chooseMatureContent,
            api = com.abrah.nightmare.ui.ApiState(vm.apiOn, vm.apiToken, vm.apiAddresses, vm.apiCors, vm.apiLanBlocked),
            // ⚠ The listening notice is a notification: unasked, Android 13+ drops it in silence (2026-10-19).
            onApi = { on -> if (on) askApiNotify(); vm.chooseApi(on) },
            onAllowLan = allowLan,
            // ⚠ Same ask as the API notice: Android 13+ drops unasked notifications in silence.
            notifRun = vm.notifRun,
            onNotifRun = { on -> if (on) askApiNotify(); vm.chooseNotifRun(on) },
            onRegenerateApiToken = vm::regenerateApiToken,
            onApiCors = vm::chooseApiCors,
            defaultView = vm.defaultViewChoice,
            onDefaultView = vm::chooseDefaultView,
            nodesVertical = vm.nodesVertical,
            hideChat = vm.hideChat,
            onNodesVertical = vm::chooseNodesVertical,
            onHideChat = vm::chooseHideChat,
            lowRam = vm.lowRam,
            onLowRam = vm::chooseLowRam,
            onCleanTemp = vm::cleanTempFiles,
            // ⚠ So the cleaner leaves a live download's scratch alone.
            installing = vm.working,
            translateRows = vm.translateRows,
            onInstallTranslation = vm::installTranslation,
            onDeleteTranslation = vm::deleteTranslation,
            onCancelInstall = vm::cancelModelInstall,
            modelsPlace = vm.modelsPlace,
            storageAccess = vm.storageAccess,
            strandedModels = vm.strandedModels,
            moveProgress = vm.moveProgress,
            movePlan = vm.movePlan,
            onModelsPlace = vm::chooseModelsPlace,
            onConfirmMove = vm::confirmMove,
            onDismissMove = vm::dismissMove,
            tags = vm.tagState,
            tagProgress = vm.tagProgress,
            onTagsEnabled = vm::chooseTagsEnabled,
            onDownloadTags = vm::downloadTags,
            onCancelTags = vm::cancelTagDownload,
            onImportTags = { translation ->
                tagPickTranslation = translation
                tagPicker.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*"))
            },
            onClearTags = vm::clearTags,
            // ⭐ The card's single page (null = the whole screen, pills and all).
            onlyPage = onlyPage,
            contentFilter = vm.contentFilter,
            onContentFilter = vm::chooseContentFilter,
            contentFilterRow = vm.filterRow,
            onInstallContentFilter = vm::installFilter,
            onDeleteContentFilter = vm::deleteFilter,
            onCleanDuplicates = vm::cleanDuplicates,
            onExportLog = vm::exportLog,
        )
        // ⭐ The system's All files access page, opened when a person picks
        // `Download/Nightmare` without it ([HarnessViewModel.chooseModelsPlace]).
        // ⚠ The answer is read on RESUME, below — the page returns no result.
        if (vm.wantStorageAccess) {
            androidx.compose.runtime.LaunchedEffect(Unit) {
                vm.storageAccessPageOpened()
                runCatching {
                    appCtx.startActivity(
                        android.content.Intent(
                            android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            android.net.Uri.parse("package:${appCtx.packageName}"),
                        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
        }
}

/**
 * ⭐⭐ A Run stopped because a flow names a checkpoint that is not here — asked
 * ON the canvas, with the download in the popup (the user's call, 2026-09-17).
 *
 * ⚠ Stays open through the download and becomes a Run button when the model
 * lands; Hide lets the download continue with the popup closed.
 */
@Composable
private fun MissingModelDialog(m: HarnessViewModel.MissingModel, vm: HarnessViewModel) {
    val displayLabel = if (m is HarnessViewModel.MissingModel.Describe) vm.describeLabel(m.model) else m.label
    val bytes = vm.missingBytes(m)
    val size = if (bytes >= 1L shl 30) String.format(java.util.Locale.ROOT, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
    else "${bytes shr 20} MB"
    val progress = vm.missingProgress
    val done = vm.missingInstalled
    // ⭐ Files deleted from a built-in: say which, and call it a repair.
    val repair = remember(m, done) { vm.repairOf(m) }
    // ⭐ Asked by switching a knob on ([HarnessViewModel.offerSwitchedOn]): named, and nothing to Run after.
    val knob = vm.missingForKnob
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { vm.dismissMissingModel() },
        title = {
            Text(
                when {
                    done -> stringResource(R.string.model_ready, displayLabel)
                    knob != null -> stringResource(R.string.knob_needs_title, knob)
                    // ⚠ Not "this flow": a translate tap is not a Run.
                    m is HarnessViewModel.MissingModel.Translate ->
                        androidx.compose.ui.res.stringResource(R.string.translate_needs_title)
                    m is HarnessViewModel.MissingModel.Describe ->
                        androidx.compose.ui.res.stringResource(R.string.describe_needs_title)
                    else -> stringResource(R.string.model_needed_title)
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    when {
                        done && (knob != null || m is HarnessViewModel.MissingModel.Translate || m is HarnessViewModel.MissingModel.Describe) -> stringResource(R.string.model_downloaded)
                        done -> stringResource(R.string.model_downloaded_run)
                        m is HarnessViewModel.MissingModel.Checkpoint && m.substitute && m.wanted.isNotBlank() ->
                            stringResource(R.string.model_substitute_body, m.wanted, displayLabel, size)
                        // ⭐ The language pair by its NAME, not the enum's code,
                        // and a promise that the tap needs no repeating.
                        m is HarnessViewModel.MissingModel.Translate ->
                            androidx.compose.ui.res.stringResource(
                                R.string.translate_needs_body,
                                vm.translateRows[m.source]?.label ?: displayLabel, size,
                            )
                        m is HarnessViewModel.MissingModel.Describe ->
                            androidx.compose.ui.res.stringResource(R.string.describe_needs_body, vm.describeLabel(m.model), size)
                        repair.isNotEmpty() -> androidx.compose.ui.res.stringResource(
                            R.string.repair_body, displayLabel, repair.joinToString(), size,
                        )
                        knob != null -> stringResource(R.string.knob_needs_body, knob, displayLabel, size)
                        m is HarnessViewModel.MissingModel.Segment ->
                            stringResource(R.string.model_segment_needed, displayLabel, size)
                        else -> stringResource(R.string.model_not_installed, displayLabel, size)
                    }
                )
                if (progress != null) {
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { progress.fraction },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        stringResource(
                            R.string.model_download_progress,
                            progress.done shr 20, progress.total shr 20, progress.phase,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else if (!done) {
                    Text(stringResource(R.string.model_use_wifi), style = MaterialTheme.typography.bodySmall)
                }
                vm.modelError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            when {
                // ⚠ A translation or describe model has nothing to Run — the
                // prompt it was fetched for is written the moment it lands.
                done && (knob != null || m is HarnessViewModel.MissingModel.Translate || m is HarnessViewModel.MissingModel.Describe) ->
                    com.abrah.nightmare.ui.StudioButton(onClick = { vm.dismissMissingModel() }) { Text(stringResource(R.string.ok)) }
                done -> com.abrah.nightmare.ui.StudioButton(onClick = {
                    vm.dismissMissingModel()
                    vm.runCanvasOrBatch()
                }) { Text(stringResource(R.string.run)) }
                progress != null -> com.abrah.nightmare.ui.StudioButton(onClick = { vm.dismissMissingModel() }) {
                    Text(stringResource(R.string.model_hide))
                }
                else -> com.abrah.nightmare.ui.StudioButton(onClick = { vm.downloadMissingModel() }) {
                    Text(androidx.compose.ui.res.stringResource(if (repair.isNotEmpty()) R.string.repair else R.string.download))
                }
            }
        },
        dismissButton = {
            if (progress != null) {
                com.abrah.nightmare.ui.StudioOutlinedButton(onClick = { vm.cancelModelInstall(); vm.dismissMissingModel() }) {
                    Text(stringResource(R.string.model_cancel_download))
                }
            } else if (!done) {
                com.abrah.nightmare.ui.StudioOutlinedButton(onClick = { vm.dismissMissingModel() }) {
                    Text(stringResource(R.string.model_not_now))
                }
            }
        },
    )
}

/**
 * Stateless so it can be previewed. The agent loop in docs/UI.md section 2.1
 * looks at previews, and a composable that can only be rendered by running the
 * whole app is a composable nobody iterates on.
 */
@Composable
fun HarnessContent(
    state: BackendState,
    busy: Boolean,
    log: List<LogLine>,
    image: ImageBitmap?,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onHealth: () -> Unit,
    onEncodeText: () -> Unit,
    onVaeDecode: () -> Unit,
    onSample: () -> Unit,
    onGraph: () -> Unit,
    onOpenCanvas: () -> Unit = {},
    onOpenModels: () -> Unit = {},
    /** ⚠ Overridden by the goldens so a version bump is not a UI change. */
    version: String = HARNESS_VERSION,
    /** step to total while the sampler runs, null otherwise. */
    progress: Pair<Int, Int>? = null,
    onNotWired: (String, String) -> Unit,
) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Header(version, onOpenCanvas)
            StatusRow(state)
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            OpButtons(
                busy = busy,
                running = state == BackendState.UP,
                onStart = onStart,
                onStop = onStop,
                onHealth = onHealth,
                onEncodeText = onEncodeText,
                onVaeDecode = onVaeDecode,
                onSample = onSample,
                onGraph = onGraph,
                onOpenCanvas = onOpenCanvas,
                onOpenModels = onOpenModels,
                onNotWired = onNotWired,
            )
            // ⚠ Only while sampling. A bar that is always on screen at 0% is
            // indistinguishable from a render that has not started, which is
            // the one thing the canvas will need this to tell apart (section 4).
            if (progress != null) SampleProgress(progress)
            if (image != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                DecodedImage(image)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            LogPane(log, Modifier.weight(1f))
        }
    }
}

/**
 * The sampler's live position.
 *
 * ⭐ This is the first thing in the app that could not exist before /sample
 * streamed. A monolithic /generate is an opaque wait; section 4 requires
 * per-node progress and a visible stop before the canvas can ship, and the bar
 * is the half of that which the user sees.
 *
 * ⚠ Shows the RAW step and total beside the bar. A fraction alone cannot say
 * whether a run that sat at 95% was nearly done or had a denominator that
 * moved, and sample() deliberately closes its own bar (for the VAE step it
 * never spends) -- so the numbers have to be legible, not just the fill.
 */
@Composable
private fun SampleProgress(progress: Pair<Int, Int>) {
    val (step, total) = progress
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.harness_sampling_progress, step, total),
            style = MeasureTextStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LinearProgressIndicator(
            progress = { if (total > 0) step.toFloat() / total else 0f },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * ⚠ Fixed height, and `ContentScale.Fit`. A 512² decode on a tall phone would
 * otherwise push the log off screen, and the log is what says whether the thing
 * on screen is the image you think it is.
 */
@Composable
private fun DecodedImage(image: ImageBitmap) {
    Image(
        bitmap = image,
        contentDescription = stringResource(R.string.harness_cd_latest_vae),
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxWidth()
            .height(180.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    )
}

/**
 * ⚠ The version is a PARAMETER with a real default rather than read from
 * BuildConfig here, so a golden can pin a fixed string. Reading it directly made
 * every `versionCode` bump fail `verifyRoborazzi` on three harness screenshots
 * — a false alarm on every single push, which is how a drift check stops being
 * believed.
 */
@Composable
private fun Header(version: String = HARNESS_VERSION, onBack: () -> Unit = {}) {
    // ⚠ The same header Models and Flows draw -- three panels over the canvas
    // had grown three ways of saying "put this away". `ui/ScreenHeader.kt` owns
    // why it is a ✕ rather than an arrow.
    //
    // ⚠ The version stays, in the `trailing` slot: a failure report that cannot
    // name its build is unattributable, which is why the push rule in CLAUDE.md
    // bumps versionCode every time.
    ScreenHeader(
        "Nightmare",
        onClose = onBack,
        modifier = Modifier.padding(top = 16.dp),
    ) {
        Text(
            version,
            style = NoteTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StatusRow(state: BackendState) {
    val dot = when (state) {
        BackendState.UP -> MaterialTheme.colorScheme.primary
        BackendState.DOWN -> MaterialTheme.colorScheme.error
        BackendState.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val label = when (state) {
        BackendState.UP -> "running"
        BackendState.DOWN -> "not reachable"
        BackendState.UNKNOWN -> "checking"
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dot)
            )
            Text(
                "backend  " + label + "  :" + Backend.PORT, style = MeasureTextStyle,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        // ⚠ Read from the SELECTION rather than written out, so this panel
        // cannot disagree with what the backend was actually launched against.
        // It said "dreamshaper (dev fixture)" for as long as that was true and
        // would have kept saying it afterwards.
        Text(
            "model     " + SelectedModel.id, style = MeasureTextStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun OpButtons(
    busy: Boolean,
    running: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onHealth: () -> Unit,
    onEncodeText: () -> Unit,
    onVaeDecode: () -> Unit,
    onSample: () -> Unit,
    onGraph: () -> Unit,
    onOpenCanvas: () -> Unit,
    onOpenModels: () -> Unit,
    onNotWired: (String, String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // The backend is now a child of this app, so starting it is a button
        // rather than an adb command someone has to know about.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Op(if (running) "restart backend" else "start backend", busy,
                Modifier.weight(2f), onStart)
            Op("stop", busy, Modifier.weight(1f), onStop)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Op("health", busy, Modifier.weight(1f), onHealth)
            Op("encode_text", busy, Modifier.weight(1f), onEncodeText)
            Op("vae_decode", busy, Modifier.weight(1f), onVaeDecode)
        }
        // The first two-node graph, on one button: sample -> latent handle ->
        // vae_decode. It is a row of its own because it is the only op here
        // that is a GRAPH rather than a single call.
        Op("sample -> decode  (the graph)", busy, Modifier.fillMaxWidth(), onSample)
        // Four passes over a two-branch graph, with a verdict per pass. It is
        // its own button rather than a variant of the one above because what it
        // measures is what did NOT run (HarnessViewModel.runGraph).
        Op("executor: 4-pass cache check", busy, Modifier.fillMaxWidth(), onGraph)
        // ⭐ The canvas. Its own row because it is the only button here that
        // opens a SCREEN rather than running an op.
        Op("open the canvas", busy, Modifier.fillMaxWidth(), onOpenCanvas)
        // ⭐ Where a user gets a model at all. Full width and next to the
        // canvas because on a fresh install it is the FIRST thing needed:
        // without it the graph renders against a directory that is not there.
        Op("models", busy, Modifier.fillMaxWidth(), onOpenModels)
        // Still honest stubs. Each names the step that will wire it, so the
        // screen doubles as the plan.
        Stub("tier0: resize", "QuickJS", busy, onNotWired)
        Stub("tier1: clipseg", "ORT CPU", busy, onNotWired)
    }
}

@Composable
private fun Op(label: String, busy: Boolean, modifier: Modifier, onClick: () -> Unit) {
    StudioButton(
        onClick = onClick,
        enabled = !busy,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 12.dp),
    ) { Text(label, fontSize = 13.sp) }
}

@Composable
private fun Stub(
    op: String,
    step: String,
    busy: Boolean,
    onNotWired: (String, String) -> Unit,
) {
    StudioOutlinedButton(
        onClick = { onNotWired(op, step) },
        enabled = !busy,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    ) { Text(op) }
}

@Composable
private fun LogPane(log: List<LogLine>, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (log.isEmpty()) {
            item {
                Text(
                    "no output yet", style = MeasureTextStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(log) { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    line.stamp, style = MeasureTextStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    line.text,
                    style = MeasureTextStyle,
                    color = if (line.bad) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

// Previews. The awkward states are the point (docs/UI.md section 2.1): a
// preview of the happy path only tells you the happy path fits.

@Preview(name = "backend up", showBackground = true, backgroundColor = 0xFF0B0B10)
@Composable
private fun PreviewUp() = NightmareTheme {
    HarnessContent(
        state = BackendState.UP, busy = false,
        log = listOf(
            LogLine("12:04:11", "/health 200 in 71 ms"),
            LogLine("12:04:09", "encode_text: not wired yet (step 2.1)", bad = true),
        ),
        image = null,
        onStart = {}, onStop = {},
        onHealth = {}, onEncodeText = {}, onVaeDecode = {}, onSample = {},
        onGraph = {},
        onOpenCanvas = {},
        onOpenModels = {},
        onNotWired = { _, _ -> },
    )
}

@Preview(name = "backend down, long error", showBackground = true, backgroundColor = 0xFF0B0B10)
@Composable
private fun PreviewDown() = NightmareTheme {
    HarnessContent(
        state = BackendState.DOWN, busy = false,
        log = listOf(
            LogLine("12:04:11", "  no backend on :8085. Stage and launch one first.", bad = true),
            LogLine(
                "12:04:11",
                "/health unreachable after 6001 ms. ConnectException: failed to " +
                    "connect to /127.0.0.1 (port 8085) after 6000ms",
                bad = true,
            ),
        ),
        image = null,
        onStart = {}, onStop = {},
        onHealth = {}, onEncodeText = {}, onVaeDecode = {}, onSample = {},
        onGraph = {},
        onOpenCanvas = {},
        onOpenModels = {},
        onNotWired = { _, _ -> },
    )
}

@Preview(name = "empty and busy", showBackground = true, backgroundColor = 0xFF0B0B10)
@Composable
private fun PreviewEmpty() = NightmareTheme {
    HarnessContent(
        state = BackendState.UNKNOWN, busy = true, log = emptyList(),
        image = null,
        onStart = {}, onStop = {},
        onHealth = {}, onEncodeText = {}, onVaeDecode = {}, onSample = {},
        onGraph = {},
        onOpenCanvas = {},
        onOpenModels = {},
        onNotWired = { _, _ -> },
    )
}

@Preview(name = "sampling", showBackground = true, backgroundColor = 0xFF0B0B10)
@Composable
private fun PreviewSampling() = NightmareTheme {
    HarnessContent(
        state = BackendState.UP, busy = true,
        log = listOf(
            LogLine("12:04:12", "sample: 20 steps, seed 42, streaming"),
        ),
        image = null,
        onStart = {}, onStop = {},
        onHealth = {}, onEncodeText = {}, onVaeDecode = {}, onSample = {},
        onGraph = {},
        onOpenCanvas = {},
        onOpenModels = {},
        progress = 9 to 22,
        onNotWired = { _, _ -> },
    )
}

/**
 * ⭐⭐ What the sidebar's Model card says — the checkpoint (or video model) and its state — and the
 * RAM the pill beside the seed shows. Moved from the status line under the brand (2026-10-09).
 *
 * ⚠⚠ The rules it keeps, each from a phone report: the IN-PROCESS NPU wins while it holds
 * something, because it is what is running (a video render was described as "AbsoluteReality
 * (idle)", 2026-09-13); with nothing loaded it names what THIS GRAPH will load, not the global
 * picker (a node carries its own checkpoint since 2026-09-15); a flow that needs no checkpoint
 * says so; two checkpoints read "first +1"; "Loading" while a run is in flight, because a
 * backend launch (2.3–5 s) outlasts the 2 s poll.
 */
internal fun shellLoadOf(l: HarnessViewModel.CanvasLoad, fallback: String): com.abrah.nightmare.ui.ShellLoad {
    val free = "%.1f".format(l.ramFreeBytes / 1e9)
    val total = "%.1f".format(l.ramTotalBytes / 1e9)
    val idleOr = if (l.running) com.abrah.nightmare.ui.LoadState.LOADING else com.abrah.nightmare.ui.LoadState.IDLE
    val (model, state) = when {
        l.npuGraphs > 0 -> "${com.abrah.nightmare.npu.NpuFiles.LABEL} · ${l.npuGraphs} graph" +
            (if (l.npuGraphs == 1) "" else "s") to com.abrah.nightmare.ui.LoadState.LOADED
        l.resident != null -> l.resident to com.abrah.nightmare.ui.LoadState.LOADED
        !l.graphNeedsCheckpoint ->
            if (l.graphIsVideo) com.abrah.nightmare.npu.NpuFiles.LABEL to idleOr
            else "no checkpoint needed" to com.abrah.nightmare.ui.LoadState.NONE
        else -> {
            val names = l.graphModels
            val more = if (names.size > 1) " +${names.size - 1}" else ""
            (names.firstOrNull() ?: fallback) + more to idleOr
        }
    }
    return com.abrah.nightmare.ui.ShellLoad(model, state, free, total, l.batteryTempC?.let { "%.0f".format(it) })
}
