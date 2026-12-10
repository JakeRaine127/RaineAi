package io.agents.pokeclaw.agent
import io.agents.pokeclaw.agent.llm.ToolOutputGuard
import io.agents.pokeclaw.agent.llm.InvalidToolOutput
import org.junit.Test
import org.junit.Assert.*

class ToolOutputGuardTest {
    @Test fun normalText() { assertNull(ToolOutputGuard.parseText("Here are ten website ideas.")) }
    @Test fun completeEnvelope() {
        val c=ToolOutputGuard.parseText("""<tool_call>{"name":"tap","arguments":{"x":1,"y":2}}</tool_call>""")!!
        assertEquals("tap",c.name)
        assertEquals(1,c.arguments.get("x").asInt)
    }
    @Test fun malformedOutputsRejected() {
        listOf("<|tool_call>call:Chat{website ideas", "finish()", """<tool_call>{"name":"tap","arguments":{}}</tool_call> extra""", """<tool_call>{"name":"tap","arguments":{"x":1,"x":2}}</tool_call>""", """<tool_call>{"name":"tap","arguments":{"x":1}</tool_call>""").forEach {
            try { ToolOutputGuard.parseText(it); fail("Accepted malformed output") } catch(_: InvalidToolOutput) {}
        }
    }
    @Test fun splitMarkersHeldBack() { assertEquals("Hello ",ToolOutputGuard.safePartial("Hello <|tool_")) }
}
