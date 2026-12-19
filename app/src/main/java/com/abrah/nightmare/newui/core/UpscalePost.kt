package com.abrah.nightmare.newui.core

import com.abrah.nightmare.UpscaleNode
import com.abrah.nightmare.UpscalerChoice

/**
 * ⭐ 2026-12-17 (#28): the decision of WHICH real upscaler model and scale a
 * workbench post-upscale runs. Kept as a pure object so the rule below is
 * testable on the JVM without Android:
 *
 * - the engine-upscale mode (`image.upscale`) already enlarged the picture, so
 *   the post tools never run on top of it;
 * - ×4 wins over ×2 when both switches are on (the old bilinear chain did 4x
 *   then 2x, which is an 8x blow-up nobody asked for);
 * - a blank id falls back to the catalogue's first built-in;
 * - the 超分放大 mode runs its own [PostUpscale.engineJob] (×4, the chosen model);
 * - a scale is refused when the input's longest edge would pass
 *   [UpscaleNode.MAX_OUT_EDGE] at that scale, instead of the model silently
 *   running at a smaller scale.
 */
data class UpscaleJob(val scale: Int, val model: String)

object PostUpscale {
    const val DEFAULT_MODEL = "upscaler_anime"

    fun job(
        pUps: Boolean,
        pUps2: Boolean,
        pUpsModel: String,
        pUps2Model: String,
        engineUpscaled: Boolean,
    ): UpscaleJob? {
        if (engineUpscaled) return null
        return when {
            pUps -> UpscaleJob(4, pUpsModel.ifBlank { DEFAULT_MODEL })
            pUps2 -> UpscaleJob(2, pUps2Model.ifBlank { DEFAULT_MODEL })
            else -> null
        }
    }

    /**
     * ⭐⭐ 2026-12-18 (bug ②): the engine upscale the 超分放大 MODE runs — `core.output`
     * with [MediaOutputNode.UPSCALE], the picked model ([WbParams.pUpsModel]) and the
     * node's native ×4. Separate from [job]: the mode ignores the two post switches
     * (they are hidden there), and the model id goes through [UpscalerChoice.workbenchModel]
     * so the widget accepts it.
     */
    fun engineJob(mode: String, pUpsModel: String): UpscaleJob? =
        if (mode == WbParams.MODE_UPSCALE) UpscaleJob(4, UpscalerChoice.workbenchModel(pUpsModel)) else null

    /** The manual "apply now" tools: 0 = ×4, 3 = ×2, everything else is not an upscale. */
    fun jobForTool(tool: Int, pUpsModel: String, pUps2Model: String): UpscaleJob? = when (tool) {
        0 -> UpscaleJob(4, pUpsModel.ifBlank { DEFAULT_MODEL })
        3 -> UpscaleJob(2, pUps2Model.ifBlank { DEFAULT_MODEL })
        else -> null
    }

    /** Whether the upscaler can produce [scale] within the output cap. */
    fun fits(inputW: Int, inputH: Int, scale: Int): Boolean =
        UpscaleNode.fittingScale(inputW, inputH, scale) == scale
}
