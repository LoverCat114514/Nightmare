package com.abrah.nightmare.reverse

import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.flow.Flow

/**
 * ⭐⭐⭐ Clean UI ↔ Backend Contract for Reverse Prompting (反推).
 *
 * The UI layer delegates all heavy lifting (model downloading, local GGUF inference,
 * and online VLM API calls) to this interface. Replace [StubReversePromptBackend] with
 * your real implementation when the backend is ready.
 */
enum class ReverseEngineMode { LOCAL, API }

/**
 * Reverse-output styles:
 * - MOSS_LAYOUT: layout JSON draft for the MOSS layout compiler (sanitized).
 * - ANIMA:       Anima-style prompt — line 1 Danbooru tags, then three
 *                spatial-nesting prose paragraphs (reverse template v2).
 * - NATURAL:     generic SD/NAI-style tag prose.
 * - PURE_TAGS:   one self-contained Danbooru tag line, no prose.
 */
enum class ReverseOutputStyle { MOSS_LAYOUT, ANIMA, NATURAL, PURE_TAGS }

/**
 * One entry of the on-device model chooser. [mainInstalled]/[mmprojInstalled]
 * reflect the canonical GGUF files of that definition on disk, so a chip can
 * show ready / partial / missing before the user commits to it.
 */
data class VlmModelOption(
    val id: String,
    val displayName: String,
    val shortName: String,
    val badge: String,
    val mainInstalled: Boolean = false,
    val mmprojInstalled: Boolean = false,
)

data class LocalModelStatus(
    val modelReady: Boolean = false,
    val mainModelName: String? = null,
    val mainModelBytes: Long = 0L,
    val mmprojName: String? = null,
    val mmprojBytes: Long = 0L,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val downloadDetail: String = "",
    // ⭐ Multi-model era (2026-11-13): which definition is selected and what the
    // chooser can offer. [selectedModelName] is what the model card + header show;
    // when the selected definition's canonical file is missing but an imported
    // GGUF would be loaded instead, it carries that file's name so the UI never
    // lies about what will actually run.
    val selectedModelId: String = "",
    val selectedModelName: String = "",
    val selectedModelShort: String = "",
    val selectedModelBadge: String = "",
    val models: List<VlmModelOption> = emptyList(),
)

data class ApiEndpointConfig(
    val providerName: String = "阿里云百炼",
    val baseUrl: String = "https://dashscope.aliyuncs.com/compatible-mode/v1",
    val apiKey: String = "",
    val modelId: String = "qwen3-vl-plus",
)

sealed class ReverseProgress {
    data class Loading(val message: String) : ReverseProgress()
    data class Streaming(val partialText: String) : ReverseProgress()
    data class Success(val resultText: String) : ReverseProgress()
    data class Error(val message: String) : ReverseProgress()
}

interface ReversePromptBackend {
    /** Inspect whether the selected on-device VLM (main model + mmproj) is installed. */
    suspend fun getLocalModelStatus(modelId: String): LocalModelStatus

    /** Start online download for the given VLM definition (GGUF + mmproj). */
    fun downloadVlmModel(modelId: String): Flow<LocalModelStatus>

    /** Cancel an active download. */
    fun cancelDownload()

    /** Import a local main .gguf file or mmproj-*.gguf file from SAF Uri. */
    suspend fun importLocalModelFile(uri: Uri, isMmproj: Boolean): LocalModelStatus

    /** Delete local VLM model files to free storage. */
    suspend fun deleteLocalModel(): LocalModelStatus

    /** Test online VLM API connectivity. */
    suspend fun testApiConnection(config: ApiEndpointConfig): Result<String>

    /**
     * ⭐⭐ Fetch the model ids an OpenAI-compatible endpoint offers (`GET /models`).
     *
     * ⚠ The model is CHOSEN from the list the endpoint itself returns, not typed: a hand-typed id that
     * the endpoint does not have fails at the first request, long after the person filled the box in.
     */
    suspend fun fetchApiModels(baseUrl: String, apiKey: String): Result<List<String>>

    /** Run reverse-prompting inference on [bitmap]. [selectedModelId] picks the LOCAL engine's GGUF. */
    fun runReversePrompt(
        bitmap: Bitmap,
        mode: ReverseEngineMode,
        style: ReverseOutputStyle,
        apiConfig: ApiEndpointConfig,
        selectedModelId: String,
    ): Flow<ReverseProgress>
}