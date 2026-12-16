package com.abrah.nightmare

import java.util.concurrent.atomic.AtomicReference

/**
 * ⭐⭐ One render at a time in this process — the canvas's Run (`HarnessViewModel.run`) and the
 * API's `/run` (`api/NightmareApi.kt`) share one backend with one generation mutex, and a
 * second graph landing mid-render would also relaunch it for another checkpoint.
 *
 * ⚠ A try-lock, never a wait: whoever loses is told who holds it ("the API is rendering"),
 * which beats a Run button that sits there for a minute for no visible reason.
 *
 * ⭐⭐ The holder is a small TABLE with a COUNT, not a single name (audit P3-11). A single
 * `AtomicReference<String?>` could not tell "the canvas holds it once" from "the canvas holds it
 * three times": the reentrant `tryAcquire` was a plain overwrite, so two nested canvas runs
 * released the lock while the outer one was still rendering — and a second graph could then
 * start on a backend that was already busy. Now each acquire counts, and only the LAST release
 * frees the lock.
 */
object RunLock {
    /** ⭐ One holder and how many times it acquired the lock. */
    private data class Holder(val who: String, var count: Int)

    private val holder = AtomicReference<Holder?>(null)

    /** Who holds it ("canvas", "api"), or null. */
    val heldBy: String? get() = holder.get()?.who

    /** ⭐ How many times the current holder acquired it (0 when free). */
    val holdCount: Int get() = holder.get()?.count ?: 0

    /**
     * ⚠ [reentrant] for the canvas only: its own `busy` flag already stops a second Run, and a
     * view model whose run job never finished (a JVM test) must not lock out the next one.
     * The API and the agent are NOT reentrant — two `/run`s at once must be refused.
     */
    fun tryAcquire(who: String, reentrant: Boolean = false): Boolean {
        while (true) {
            val cur = holder.get()
            if (cur == null) {
                if (holder.compareAndSet(null, Holder(who, 1))) return true
                continue
            }
            // ⚠ Someone else holds it: refused.
            if (cur.who != who) return false
            // ⚠ Not reentrant: a second `/run` from the same holder is refused.
            if (!reentrant) return false
            // ⚠⭐ Reentrant: COUNT it, so the lock survives until the last release.
            // ⚠ The count is changed under the lock, so the CAS below and the count are one act.
            synchronized(RunLock) {
                val again = holder.get()
                if (again == null || again.who != who) return false
                again.count += 1
                return true
            }
        }
    }

    /**
     * ⭐ Releases one level of [who]'s hold. The lock is free only when the last one goes.
     */
    fun release(who: String) {
        synchronized(RunLock) {
            val cur = holder.get() ?: return
            if (cur.who != who) return
            if (cur.count > 1) {
                cur.count -= 1
                return
            }
            holder.compareAndSet(cur, null)
        }
    }
}
