package com.abrah.nightmare.newui

/**
 * ⭐ fix35k — the workbench prompt bridge.
 *
 * The Results "use on the current flow" transfer lists the CANVAS's prompt
 * nodes only; the workbench's own prompt boxes were invisible to it, so a
 * canvas without a `core.prompt` node answered "no node can take it". While
 * the workbench screen is ALIVE it publishes its positive and negative texts
 * here and hangs write-back hooks, so the transfer can offer
 * 「画布 / 正面/负面提示词 / 随机种子 / 源图片」as targets and land the text in the boxes.
 *
 * ⚠ Lifecycle: set by [NewUiScreen] in a `DisposableEffect`, cleared on
 * dispose — a bridge from a dead screen would write into nothing.
 */
class WbPromptBridge {
    @Volatile var positive: String = ""
    @Volatile var negative: String = ""
    @Volatile var seed: Long = 0L

    /** Set by the screen; the transfer calls them on the MAIN thread. */
    @Volatile var onPositive: ((String) -> Unit)? = null
    @Volatile var onNegative: ((String) -> Unit)? = null
    @Volatile var onSeed: ((Long) -> Unit)? = null
    @Volatile var onPicture: ((String) -> Unit)? = null

    /**
     * ⭐⭐⭐ (2026-12-05) The MOSS layout canvas hands its own size back: the
     * canvas is sized by the SAMPLER, so a draft that came back from the
     * canvas has to move the workbench's size to it. Set by [NewUiScreen].
     */
    @Volatile var onDraftSize: ((Int, Int) -> Unit)? = null

    /**
     * ⭐⭐⭐ (2026-12-05) The MOSS layout switch. A draft that IS a layout
     * (the reverse prompt's output, for one) needs the switch ON, or the
     * layout would be sent as a plain prompt.
     */
    @Volatile var onMossOn: ((Boolean) -> Unit)? = null
}
