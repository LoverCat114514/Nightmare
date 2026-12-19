package com.abrah.nightmare.newui.core

/**
 * ⭐⭐ 2026-12-18 (bug ③): the workbench progress-bar remedy for backends that
 * latch the step count too early (MOSS-Image reports `sampled_steps = total -
 * 1` during pre-sampling and then repeats the same `(total-1, total)` frame on
 * every real diffusion step).
 *
 * ⚠ The previous remedy (in [RunController]) turned every single `(total-1,
 * total)` frame into a synthetic +1 step every 350 ms — so a burst of
 * pre-sampling frames raced the bar to 8/9 within seconds while the sampler
 * was still at 0/9. That is the bug the user reported 2026-12-18.
 *
 * The rule now:
 *  - a straight jump from 0 to (total-1) is treated as a latch: display 0 and
 *    start counting ONLY on later frames;
 *  - synthetic increments are paced at [MIN_STEP_MS] (2 s), so a burst of
 *    identical high frames is ignored, while a real diffusion step (which
 *    takes seconds) still advances the bar one step;
 *  - the final `step >= total` frame always wins and shows full.
 *
 * Pure JVM on purpose: the decision is testable without Android/Compose.
 */
class ProgressLatch {

    private var latchedMode = false
    private var recoveredStep = 0
    private var firstFrameAtMs = 0L
    private var lastTickAtMs = 0L
    private var burstReachedHighAtMs = 0L

    /**
     * Feed one progress frame. Returns the step to display, or null to keep the
     * current one (a burst frame in latched mode). [total] must be > 0; the
     * caller keeps its own denominator for non-sampling frames.
     */
    fun accept(step: Int, total: Int, curStep: Int, now: Long): Int? {
        if (total <= 0) return null
        val clamped = step.coerceIn(0, total)
        if (firstFrameAtMs == 0L) firstFrameAtMs = now

        // Case 1: straight jump from 0 -> (total - 1) on a multi-step run.
        if (!latchedMode && curStep == 0 && total >= 4 && clamped == total - 1) {
            latchedMode = true
            recoveredStep = 0
            lastTickAtMs = now
            return 0
        }

        // Case 2: the high frame arrived within 1.5 s of the first frame, then
        // repeats — a latch burst. Treat the NEXT repeated frame after the
        // quiet interval as step 1, and let the pacing below handle the rest.
        if (!latchedMode && total >= 4 && clamped == total - 1) {
            if (burstReachedHighAtMs == 0L && (now - firstFrameAtMs) < 1500L) {
                burstReachedHighAtMs = now
            } else if (burstReachedHighAtMs > 0L && (now - lastTickAtMs) >= 350L) {
                latchedMode = true
                recoveredStep = 1
                lastTickAtMs = now
                return 1
            }
        }

        if (latchedMode) {
            if (clamped >= total) {
                lastTickAtMs = now
                return total
            }
            if ((now - lastTickAtMs) >= MIN_STEP_MS) {
                recoveredStep = (recoveredStep + 1).coerceAtMost(total - 1)
                lastTickAtMs = now
                return recoveredStep
            }
            return null
        }

        lastTickAtMs = now
        return clamped
    }

    companion object {
        /** Minimum wall-clock interval between synthetic steps in latched mode. */
        const val MIN_STEP_MS = 2_000L
    }
}
