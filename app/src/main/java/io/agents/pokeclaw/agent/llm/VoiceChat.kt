package io.agents.pokeclaw.agent.llm

import io.agents.pokeclaw.agent.AgentConfig
import io.agents.pokeclaw.ClawApplication
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import java.util.concurrent.CountDownLatch

/** Native LiteRT streaming, no automation tools. Snapshots contain accumulated reply text. */
object VoiceChat {
    private const val PROMPT = "You are Raine AI, a helpful conversational assistant. Answer directly in natural language. Never output function calls, tool calls, control tokens or finish commands. You cannot operate the phone in this conversation. Be concise unless asked for detail."
    private val invalid = listOf("<|tool_call", "<tool_call", "finish(")
    fun answer(config: AgentConfig, text: String, onPartial: (String) -> Unit): String {
        val backend = EngineHolder.preferredBackend()
        return try {
            generate(config,text,backend,onPartial)
        } catch(e: Exception) {
            if(backend !is Backend.GPU || !EngineHolder.isGpuFailure(e)) throw e
            EngineHolder.rememberGpuFailure()
            EngineHolder.close()
            onPartial("")
            generate(config,text,Backend.CPU(),onPartial)
        }
    }
    private fun generate(config: AgentConfig, text: String, backend: Backend, onPartial: (String) -> Unit): String {
        val engine = EngineHolder.getOrCreate(config.baseUrl,ClawApplication.instance.cacheDir.path,backend)
        val conversation = engine.createConversation(ConversationConfig(
            systemInstruction=Contents.of(PROMPT), tools=emptyList(),
            samplerConfig=SamplerConfig(topK=64,topP=0.95,temperature=0.7),
            automaticToolCalling=false
        ))
        val done=CountDownLatch(1)
        val guard=Any()
        val buffer=StringBuilder()
        var failure: Throwable?=null
        var rejected=false
        try {
            conversation.sendMessageAsync(text,object: MessageCallback {
                override fun onMessage(message: Message) {
                    synchronized(guard) {
                        if(rejected || failure!=null)return
                        buffer.append(message.contents.toString())
                        val accumulated=buffer.toString()
                        if(!message.toolCalls.isNullOrEmpty() || invalid.any { accumulated.contains(it,true) }) {
                            rejected=true
                            onPartial("")
                            return
                        }
                        // Hold back suffixes that may be the start of a control marker.
                        val tail=invalid.flatMap { marker -> (1 until marker.length).map { marker.substring(0,it) } }
                            .filter { accumulated.endsWith(it,true) }.maxOfOrNull { it.length } ?: 0
                        onPartial(accumulated.dropLast(tail).take(8000))
                    }
                }
                override fun onDone() { done.countDown() }
                override fun onError(throwable: Throwable) { synchronized(guard) { failure=throwable }; done.countDown() }
            })
            done.await()
            return synchronized(guard) {
                failure?.let { throw IllegalStateException(it.message ?: "Local inference failed",it) }
                val reply=buffer.toString().trim()
                if(rejected || reply.isBlank()) throw IllegalStateException("The local model did not return a valid conversational answer. Please try again.")
                reply.take(8000)
            }
        } finally { conversation.close() }
    }
}
