package io.agents.pokeclaw.agent

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceIntentRouterTest {
    @Test fun ordinaryQuestionsAreChat() {
        listOf("Hello can you understand me", "You're very slow", "Give me 10 website ideas for a fish and chip company", "Explain how to open WhatsApp", "Write an email to a client", "Can you give me ideas", "What is a worker").forEach {
            assertEquals(it, VoiceIntentRouter.Mode.CHAT, VoiceIntentRouter.route(it))
        }
    }
    @Test fun explicitActionsAreAutomation() {
        listOf("Open WhatsApp", "Restart the market worker", "Check my battery", "Are all my workers running?", "Take a screenshot", "Can you open the camera", "Send a message to Poppy", "automation: inspect the portfolios").forEach {
            assertEquals(it, VoiceIntentRouter.Mode.AUTOMATION, VoiceIntentRouter.route(it))
        }
    }
}
