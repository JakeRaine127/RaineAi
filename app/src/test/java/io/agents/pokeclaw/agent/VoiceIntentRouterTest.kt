package io.agents.pokeclaw.agent
import org.junit.Assert.*
import org.junit.Test
class VoiceIntentRouterTest {
    @Test fun defaultChat() {
        listOf("Open WhatsApp","Send a message","Restart the market worker","This is a test message to see what you can do","What does perform this task mean?","task: open camera").forEach {
            assertEquals(it,VoiceIntentRouter.Mode.CHAT,VoiceIntentRouter.route(it))
        }
    }
    @Test fun explicitTask() {
        val d=VoiceIntentRouter.decide("Please perform this task: open WhatsApp")
        assertEquals(VoiceIntentRouter.Mode.AUTOMATION,d.mode)
        assertEquals("open WhatsApp",d.text)
        assertFalse(d.armNext)
    }
    @Test fun nextMessage() {
        assertTrue(VoiceIntentRouter.decide("Perform this task.").armNext)
        assertEquals(VoiceIntentRouter.Mode.AUTOMATION,VoiceIntentRouter.decide("Open WhatsApp",true).mode)
        assertEquals("",VoiceIntentRouter.decide("Just chat",true).text)
    }
}
