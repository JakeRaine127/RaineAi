package io.agents.pokeclaw.agent.llm

import io.agents.pokeclaw.agent.AgentConfig
import dev.langchain4j.data.message.SystemMessage
import dev.langchain4j.data.message.UserMessage

/** Single-turn conversational path. No tool declarations, device context or action loop. */
object VoiceChat {
    private const val PROMPT = "You are Raine AI, a helpful conversational assistant. Answer the user's question directly in natural language. Never output function calls, tool calls, control tokens or finish commands. You cannot operate the phone in this conversation. Be concise unless asked for detail."
    fun answer(config: AgentConfig, text: String): String {
        val client = LocalLlmClient(config.copy(systemPrompt = PROMPT, temperature = 0.7))
        try {
            val result = client.chat(listOf(SystemMessage.from(PROMPT), UserMessage.from(text)), emptyList())
            val reply = result.text.orEmpty().trim()
            if (result.hasToolExecutionRequests() || reply.contains("<|tool_call") || reply.contains("<tool_call") || reply.contains("finish(") || reply.isBlank()) {
                throw IllegalStateException("The local model did not return a valid conversational answer. Please try again.")
            }
            return reply
        } finally { client.close() }
    }
}
