package net.mildhope.nxtes.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** One reply from Claude: its content blocks as the API needs them back, and why it stopped. */
class Reply(val content: List<JsonObject>, val stopReason: String?) {
    val toolUses get() = content.filter { it.str("type") == "tool_use" }
}

class StreamError(message: String) : Exception(message)

/** Builds a [Reply] from the API's server-sent events, reporting text as it arrives. */
class ChatStream(private val onText: (String) -> Unit) {
    private val blocks = sortedMapOf<Int, JsonObject>()
    private val text = HashMap<Int, StringBuilder>()
    private val thinking = HashMap<Int, StringBuilder>()
    private val signature = HashMap<Int, StringBuilder>()
    private val input = HashMap<Int, StringBuilder>()
    private var stopReason: String? = null
    private var event: String? = null
    private val data = StringBuilder()

    /** Feeds one line of the stream. */
    fun line(line: String) {
        when {
            line.isEmpty() -> dispatch()
            line.startsWith("event:") -> event = line.removePrefix("event:").trim()
            line.startsWith("data:") -> data.append(line.removePrefix("data:").trimStart())
        }
    }

    fun finish(): Reply {
        dispatch()
        val content = blocks.map { (i, block) ->
            val out = block.toMutableMap()
            when (block.str("type")) {
                "text" -> out["text"] = JsonPrimitive((block.str("text") ?: "") + (text[i] ?: ""))
                "thinking" -> {
                    out["thinking"] = JsonPrimitive((block.str("thinking") ?: "") + (thinking[i] ?: ""))
                    out["signature"] = JsonPrimitive((block.str("signature") ?: "") + (signature[i] ?: ""))
                }
                "tool_use" -> out["input"] = input[i]?.toString()?.takeIf { it.isNotBlank() }
                    ?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() as? JsonObject }
                    ?: (block["input"] as? JsonObject ?: JsonObject(emptyMap()))
            }
            JsonObject(out)
        }
        return Reply(content, stopReason)
    }

    private fun dispatch() {
        if (data.isEmpty()) {
            event = null
            return
        }
        val json = runCatching { Json.parseToJsonElement(data.toString()).jsonObject }.getOrNull()
        data.clear()
        event = null
        json ?: return
        val index = (json["index"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0
        when (json.str("type")) {
            "content_block_start" -> blocks[index] = json["content_block"]?.jsonObject ?: return
            "content_block_delta" -> {
                val delta = json["delta"]?.jsonObject ?: return
                when (delta.str("type")) {
                    "text_delta" -> delta.str("text")?.let {
                        text.getOrPut(index, ::StringBuilder).append(it)
                        onText(it)
                    }
                    "thinking_delta" -> delta.str("thinking")?.let { thinking.getOrPut(index, ::StringBuilder).append(it) }
                    "signature_delta" -> delta.str("signature")?.let { signature.getOrPut(index, ::StringBuilder).append(it) }
                    "input_json_delta" -> delta.str("partial_json")?.let { input.getOrPut(index, ::StringBuilder).append(it) }
                }
            }
            "message_delta" -> json["delta"]?.jsonObject?.str("stop_reason")?.let { stopReason = it }
            "error" -> throw StreamError(json["error"]?.jsonObject?.str("message") ?: "stream error")
        }
    }
}

fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

fun JsonElement.int(key: String): Int? = (this as? JsonObject)?.get(key)?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()?.toInt()
