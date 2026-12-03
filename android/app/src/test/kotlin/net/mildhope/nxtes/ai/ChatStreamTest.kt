package net.mildhope.nxtes.ai

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatStreamTest {
    private fun run(events: String, onText: (String) -> Unit = {}): Reply {
        val stream = ChatStream(onText)
        events.trimIndent().lines().forEach(stream::line)
        return stream.finish()
    }

    @Test
    fun buildsTextThinkingAndToolBlocks() {
        val shown = StringBuilder()
        val reply = run(
            """
            event: message_start
            data: {"type":"message_start","message":{"id":"m"}}

            event: content_block_start
            data: {"type":"content_block_start","index":0,"content_block":{"type":"thinking","thinking":"","signature":""}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":0,"delta":{"type":"signature_delta","signature":"abc"}}

            event: content_block_start
            data: {"type":"content_block_start","index":1,"content_block":{"type":"text","text":""}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"Vou "}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"ver."}}

            event: content_block_start
            data: {"type":"content_block_start","index":2,"content_block":{"type":"tool_use","id":"t1","name":"go_to_page","input":{}}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":2,"delta":{"type":"input_json_delta","partial_json":"{\"pa"}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":2,"delta":{"type":"input_json_delta","partial_json":"ge\": 3}"}}

            event: message_delta
            data: {"type":"message_delta","delta":{"stop_reason":"tool_use"}}

            """,
            onText = { shown.append(it) },
        )
        assertEquals("Vou ver.", shown.toString())
        assertEquals("tool_use", reply.stopReason)
        assertEquals("abc", reply.content[0]["signature"]!!.jsonPrimitive.content)
        assertEquals("Vou ver.", reply.content[1]["text"]!!.jsonPrimitive.content)
        val tool = reply.toolUses.single()
        assertEquals("3", tool["input"]!!.jsonObject["page"]!!.jsonPrimitive.content)
    }

    @Test
    fun toolWithoutInputGetsAnEmptyObject() {
        val reply = run(
            """
            data: {"type":"content_block_start","index":0,"content_block":{"type":"tool_use","id":"t","name":"get_todos","input":{}}}

            data: {"type":"message_delta","delta":{"stop_reason":"tool_use"}}

            """,
        )
        assertEquals(0, reply.toolUses.single()["input"]!!.jsonObject.size)
    }

    @Test(expected = StreamError::class)
    fun errorEventsThrow() {
        run(
            """
            event: error
            data: {"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}

            """,
        )
    }
}
