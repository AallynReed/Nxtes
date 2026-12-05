package net.mildhope.nxtes.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import net.mildhope.nxtes.sync.SyncClient
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSource
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class AiProvider(val label: String, val keysUrl: String) {
    ANTHROPIC("Anthropic", "https://console.anthropic.com/settings/keys"),
    OPENAI("OpenAI", "https://platform.openai.com/api-keys"),
    GOOGLE("Google", "https://aistudio.google.com/apikey"),
    DEEPSEEK("DeepSeek", "https://platform.deepseek.com/api_keys"),
}

/** The Claude models the Nxtes server offers; Sonnet unless the user picks another. */
enum class ServerModel(val id: String, val label: String) {
    SONNET("claude-sonnet-5-5", "Sonnet 5.5"),
    OPUS("claude-opus-5-5", "Opus 5.5"),
    HAIKU("claude-haiku-5-5", "Haiku 5.5"),
}

/** A provider refused the request; [status] is its HTTP status. */
class ProviderException(val status: Int, message: String?) : Exception(message)

/** Sends one turn of the conversation, kept in Anthropic's message format, and streams the reply back. */
interface ChatBackend {
    suspend fun reply(system: String, history: List<JsonObject>, tools: JsonArray, onText: (String) -> Unit): Reply
}

/** Through the Nxtes server, which holds the key. */
class ServerBackend(private val client: SyncClient, private val model: ServerModel) : ChatBackend {
    override suspend fun reply(system: String, history: List<JsonObject>, tools: JsonArray, onText: (String) -> Unit): Reply {
        val body = buildJsonObject {
            put("model", model.id)
            put("system", system)
            put("messages", JsonArray(history))
            put("tools", tools)
        }
        val stream = ChatStream(onText)
        return client.aiMessages(body).use { readSse(it.body.source(), stream::line, stream::finish) }
    }
}

/** Straight to Anthropic with the user's own key, asking for what the Nxtes server asks for. */
class AnthropicBackend(
    private val key: String,
    private val model: String,
    private val base: String = "https://api.anthropic.com",
    /** Another provider's Anthropic-format endpoint, which takes only the basic request. */
    private val compatible: Boolean = false,
) : ChatBackend {
    override suspend fun reply(system: String, history: List<JsonObject>, tools: JsonArray, onText: (String) -> Unit): Reply {
        val body = buildJsonObject {
            put("model", model)
            put("max_tokens", MAX_TOKENS)
            put("stream", true)
            put("system", system)
            put("messages", JsonArray(history.map { m -> JsonObject(m + ("content" to JsonArray((m["content"] as? JsonArray)?.map { it.jsonObject.withoutExtras() } ?: emptyList()))) }))
            put("tools", tools)
            if (compatible && !thinkingThroughout(history)) put("thinking", buildJsonObject { put("type", "disabled") })
            if (!compatible) {
                put("output_config", buildJsonObject { put("effort", "medium") })
                put("cache_control", buildJsonObject { put("type", "ephemeral") })
                put("fallbacks", "default")
            }
        }
        val request = Request.Builder().url("$base/v1/messages").headers(headers()).post(body.toString().toRequestBody(JSON_TYPE)).build()
        val stream = ChatStream(onText)
        return send(request).use { readSse(it.body.source(), stream::line, stream::finish) }
    }

    suspend fun models(): List<String> {
        val request = Request.Builder().url("$base/v1/models?limit=100").headers(headers()).build()
        val json = send(request).use { Json.parseToJsonElement(it.body.string()).jsonObject }
        return json["data"]?.jsonArray.orEmpty().mapNotNull { it.jsonObject.str("id") }.filter { it.startsWith("claude") && "fable" !in it }
    }

    private fun headers() = if (compatible) {
        okhttp3.Headers.headersOf("x-api-key", key, "anthropic-version", "2023-06-01")
    } else {
        okhttp3.Headers.headersOf("x-api-key", key, "anthropic-version", "2026-10-21", "anthropic-beta", "server-side-fallback-2026-07-01")
    }
}

internal const val MAX_TOKENS = 16000

/** Whether every earlier reply kept its thinking, which DeepSeek needs back when it thinks with tools. */
private fun thinkingThroughout(history: List<JsonObject>) = history.filter { it.str("role") == "assistant" }.all { m ->
    (m["content"] as? JsonArray)?.any { (it as? JsonObject)?.str("type") == "thinking" } == true
}

/** Overrides the providers' addresses, for testing against a local stand-in. */
var providerBase: String? = null

fun backendFor(provider: AiProvider, key: String, model: String): ChatBackend {
    val base = providerBase
    return when (provider) {
        AiProvider.ANTHROPIC -> AnthropicBackend(key, model, base ?: "https://api.anthropic.com")
        AiProvider.OPENAI -> OpenAiBackend(key, model, base ?: "https://api.openai.com")
        AiProvider.GOOGLE -> GeminiBackend(key, model, base ?: "https://generativelanguage.googleapis.com")
        AiProvider.DEEPSEEK -> AnthropicBackend(key, model, (base ?: "https://api.deepseek.com") + "/anthropic", compatible = true)
    }
}

/** The provider's chat models, as its own list gives them. */
suspend fun modelsFor(provider: AiProvider, key: String): List<String> = when (provider) {
    AiProvider.ANTHROPIC -> AnthropicBackend(key, "", providerBase ?: "https://api.anthropic.com").models()
    AiProvider.OPENAI -> OpenAiBackend(key, "", providerBase ?: "https://api.openai.com").models()
    AiProvider.GOOGLE -> GeminiBackend(key, "", providerBase ?: "https://generativelanguage.googleapis.com").models()
    AiProvider.DEEPSEEK -> {
        val request = Request.Builder().url((providerBase ?: "https://api.deepseek.com") + "/models").header("Authorization", "Bearer $key").build()
        val json = send(request).use { Json.parseToJsonElement(it.body.string()).jsonObject }
        json["data"]?.jsonArray.orEmpty().mapNotNull { it.jsonObject.str("id") }
    }
}

fun defaultModel(provider: AiProvider) = when (provider) {
    AiProvider.ANTHROPIC -> "claude-sonnet-5-5"
    AiProvider.OPENAI -> "gpt-6.1-terra"
    AiProvider.GOOGLE -> "gemini-3.8-flash"
    AiProvider.DEEPSEEK -> "deepseek-v4-pro"
}
internal val JSON_TYPE = "application/json".toMediaType()

internal val aiHttp: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(20, TimeUnit.SECONDS)
    .readTimeout(120, TimeUnit.SECONDS)
    .build()

/** Sends [request] and returns the response, or throws [ProviderException] with the provider's message. */
internal suspend fun send(request: Request): Response {
    val response = aiHttp.newCall(request).await()
    if (response.isSuccessful) return response
    val text = response.use { it.body.string() }
    val message = runCatching {
        val json = Json.parseToJsonElement(text)
        val error = (json as? JsonObject)?.get("error") ?: (json as? JsonArray)?.firstOrNull()?.jsonObject?.get("error")
        (error as? JsonObject)?.str("message") ?: (error as? kotlinx.serialization.json.JsonPrimitive)?.content
    }.getOrNull() ?: text.take(300)
    val status = when {
        response.code == 400 && "API_KEY_INVALID" in text -> 401
        response.code == 429 && ("insufficient_quota" in text || "credit_balance_exhausted" in text) -> 402
        else -> response.code
    }
    throw ProviderException(status, message)
}

/** Feeds a server-sent event stream to [line] until it ends, then returns [finish]'s result. */
internal suspend fun <T> readSse(source: BufferedSource, line: (String) -> Unit, finish: () -> T): T = withContext(Dispatchers.IO) {
    while (true) {
        coroutineContext.ensureActive()
        line(source.readUtf8Line() ?: break)
    }
    finish()
}

internal suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            if (continuation.isActive) continuation.resume(response) else response.close()
        }

        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) continuation.resumeWithException(e)
        }
    })
}

/** Fields a backend keeps on a block for its own provider start with this, and other providers never see them. */
internal const val EXTRA = "x_"

internal fun JsonObject.withoutExtras() = JsonObject(filterKeys { !it.startsWith(EXTRA) })

/**
 * The conversation as any model can continue it: no thinking blocks, which are bound to the model
 * that wrote them, and no provider-only fields.
 */
fun portable(history: List<JsonObject>): List<JsonObject> = history.map { message ->
    val content = (message["content"] as? JsonArray)?.map { it.jsonObject } ?: return@map message
    val kept = content.filter { it.str("type") !in setOf("thinking", "redacted_thinking") }.map { it.withoutExtras() }
        .ifEmpty { listOf(buildJsonObject { put("type", "text"); put("text", "…") }) }
    JsonObject(message + ("content" to JsonArray(kept)))
}
