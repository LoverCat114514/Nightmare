package com.abrah.nightmare.newui.core

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ⭐⭐ fix34 (2026-11-06) — the render engine's owner, rebuilt.
 *
 * ## What this replaces
 *
 * The old code kept the run's live state in SIX file-level singletons:
 * `RUN_PROGRESS`, `RUN_LOG`, `RUN_CANCEL` (an `@Volatile Boolean`), `LAST_SHOT`,
 * `LAST_SHOT_VERSION`, `SESSION`, `SESSION_VERSION`, plus `NewUiRun.busy` — a
 * `MutableState` living in an `object`, i.e. a process-wide singleton.
 *
 * That is a resource leak with a lifetime bug attached: every one of them
 * survives the screen that owns it. Leaving the workbench and coming back does
 * not reset them; a second screen instance reads the first one's leftovers.
 * `NewUiRun.busy` in particular could never be released, because an `object`
 * has no teardown. Worse, the UI learned about progress by POLLING those
 * atomics every 100 ms from a `LaunchedEffect` — up to 10 wakeups a second to
 * discover that nothing had changed, and the progress bar was always up to
 * 100 ms stale by construction.
 *
 * ## What this does instead
 *
 * - **Owned, not global.** One instance per screen, created in `remember`,
 *   torn down in `DisposableEffect`. [dispose] cancels the scope, so nothing
 *   keeps running after the screen is gone.
 * - **Pushed, not polled.** The engine's callback writes a `StateFlow`. There
 *   is no polling loop and no 100 ms floor; a step lands on screen the frame it
 *   arrives.
 * - **The engine's thread never touches Compose state.** `core.run` blocks, so
 *   it runs on a dedicated dispatcher. Only the values it publishes cross back,
 *   through `MutableStateFlow` (thread-safe by contract), never through a
 *   `MutableState` (which is not).
 *
 * ## Why `StateFlow` here and `mutableStateOf` in [WbParams]
 *
 * Opposite call from [WbParams], for a specific reason: these values are
 * written from a background thread and read from composition. `MutableState` is
 * snapshot state — it belongs to one thread's snapshot and is not meant to be
 * written from an arbitrary worker. `MutableStateFlow` is explicitly
 * thread-safe and is the right channel for a producer off the main thread.
 * `collectAsState` bridges it into composition, which is the one hop that is
 * genuinely needed rather than decorative.
 */
class RunController(private val appContext: Context) {

    /** Where the run stands. The UI renders from this and nothing else. */
    data class Phase(
        val running: Boolean = false,
        val step: Int = 0,
        val total: Int = 0,
        val message: String = "",
        val error: String? = null,
        /**
         * ⭐ Wall-clock ms the run started at; 0 while idle. ⚠ Only for a
         * liveness readout — the engine's own `elapsedMs` is what gets reported
         * when the run ends.
         */
        val startedAt: Long = 0L,
        /** ⭐ The model (or node type) [com.abrah.nightmare.canvas.RunProgress] learns the bar split under. */
        val progressKey: String? = null,
        /** ⭐ Time from [startedAt] to the first step, once it has come. */
        val prepMs: Long? = null,
    ) {
        /** The backend's own done-of-total count, or null before it has said anything. */
        val stepPair: Pair<Int, Int>?
            get() = if (total > 0) step to total else null

        /**
         * ⭐ The whole run's fraction, the SAME rule the canvas run bar draws (item 88,
         * [com.abrah.nightmare.canvas.RunProgress]) — but ONLY once the backend has reported a real
         * step. ⚠ Before that (loading/preparing) there is nothing trustworthy to draw, so this is
         * null and the bar stays indeterminate: a bar that fills on elapsed time would be a guess
         * (reported 2026-12-21).
         */
        fun fractionAt(elapsedMs: Long): Float? {
            if (!running) return null
            val pair = stepPair?.takeIf { it.first > 0 } ?: return null
            return com.abrah.nightmare.canvas.RunProgress.fraction(
                pair, elapsedMs, com.abrah.nightmare.canvas.RunProgress.of(progressKey),
            )
        }

        /** 0f..1f for the bar at the current clock; null when not running or no step has come. */
        val fraction: Float?
            get() = fractionAt(elapsedMs)

        /**
         * ⭐ Running, but no sampler step has ever arrived: the engine is still
         * loading. ⚠ This is the phase a cold QNN start spends MINUTES in — the
         * backend sends no progress frame while it maps ~5 GB of graphs onto the
         * HTP — and an indeterminate bar alone reads as a frozen screen
         * (荣耀 WIN, 2026-12-08: "五分钟不出图"). The UI says what is happening.
         */
        val loading: Boolean
            get() = running && total == 0 && step == 0

        /** ⭐ Running and no step has arrived yet: loading the model and reading the prompt ("preparing"). */
        val preparing: Boolean
            get() = running && stepPair.let { it == null || it.first <= 0 }

        /**
         * ⭐ [step] as people read it — a PERCENTAGE, for the reason
         * [com.abrah.nightmare.canvas.RunLogState.step] gives: the backend's
         * denominator counts pipeline phases, not the steps the user typed.
         */
        val stepLabel: String?
            get() = stepPair?.takeIf { it.second > 0 && !loading }?.let { (s, t) -> "${s * 100 / t}%" }

        val elapsedMs: Long
            get() = if (startedAt > 0L) (System.currentTimeMillis() - startedAt).coerceAtLeast(0L) else 0L
    }

    private val _phase = MutableStateFlow(Phase())
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    /**
     * Cancellation. ⚠ A plain `@Volatile` flag, not state: the engine's thread
     * reads it, and nothing renders from it — making it state would invalidate
     * composition on every poll of a value no composable shows.
     */
    @Volatile private var cancelled = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** The render thread. One run at a time — that is the engine's own contract. */
    private val engine = Dispatchers.IO.limitedParallelism(1)

    /** Non-render work (apply-now tools, LoRA import) so it never queues behind a run. */
    private val sideWork = Dispatchers.IO.limitedParallelism(1)

    private var runJob: Job? = null

    val isRunning: Boolean get() = _phase.value.running

    /** Ask the engine to stop. Idempotent; safe to call when idle. */
    fun cancel() {
        cancelled = true
        _phase.value = _phase.value.copy(message = "cancelling…")
    }

    /**
     * Run [block] on the side-work dispatcher — "apply now", LoRA import.
     *
     * ⭐ These used to share the render thread, so an apply-now tapped during a
     * generation sat in the queue until the picture finished and read as a dead
     * button. A separate single-threaded lane keeps them live.
     */
    fun runSideWork(block: suspend () -> Unit) {
        scope.launch { withContext(sideWork) { block() } }
    }

    /**
     * ⭐ 2026-12-17 (#28): run work that needs the render engine (a real model
     * upscale from "apply now") on the SAME single-threaded engine lane, so it
     * never races the render's [com.abrah.nightmare.RunLock] or the backend's
     * one-request-at-a-time rule. Tapping it mid-render queues behind the
     * render instead of failing with 409.
     */
    fun runEngineWork(block: suspend () -> Unit) {
        scope.launch { withContext(engine) { block() } }
    }

    /**
     * Start a run.
     *
     * [block] receives a callback that publishes a step, and must return the
     * finished result. Everything that touches the engine happens inside
     * [engine]; the phase writes are the only thing that crosses back, and
     * `MutableStateFlow` is safe for that.
     *
     * ⚠ The `finally` publishes "not running" on EVERY exit path — success,
     * failure, and cancellation. The old code had the same guarantee, but it
     * could be skipped if the executor rejected the task; here the coroutine's
     * `finally` cannot be bypassed.
     */
    fun start(
        progressKey: String? = null,
        block: suspend (
            onStep: (node: String, step: Int, total: Int) -> Unit,
            onRule: (RunProgressGate.Rule) -> Unit,
            isCancelled: () -> Boolean,
        ) -> Result,
    ) {
        if (_phase.value.running) return
        cancelled = false
        _phase.value = Phase(
            running = true,
            message = "starting…",
            startedAt = System.currentTimeMillis(),
            progressKey = progressKey,
        )
        val gate = RunProgressGate.Tracker(System.currentTimeMillis())
        runJob = scope.launch {
            try {
                val result = withContext(engine) {
                    block(
                        stepCb@{ node, step, total ->
                            // ⚠ Only the output sampler's own adjacent steps move the bar: a loader's
                            // count or another node's frame is rejected and logged (reported 2026-12-21).
                            val decision = gate.evaluate(gate.taskId, node, step, total)
                            android.util.Log.i(
                                "RUN_PROGRESS_ACCEPT",
                                "taskId=${gate.taskId} nodeId=$node step=$step total=$total accepted=${decision.accepted} reason=${decision.reason.text}",
                            )
                            if (!decision.accepted) return@stepCb
                            val cur = _phase.value
                            val next = advancedStep(cur.step, cur.total, step, total) ?: return@stepCb
                            val now = System.currentTimeMillis()
                            val prep = cur.prepMs ?: if (next >= 1) (now - cur.startedAt).coerceAtLeast(0L) else null
                            _phase.value = cur.copy(
                                step = next, total = total, message = "", prepMs = prep,
                            )
                        },
                        { rule -> gate.setRule(rule) },
                        { cancelled },
                    )
                }
                // ⭐ One place maps a Result to the published Phase, so the UI
                // reads a single shape whatever path the run took.
                // ⭐ fix35s: the workbench's runs never spoke at the end — only
                // the canvas's did ([HarnessViewModel]'s RunNotice call). Same
                // promise here: done/failed rows from the same switch, silent
                // in the foreground ([RunNotice.foreground]) and on CANCEL
                // (the user pressed it, they know — the house rule).
                _phase.value = when (result) {
                    is Result.Success -> {
                        com.abrah.nightmare.RunNotice.finished(
                            appContext, ok = true,
                            detail = "工作台 · " + "%.1fs".format(result.elapsedMs / 1000.0),
                        )
                        val cur = _phase.value
                        val now = System.currentTimeMillis()
                        cur.prepMs?.let {
                            com.abrah.nightmare.canvas.RunProgress.record(
                                cur.progressKey, it, (now - cur.startedAt).coerceAtLeast(0L),
                            )
                        }
                        cur.copy(
                            running = false, error = null, message = "%.1fs".format(result.elapsedMs / 1000.0),
                        )
                    }
                    is Result.Failure -> {
                        com.abrah.nightmare.RunNotice.finished(appContext, ok = false, detail = result.message)
                        _phase.value.copy(running = false, error = result.message)
                    }
                    is Result.Empty -> {
                        com.abrah.nightmare.RunNotice.finished(appContext, ok = false, detail = result.message)
                        _phase.value.copy(running = false, error = result.message)
                    }
                    Result.Cancelled -> _phase.value.copy(running = false, message = "cancelled")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // ⭐ Rethrow: a cancelled coroutine must stay cancelled, or the
                // structured-concurrency contract is broken and the caller
                // sees success where it should see cancellation.
                _phase.value = _phase.value.copy(running = false, message = "cancelled")
                throw e
            } catch (e: Exception) {
                com.abrah.nightmare.RunNotice.finished(
                    appContext, ok = false,
                    detail = e.message ?: e.javaClass.simpleName,
                )
                _phase.value = _phase.value.copy(
                    running = false,
                    error = e.message ?: e.javaClass.simpleName,
                )
            }
        }
    }

    /**
     * What a run produced.
     *
     * ⭐ A sealed result instead of the old "write to five different atomics
     * and hope": the caller gets one value that says what happened, and the
     * compiler forces every branch to be handled.
     */
    sealed interface Result {
        /** The render finished; [file] is the engine's output on disk. */
        data class Success(val file: java.io.File, val elapsedMs: Long) : Result

        /** The engine reported an error (its own message, not an exception). */
        data class Failure(val message: String) : Result

        /** Cancelled by the person. */
        data object Cancelled : Result

        /** Finished, but nothing usable came out. */
        data class Empty(val message: String) : Result
    }

    /**
     * Publish a status line while a run is on (post-processing, saving…).
     * ⚠ Coalesced by the caller, not here — a per-pixel write would be a
     * recomposition per pixel.
     */
    fun note(message: String) {
        _phase.value = _phase.value.copy(message = message)
    }

    /**
     * ⚠ MUST be called from `DisposableEffect`'s `onDispose`. Cancels the scope,
     * which stops the run job and the side-work lane — the teardown the old
     * `object` singletons could not perform.
     */
    fun dispose() {
        // ⚠⚠ Ask the engine to stop BEFORE the job goes. `cancelled` is polled
        // from the engine's own thread, and a cancelled coroutine cannot reach
        // it: the render kept going and kept the process-wide RunLock, so the
        // next screen's Generate answered 409 with nothing on screen
        // (2026-12-09: 切换横屏后重新点生成不给用).
        cancelled = true
        runJob?.cancel()
        scope.cancel()
    }

    companion object {
        /**
         * ⭐ The step the bar should show after the backend reported [step]/[total], given what it
         * showed before ([curStep]/[curTotal]). Null when the report cannot be trusted (no
         * denominator) — the bar then keeps its last value. A repeated or lower report never
         * rewinds, and a new denominator starts the count afresh (reported 2026-12-21).
         */
        internal fun advancedStep(curStep: Int, curTotal: Int, step: Int, total: Int): Int? {
            if (total <= 0) return null
            val s = step.coerceIn(0, total)
            return if (curTotal == total) maxOf(curStep, s) else s
        }
    }
}