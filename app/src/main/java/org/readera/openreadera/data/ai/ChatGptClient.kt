package org.readera.openreadera.data.ai

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSource
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.EOFException
import java.io.IOException
import java.util.concurrent.TimeUnit

data class ChatGptModel(
    val slug: String,
    val displayName: String,
    val acceptsImages: Boolean,
    val efforts: List<String> = emptyList(),
    val defaultEffort: String? = null,
    val fastTier: String? = null,
    val effort: String? = null,
    val fast: Boolean = false
) {
    fun configured(effort: String?, fast: Boolean) = copy(
        effort = effort?.takeIf { it in efforts },
        fast = fast && fastTier != null
    )

    companion object {
        fun fromCatalog(model: JSONObject): ChatGptModel {
            val slug = model.getString("slug")
            val modalities = model.optJSONArray("input_modalities")
            val levels = model.optJSONArray("supported_reasoning_levels") ?: JSONArray()
            val efforts = (0 until levels.length()).mapNotNull { index ->
                when (val item = levels.opt(index)) {
                    is JSONObject -> item.optString("effort")
                    is String -> item
                    else -> null
                }?.takeIf { it.isNotBlank() && it != "null" }
            }.distinct()
            val tiers = model.optJSONArray("service_tiers") ?: JSONArray()
            val speeds = model.optJSONArray("additional_speed_tiers")
            val fastTier = (0 until tiers.length()).map { index ->
                tiers.optJSONObject(index)?.optString("id") ?: tiers.optString(index)
            }.firstOrNull { it == "priority" || it == "fast" }
                ?: "priority".takeIf { speeds != null && (0 until speeds.length()).any { speeds.optString(it) == "fast" } }
            return ChatGptModel(
                slug = slug,
                displayName = model.optString("display_name").ifBlank { slug },
                acceptsImages = modalities == null || (0 until modalities.length()).any { modalities.optString(it) == "image" },
                efforts = efforts,
                defaultEffort = model.optString("default_reasoning_level").takeIf { it in efforts },
                fastTier = fastTier
            )
        }
    }
}

/** Responses API over the user's ChatGPT plan, which only admits `store: false` and `stream: true`. */
class ChatGptClient(
    private val auth: ChatGptAuth,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.MINUTES)
        .build()
) {
    suspend fun models(): List<ChatGptModel> = authorized({ url("$BASE_URL/models") }) { response ->
        val models = try {
            JSONObject(response.readTextLimited(MAX_CATALOG_BYTES)).getJSONArray("models")
        } catch (error: JSONException) {
            throw AiException(AiErrorKind.GENERAL, "Catálogo de modelos no válido", error)
        }
        (0 until models.length()).map(models::getJSONObject)
            .filter { it.optString("visibility") == "list" && it.optString("slug").isNotEmpty() }
            .map { ChatGptModel.fromCatalog(it) }
    }

    /** Streams one response and returns its output items, which must be replayed to continue after a tool call. */
    suspend fun respond(
        model: ChatGptModel,
        instructions: String,
        input: JSONArray,
        tools: JSONArray?,
        allowTools: Boolean,
        onText: (String) -> Unit
    ): List<JSONObject> {
        val payload = JSONObject()
            .put("model", model.slug)
            .put("instructions", instructions)
            .put("input", input)
            .put("store", false)
            .put("stream", true)
        model.effort?.takeIf { it in model.efforts }?.let {
            payload.put("reasoning", JSONObject().put("effort", it))
        }
        if (model.fast && model.fastTier != null) payload.put("service_tier", model.fastTier)
        if (tools != null) payload.put("tools", tools).put("tool_choice", if (allowTools) "auto" else "none")
        val body = payload.toString().toRequestBody(JSON_MEDIA_TYPE)
        return authorized({ url("$BASE_URL/responses").header("Accept", "text/event-stream").post(body) }) { response ->
            val source = response.body?.source() ?: throw IOException("Empty response")
            readEvents(source, onText)
        }
    }

    private suspend fun readEvents(source: BufferedSource, onText: (String) -> Unit): List<JSONObject> {
        val items = mutableListOf<JSONObject>()
        val data = StringBuilder()
        while (true) {
            currentCoroutineContext().ensureActive()
            val line = try { source.readUtf8LineStrict(MAX_EVENT_BYTES) } catch (error: EOFException) {
                throw AiException(AiErrorKind.OFFLINE, "La respuesta se interrumpió", error)
            }
            if (line.startsWith("data:")) {
                if (data.isNotEmpty()) data.append('\n')
                data.append(line.removePrefix("data:").removePrefix(" "))
                continue
            }
            if (line.isNotEmpty() || data.isEmpty()) continue
            val raw = data.toString()
            data.clear()
            if (raw == "[DONE]") continue
            val event = try { JSONObject(raw) } catch (error: JSONException) {
                throw AiException(AiErrorKind.GENERAL, "Respuesta no válida", error)
            }
            when (event.optString("type")) {
                "response.output_text.delta", "response.refusal.delta" -> onText(event.optString("delta"))
                "response.output_item.done" -> event.optJSONObject("item")?.let(items::add)
                "response.completed" -> return items
                "response.failed", "response.incomplete", "error" -> {
                    val error = event.optJSONObject("response")?.optJSONObject("error") ?: event.optJSONObject("error") ?: event
                    throw failure(null, error.optString("code"))
                }
            }
        }
    }

    private suspend fun <T> authorized(
        configure: Request.Builder.() -> Request.Builder, block: suspend (Response) -> T
    ): T {
        var rejected: String? = null
        while (true) {
            val token = auth.accessToken(rejected)
            val request = Request.Builder().configure().header("Authorization", "Bearer $token").build()
            val result = httpClient.newCall(request).executeCancellable { response ->
                if (response.isSuccessful) return@executeCancellable Result.success(block(response))
                val code = errorCode(response)
                if (response.code == 401 && rejected == null) null else throw failure(response.code, code)
            }
            if (result != null) return result.getOrThrow()
            rejected = token
        }
    }

    private fun errorCode(response: Response): String = try {
        JSONObject(response.readTextLimited(MAX_ERROR_BYTES)).optJSONObject("error")?.optString("code").orEmpty()
    } catch (_: JSONException) {
        ""
    } catch (_: IOException) {
        ""
    }

    private fun failure(status: Int?, code: String): AiException {
        val kind = when {
            code == "subscription_sharing_user_not_eligible" -> AiErrorKind.NOT_ELIGIBLE
            code == "subscription_sharing_usage_limit_exceeded" || status == 429 -> AiErrorKind.USAGE_LIMIT
            code == "subscription_sharing_unsupported_capability" -> AiErrorKind.UNSUPPORTED
            code.startsWith("chatpass_v2_") -> AiErrorKind.PLAN_NOT_ENABLED
            status == 401 || code == "subscription_sharing_invalid_user" -> AiErrorKind.SESSION_EXPIRED
            status == 403 -> AiErrorKind.NOT_ELIGIBLE
            (status ?: 0) >= 500 || code.endsWith("_unavailable") || code == "server_error" -> AiErrorKind.UNAVAILABLE
            else -> AiErrorKind.GENERAL
        }
        return AiException(kind, "ChatGPT request failed (${status ?: "stream"} $code)")
    }

    private companion object {
        const val BASE_URL = "https://api.openai.com/v1"
        const val MAX_CATALOG_BYTES = 4L * 1024 * 1024
        const val MAX_ERROR_BYTES = 64L * 1024
        const val MAX_EVENT_BYTES = 8L * 1024 * 1024
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
