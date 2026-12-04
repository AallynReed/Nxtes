package net.mildhope.nxtes.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
import java.util.UUID

/**
 * Google's Gemini API. Thought signatures come back on parts and have to be sent again on the same
 * parts, so they ride along in the history beside the blocks they came with.
 */
class GeminiBackend(
    private val key: String,
    private val model: String,
    private val base: String = "https://generativelanguage.googleapis.com",
) : ChatBackend {
    override suspend fun reply(system: String, history: List<JsonObject>, tools: JsonArray, onText: (String) -> Unit): Reply {
        val body = buildJsonObject {
            putJsonObject("systemInstruction") { putJsonArray("parts") { addJsonObject { put("text", system) } } }
            put("contents", contents(history))
            putJsonArray("tools") {
                addJsonObject {
                    putJsonArray("functionDeclarations") {
                        tools.forEach { t ->
                            val tool = t.jsonObject
                            addJsonObject {
                                put("name", tool.str("name"))
                                put("description", tool.str("description"))
                                val schema = tool["input_schema"]!!.jsonObject
                                if ((schema["properties"] as? JsonObject)?.isNotEmpty() == true) put("parameters", geminiSchema(schema))
                            }
                        }
                    }
                }
            }
            putJsonObject("generationConfig") { put("maxOutputTokens", GEMINI_MAX_TOKENS) }
        }
        val request = Request.Builder().url("$base/v1beta/models/$model:streamGenerateContent?alt=sse")
            .header("x-goog-api-key", key).post(body.toString().toRequestBody(JSON_TYPE)).build()
        val stream = GeminiStream(onText)
        return send(request).use { readSse(it.body.source(), stream::line, stream::finish) }
    }

    suspend fun models(): List<String> {
        val request = Request.Builder().url("$base/v1beta/models?pageSize=1000").header("x-goog-api-key", key).build()
        val json = send(request).use { Json.parseToJsonElement(it.body.string()).jsonObject }
        return json["models"]?.jsonArray.orEmpty().map { it.jsonObject }
            .filter { m -> m["supportedGenerationMethods"]?.jsonArray.orEmpty().any { (it as? JsonPrimitive)?.content == "generateContent" } }
            .mapNotNull { it.str("name")?.removePrefix("models/") }
            .filter { it.startsWith("gemini") }
            .sortedDescending()
    }

    private fun contents(history: List<JsonObject>): JsonArray {
        val names = HashMap<String, String>()
        return buildJsonArray {
            history.forEach { message ->
                val blocks = (message["content"] as? JsonArray)?.map { it.jsonObject }.orEmpty()
                var signed = false
                val parts = buildJsonArray {
                    blocks.forEach { block ->
                        val sig = block.str("${EXTRA}sig")
                        when (block.str("type")) {
                            "text" -> addJsonObject {
                                put("text", block.str("text").orEmpty())
                                sig?.let { put("thoughtSignature", it) }
                            }
                            "tool_use" -> addJsonObject {
                                val id = block.str("id").orEmpty()
                                names[id] = block.str("name").orEmpty()
                                putJsonObject("functionCall") {
                                    if (block["${EXTRA}gid"] == JsonPrimitive(true)) put("id", id)
                                    put("name", block.str("name"))
                                    put("args", block["input"] ?: JsonObject(emptyMap()))
                                }
                                val signature = sig ?: if (!signed) PLACEHOLDER_SIGNATURE else null
                                signature?.let { put("thoughtSignature", it) }
                                signed = true
                            }
                            "tool_result" -> addJsonObject {
                                val id = block.str("tool_use_id").orEmpty()
                                putJsonObject("functionResponse") {
                                    if (!id.startsWith(LOCAL_ID)) put("id", id)
                                    put("name", names[id].orEmpty())
                                    putJsonObject("response") {
                                        put(if (block["is_error"] == JsonPrimitive(true)) "error" else "result", resultText(block))
                                    }
                                }
                            }
                        }
                    }
                }
                if (parts.isNotEmpty()) addJsonObject {
                    put("role", if (message.str("role") == "assistant") "model" else "user")
                    put("parts", parts)
                }
            }
        }
    }

    companion object {
        const val GEMINI_MAX_TOKENS = 32768
        const val LOCAL_ID = "local_"

        /** What Google's docs give for calls whose signature was lost, such as ones another model made. */
        private const val PLACEHOLDER_SIGNATURE = "skip_thought_signature_validator"

        private val UNSUPPORTED = setOf("additionalProperties", "\$schema", "\$ref", "\$defs", "oneOf", "allOf", "not", "const")

        /** The tool's JSON Schema in the subset Gemini takes. */
        fun geminiSchema(schema: JsonElement): JsonElement = when (schema) {
            is JsonObject -> JsonObject(schema.filterKeys { it !in UNSUPPORTED }.mapValues { (k, v) -> if (k == "enum" || k == "required") v else geminiSchema(v) })
            is JsonArray -> JsonArray(schema.map(::geminiSchema))
            else -> schema
        }
    }
}

/** Builds a [Reply] in Anthropic's shape from Gemini's streamed responses. */
private class GeminiStream(private val onText: (String) -> Unit) {
    private val blocks = mutableListOf<JsonObject>()
    private val text = StringBuilder()
    private var textSig: String? = null
    private var finish: String? = null
    private var blocked = false
    private val data = StringBuilder()

    fun line(line: String) {
        when {
            line.isEmpty() -> dispatch()
            line.startsWith("data:") -> data.append(line.removePrefix("data:").trimStart())
        }
    }

    fun finish(): Reply {
        dispatch()
        flushText()
        val reason = when {
            blocked -> "refusal"
            finish == "MAX_TOKENS" || finish == "CONTINUATION" -> "max_tokens"
            finish != null && finish in REFUSED -> "refusal"
            blocks.any { it.str("type") == "tool_use" } -> "tool_use"
            else -> "end_turn"
        }
        return Reply(blocks.toList(), reason)
    }

    private fun flushText() {
        if (text.isEmpty() && textSig == null) return
        blocks += buildJsonObject {
            put("type", "text")
            put("text", text.toString().ifEmpty { " " })
            textSig?.let { put("${EXTRA}sig", it) }
        }
        text.clear()
        textSig = null
    }

    private fun dispatch() {
        if (data.isEmpty()) return
        val json = runCatching { Json.parseToJsonElement(data.toString()).jsonObject }.getOrNull()
        data.clear()
        json ?: return
        (json["error"] as? JsonObject)?.let { throw StreamError(it.str("message") ?: "stream error") }
        if ((json["promptFeedback"] as? JsonObject)?.str("blockReason") != null) blocked = true
        val candidate = json["candidates"]?.jsonArray?.firstOrNull()?.jsonObject ?: return
        candidate.str("finishReason")?.let { finish = it }
        if (finish == "MALFORMED_FUNCTION_CALL") throw StreamError("the model sent a tool call that couldn't be read")
        val parts = candidate["content"]?.jsonObject?.get("parts")?.jsonArray.orEmpty().map { it.jsonObject }
        parts.forEach { part ->
            val sig = part.str("thoughtSignature")
            val call = part["functionCall"] as? JsonObject
            when {
                call != null -> {
                    flushText()
                    val given = call.str("id")
                    blocks += buildJsonObject {
                        put("type", "tool_use")
                        put("id", given ?: (GeminiBackend.LOCAL_ID + UUID.randomUUID().toString().replace("-", "")))
                        put("name", call.str("name"))
                        put("input", call["args"] as? JsonObject ?: JsonObject(emptyMap()))
                        if (given != null) put("${EXTRA}gid", true)
                        sig?.let { put("${EXTRA}sig", it) }
                    }
                }
                part["thought"] == JsonPrimitive(true) -> Unit
                part.containsKey("text") -> {
                    val t = part.str("text").orEmpty()
                    if (t.isNotEmpty()) {
                        text.append(t)
                        onText(t)
                    }
                    if (sig != null) textSig = sig
                }
            }
        }
    }

    private companion object {
        val REFUSED = setOf("SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII", "LANGUAGE")
    }
}
