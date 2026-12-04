package net.mildhope.nxtes.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * OpenAI's Responses API, which current models need for tools. Nothing is stored at OpenAI: each
 * reasoning item comes back encrypted, rides along in the history and is sent again with the next turn.
 */
class OpenAiBackend(private val key: String, private val model: String, private val base: String = "https://api.openai.com") : ChatBackend {
    override suspend fun reply(system: String, history: List<JsonObject>, tools: JsonArray, onText: (String) -> Unit): Reply = try {
        request(system, history, tools, onText, reasoning = true)
    } catch (e: ProviderException) {
        // Older models take no reasoning settings.
        if (e.status != 400 || e.message?.contains("reasoning") != true) throw e
        request(system, history, tools, onText, reasoning = false)
    }

    private suspend fun request(system: String, history: List<JsonObject>, tools: JsonArray, onText: (String) -> Unit, reasoning: Boolean): Reply {
        val body = buildJsonObject {
            put("model", model)
            put("instructions", system)
            put("input", input(history))
            putJsonArray("tools") {
                tools.forEach { t ->
                    val tool = t.jsonObject
                    addJsonObject {
                        put("type", "function")
                        put("name", tool.str("name"))
                        put("description", tool.str("description"))
                        put("parameters", tool["input_schema"]!!)
                        put("strict", false)
                    }
                }
            }
            put("stream", true)
            put("store", false)
            if (reasoning) {
                putJsonArray("include") { add("reasoning.encrypted_content") }
                putJsonObject("reasoning") { put("effort", "medium") }
            }
            put("max_output_tokens", OPENAI_MAX_TOKENS)
        }
        val request = Request.Builder().url("$base/v1/responses").header("Authorization", "Bearer $key")
            .post(body.toString().toRequestBody(JSON_TYPE)).build()
        val stream = ResponsesStream(onText)
        return send(request).use { readSse(it.body.source(), stream::line, stream::finish) }
    }

    suspend fun models(): List<String> {
        val request = Request.Builder().url("$base/v1/models").header("Authorization", "Bearer $key").build()
        val json = send(request).use { Json.parseToJsonElement(it.body.string()).jsonObject }
        return json["data"]?.jsonArray.orEmpty().mapNotNull { it.jsonObject.str("id") }
            .filter { id -> (id.startsWith("gpt-") || id.startsWith("o")) && NOT_CHAT.none { it in id } }
            .sortedDescending()
    }

    private fun input(history: List<JsonObject>) = buildJsonArray {
        history.forEach { message ->
            val role = message.str("role")
            val blocks = (message["content"] as? JsonArray)?.map { it.jsonObject }.orEmpty()
            blocks.forEach { block ->
                when (block.str("type")) {
                    "text" -> addJsonObject {
                        put("role", role)
                        put("content", block.str("text").orEmpty())
                    }
                    "tool_use" -> addJsonObject {
                        put("type", "function_call")
                        put("call_id", block.str("id"))
                        put("name", block.str("name"))
                        put("arguments", (block["input"] ?: JsonObject(emptyMap())).toString())
                    }
                    "tool_result" -> addJsonObject {
                        put("type", "function_call_output")
                        put("call_id", block.str("tool_use_id"))
                        val text = resultText(block)
                        put("output", if (block["is_error"] == JsonPrimitive(true)) "Error: $text" else text)
                    }
                    "thinking" -> (block["${EXTRA}openai"] as? JsonObject)?.let { add(it) }
                }
            }
        }
    }

    private companion object {
        val NOT_CHAT = listOf("embedding", "tts", "whisper", "dall-e", "image", "audio", "realtime", "transcribe", "moderation", "search", "instruct")
    }
}

internal const val OPENAI_MAX_TOKENS = 32000

internal fun resultText(block: JsonObject): String = when (val c = block["content"]) {
    is JsonPrimitive -> c.content
    is JsonArray -> c.mapNotNull { (it as? JsonObject)?.str("text") }.joinToString("\n")
    else -> ""
}

/** Builds a [Reply] in Anthropic's shape from a Responses API event stream. */
private class ResponsesStream(private val onText: (String) -> Unit) {
    private val items = sortedMapOf<Int, JsonObject>()
    private var stop: String? = null
    private val data = StringBuilder()

    fun line(line: String) {
        when {
            line.isEmpty() -> dispatch()
            line.startsWith("data:") -> data.append(line.removePrefix("data:").trimStart())
        }
    }

    fun finish(): Reply {
        dispatch()
        val content = items.values.mapNotNull { item ->
            when (item.str("type")) {
                "reasoning" -> buildJsonObject {
                    put("type", "thinking")
                    put("thinking", "")
                    put("signature", "")
                    put("${EXTRA}openai", item)
                }
                "message" -> {
                    val parts = item["content"]?.jsonArray.orEmpty().map { it.jsonObject }
                    if (parts.any { it.str("type") == "refusal" }) stop = "refusal"
                    val text = parts.mapNotNull { it.str("text") }.joinToString("")
                    if (text.isEmpty()) null else buildJsonObject { put("type", "text"); put("text", text) }
                }
                "function_call" -> buildJsonObject {
                    put("type", "tool_use")
                    put("id", item.str("call_id"))
                    put("name", item.str("name"))
                    put("input", runCatching { Json.parseToJsonElement(item.str("arguments").orEmpty()).jsonObject }.getOrDefault(JsonObject(emptyMap())))
                }
                else -> null
            }
        }
        val reason = stop ?: if (content.any { it.str("type") == "tool_use" }) "tool_use" else "end_turn"
        return Reply(content, reason)
    }

    private fun dispatch() {
        if (data.isEmpty()) return
        val raw = data.toString()
        data.clear()
        if (raw == "[DONE]") return
        val json = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return
        when (json.str("type")) {
            "response.output_text.delta" -> json.str("delta")?.let(onText)
            "response.output_item.done" -> {
                val index = json.int("output_index") ?: items.size
                json["item"]?.jsonObject?.let { items[index] = it }
            }
            "response.incomplete" -> stop = "max_tokens"
            "response.failed" -> throw StreamError(
                json["response"]?.jsonObject?.get("error")?.let { (it as? JsonObject)?.str("message") } ?: "the response failed",
            )
            "error" -> throw StreamError(json.str("message") ?: (json["error"] as? JsonObject)?.str("message") ?: "stream error")
        }
    }
}
