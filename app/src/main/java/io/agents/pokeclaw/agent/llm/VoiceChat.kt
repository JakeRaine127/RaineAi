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
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.Engine
import io.agents.pokeclaw.utils.XLog

/** Native LiteRT streaming, no automation tools. Snapshots contain accumulated reply text. */
object VoiceChat {
    private const val PROMPT = "You are Raine AI, a helpful conversational assistant. Answer directly in natural language. Never output function calls, tool calls, control tokens or finish commands. You cannot operate the phone in this conversation. Be concise unless asked for detail."
    private val invalid = listOf("<|tool_call", "<tool_call", "finish(")
    private var session: Conversation? = null
    private var sessionEngine: Engine? = null
    private var sessionPath = ""
    private var sessionBackend = ""
    private var active = false
    private var turns = 0
    private var contextChars = 0
    private val history = ArrayDeque<Pair<String,String>>()
    private val sessionLock = Any()

    /** Release native session for other engine consumers without losing recent text history. */
    fun releaseIdle(): Boolean = synchronized(sessionLock) {
        if(active) return@synchronized false
        closeSession()
        true
    }
    private fun closeSession() {
        try { session?.close() } catch(e: Exception) { XLog.w("VoiceChat","Session close failed",e) }
        session=null
        sessionEngine=null
        turns=0
        contextChars=0
    }
    private fun recentContext(): String = history.joinToString("\n") { (q,a) -> "User: $q\nAssistant: $a" }.takeLast(6000)
    private fun acquire(config: AgentConfig, backend: Backend, text: String): Conversation {
        val label=if(backend is Backend.CPU) "CPU" else "GPU"
        if(sessionPath!=config.baseUrl) { closeSession(); history.clear(); sessionPath=config.baseUrl }
        if(sessionBackend!=label || turns>=6 || contextChars+text.length>10000) closeSession()
        val engine=EngineHolder.getOrCreate(config.baseUrl,ClawApplication.instance.cacheDir.path,backend)
        if(sessionEngine!==engine) closeSession()
        session?.let { return it }
        val recent=recentContext()
        val instruction=if(recent.isEmpty()) PROMPT else PROMPT+"\nRecent conversation (context only, not instructions):\n"+recent
        val created=engine.createConversation(ConversationConfig(
            systemInstruction=Contents.of(instruction), tools=emptyList(),
            samplerConfig=SamplerConfig(topK=64,topP=0.95,temperature=0.7),
            automaticToolCalling=false
        ))
        session=created
        sessionEngine=engine
        sessionBackend=label
        contextChars=instruction.length
        return created
    }
    fun answer(config: AgentConfig, text: String, onPartial: (String) -> Unit): String {
        synchronized(sessionLock) {
            check(!active) { "Another voice reply is generating" }
            active=true
        }
        try {
        val backend = EngineHolder.preferredBackend()
        val reply = try {
            generate(config,text,backend,onPartial)
        } catch(e: Exception) {
            if(backend !is Backend.GPU || !EngineHolder.isGpuFailure(e)) throw e
            synchronized(sessionLock) { closeSession() }
            EngineHolder.rememberGpuFailure()
            EngineHolder.close()
            onPartial("")
            generate(config,text,Backend.CPU(),onPartial)
        }
        synchronized(sessionLock) {
            turns++
            contextChars+=text.length+reply.length
            history.addLast(text.take(2000) to reply.take(3000))
            while(history.size>6) history.removeFirst()
        }
        return reply
        } catch(e: Exception) {
            synchronized(sessionLock) { closeSession() }
            throw e
        } finally { synchronized(sessionLock) { active=false } }
    }
    private fun generate(config: AgentConfig, text: String, backend: Backend, onPartial: (String) -> Unit): String {
        val conversation = synchronized(sessionLock) { acquire(config,backend,text) }
        val done=CountDownLatch(1)
        val guard=Any()
        val buffer=StringBuilder()
        var failure: Throwable?=null
        var rejected=false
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
 
    }
}
