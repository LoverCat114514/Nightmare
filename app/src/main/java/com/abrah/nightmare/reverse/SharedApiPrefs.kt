package com.abrah.nightmare.reverse

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Shared OpenAI-compatible API credentials store for both Reverse Prompt (反推)
 * and Manga Studio (漫画工坊).
 *
 * - `base_url` and `api_key` are shared across both features (custom only, no hardcoded default URL).
 * - Selected models (`model_id` for Reverse Prompt, `manga_model_id` for Manga Studio) are stored
 *   independently so each feature can use the model best suited to its task.
 */
object SharedApiPrefs {

    private const val PREFS_NAME = ReversePromptActivity.PREFS_NAME
    private const val KEY_BASE_URL = "base_url"
    private const val KEY_API_KEY = "api_key"
    private const val KEY_REVERSE_MODEL = "model_id"
    private const val KEY_MANGA_MODEL = "manga_model_id"

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getBaseUrl(context: Context): String =
        prefs(context).getString(KEY_BASE_URL, "")?.trim().orEmpty()

    fun getApiKey(context: Context): String =
        prefs(context).getString(KEY_API_KEY, "")?.trim().orEmpty()

    fun getReverseModel(context: Context): String =
        prefs(context).getString(KEY_REVERSE_MODEL, "")?.trim().orEmpty()

    fun getMangaModel(context: Context): String =
        prefs(context).getString(KEY_MANGA_MODEL, "")?.trim().orEmpty()

    fun saveSharedCredentials(context: Context, baseUrl: String, apiKey: String) {
        prefs(context).edit()
            .putString(KEY_BASE_URL, baseUrl.trim())
            .putString(KEY_API_KEY, apiKey.trim())
            .apply()
    }

    fun saveReverseConfig(context: Context, baseUrl: String, apiKey: String, modelId: String) {
        prefs(context).edit()
            .putString("provider", "自定义")
            .putString(KEY_BASE_URL, baseUrl.trim())
            .putString(KEY_API_KEY, apiKey.trim())
            .putString(KEY_REVERSE_MODEL, modelId.trim())
            .apply()
    }

    fun saveMangaConfig(context: Context, baseUrl: String, apiKey: String, modelId: String) {
        prefs(context).edit()
            .putString(KEY_BASE_URL, baseUrl.trim())
            .putString(KEY_API_KEY, apiKey.trim())
            .putString(KEY_MANGA_MODEL, modelId.trim())
            .apply()
    }

    fun joinUrl(baseUrl: String, path: String): String {
        val base = baseUrl.trim().trimEnd('/')
        val p = if (path.startsWith("/")) path else "/$path"
        return base + p
    }

    /**
     * Fetch available model IDs from an OpenAI-compatible `GET /models` endpoint.
     */
    suspend fun fetchModels(baseUrl: String, apiKey: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            try {
                val cleanBase = baseUrl.trim()
                if (cleanBase.isBlank()) {
                    return@withContext Result.failure(IllegalArgumentException("请先填写 API Base URL"))
                }
                if (!cleanBase.startsWith("http://") && !cleanBase.startsWith("https://")) {
                    return@withContext Result.failure(IllegalArgumentException("Base URL 必须以 http:// 或 https:// 开头"))
                }
                val url = joinUrl(cleanBase, "/models")
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    setRequestProperty("Accept", "application/json")
                    if (apiKey.isNotBlank()) {
                        setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
                    }
                }
                val code: Int
                val body: String
                try {
                    code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                } finally {
                    conn.disconnect()
                }
                if (code !in 200..299) {
                    return@withContext Result.failure(IOException("获取模型失败（HTTP $code）：${body.take(180)}"))
                }
                val ids = parseModelIds(body)
                if (ids.isEmpty()) {
                    return@withContext Result.failure(IOException("接口连接成功，但未返回可用模型列表"))
                }
                Result.success(ids)
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }

    internal fun parseModelIds(body: String): List<String> {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        fun collect(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val item = arr.opt(i)
                when (item) {
                    is JSONObject -> {
                        val id = item.optString("id").ifBlank { item.optString("name") }.trim()
                        if (id.isNotEmpty()) out.add(id)
                    }
                    is String -> if (item.isNotBlank()) out.add(item.trim())
                }
            }
        }
        if (trimmed.startsWith("[")) {
            collect(JSONArray(trimmed))
        } else {
            val obj = JSONObject(trimmed)
            collect(obj.optJSONArray("data"))
            if (out.isEmpty()) collect(obj.optJSONArray("models"))
        }
        return out.toList().sortedWith(String.CASE_INSENSITIVE_ORDER)
    }
}
