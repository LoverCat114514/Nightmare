package com.abrah.nightmare.newui.core

import com.abrah.nightmare.Graph
import com.abrah.nightmare.IMAGE_SAMPLER_TYPES
import com.abrah.nightmare.MediaOutputNode
import com.abrah.nightmare.Node
import com.abrah.nightmare.SdSampler
import com.abrah.nightmare.isSampler

/**
 * ⭐ Which progress events may move the run's bar.
 *
 * The engine reports progress from more places than the sampling loop: a loader counting tensors
 * reported a total that equals the sampler's step count, so a run's first event was `8/8` (sent as
 * `8/9` once the decode slot is added) and the bar jumped to 88% and sat there (2026-12-21).
 * Upstream's `DitStepCount` rejects the same jump: a report counts only when it comes from the
 * sampler behind the output, has a valid denominator, and advances by at most one step — except
 * the first step, which a DiT shifts by the pictures it encodes before sampling starts.
 */
object RunProgressGate {

    enum class Reason(val text: String) {
        ACCEPTED("accepted"),
        NODE_MISMATCH("node 不匹配"),
        INVALID("step/total 无效"),
        NOT_SAMPLING("非正式采样阶段"),
        STALE_TASK("旧任务事件"),
        REPEAT_OR_BACK("重复或回退事件"),
    }

    /**
     * [nodeId] null: the graph has no sampler behind its output, so no step can be trusted.
     * [maxFirstStep]: the largest first step a genuine sampler report can carry — the wired
     * pictures a DiT encodes before sampling, plus one. [allowJumps]: the count is composite work
     * (video stages), not sampler steps, so it may skip numbers.
     */
    data class Rule(val nodeId: String? = null, val maxFirstStep: Int = 1, val allowJumps: Boolean = false)

    data class Decision(val accepted: Boolean, val reason: Reason)

    /** The sampler whose output the graph's output node receives — the run's real progress source. */
    fun targetSampler(graph: Graph): Node? {
        val byId = graph.byId
        val seen = HashSet<String>()
        val queue = ArrayDeque<String>()
        for (n in graph.nodes) {
            if (n.type == MediaOutputNode.name) n.inputs.values.forEach { queue.add(it.node) }
        }
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            if (!seen.add(id)) continue
            val n = byId[id] ?: continue
            if (isSampler(n.type)) return n
            n.inputs.values.forEach { queue.add(it.node) }
        }
        return null
    }

    private val PRE_SAMPLE_PORTS = setOf("image", "reference", "reference_3", "reference_4")

    fun ruleFor(graph: Graph): Rule {
        val node = targetSampler(graph) ?: return Rule(null)
        if (node.type !in IMAGE_SAMPLER_TYPES) return Rule(node.id, maxFirstStep = 1, allowJumps = true)
        val dit = SdSampler.ALL.firstOrNull { it.name == node.type }?.family?.dit == true
        val pre = if (dit) node.inputs.keys.count { it in PRE_SAMPLE_PORTS } else 0
        return Rule(node.id, maxFirstStep = pre + 1, allowJumps = false)
    }

    /** One run's gate. A fresh instance per run; [taskId] isolates it from a previous run's late events. */
    class Tracker(val taskId: Long) {
        private var rule = Rule(null)
        private var lastTotal = -1
        private var lastStep = 0

        fun setRule(r: Rule) {
            rule = r
            lastTotal = -1
            lastStep = 0
        }

        fun evaluate(eventTask: Long, nodeId: String, step: Int, total: Int): Decision {
            if (eventTask != taskId) return Decision(false, Reason.STALE_TASK)
            val r = rule
            val target = r.nodeId ?: return Decision(false, Reason.NODE_MISMATCH)
            if (nodeId != target) return Decision(false, Reason.NODE_MISMATCH)
            if (total <= 0 || step < 0 || step > total) return Decision(false, Reason.INVALID)
            // A rejected event must leave the count where it was: a loader's `8/8` arriving between
            // sampler steps must not reset the denominator and let the next real step look like a first.
            val base = if (total == lastTotal) lastStep else 0
            if (base == 0) {
                if (step < 1) return Decision(false, Reason.NOT_SAMPLING)
                // A composite count (video stages) has no sampler schedule to start from 1.
                if (!r.allowJumps && step > r.maxFirstStep) return Decision(false, Reason.NOT_SAMPLING)
            } else if (step <= base) {
                return Decision(false, Reason.REPEAT_OR_BACK)
            } else if (!r.allowJumps && step > base + 1) {
                return Decision(false, Reason.NOT_SAMPLING)
            }
            lastTotal = total
            lastStep = step
            return Decision(true, Reason.ACCEPTED)
        }
    }
}
