// Copyright 2026 PokeClaw (agents.io). All rights reserved.
// Licensed under the Apache License, Version 2.0.

package io.agents.pokeclaw.agent.llm

import io.agents.pokeclaw.ClawApplication
import io.agents.pokeclaw.agent.AgentConfig
import io.agents.pokeclaw.utils.XLog
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.tool
import io.agents.pokeclaw.agent.llm.EngineHolder
import dev.langchain4j.agent.tool.ToolExecutionRequest
import dev.langchain4j.agent.tool.ToolSpecification
import dev.langchain4j.data.message.AiMessage
import dev.langchain4j.data.message.ChatMessage
import dev.langchain4j.data.message.SystemMessage
import dev.langchain4j.data.message.ToolExecutionResultMessage
import dev.langchain4j.data.message.UserMessage
import com.google.gson.Gson
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

/**
 * LlmClient implementation using Google LiteRT-LM SDK for on-device inference.
 *
 * Bridges the stateless LangChain4j chat interface (full message list per call)
 * to LiteRT-LM's stateful Conversation API (incremental messages).
 *
 * config.baseUrl is repurposed to hold the local model file path.
 */
class LocalLlmClient(private val config: AgentConfig) : LlmClient {

    private val GSON = Gson()

    // Engine is now owned by EngineHolder (shared with ComposeChatActivity).
    // We keep a local reference only for null-check convenience — the source of
    // truth is EngineHolder.
    private var engine: Engine? = null
    private var conversation: com.google.ai.edge.litertlm.Conversation? = null
    private var processedMessageCount = 0

    private var gpuFailed = false

    private fun ensureEngine() {
        val modelPath = config.baseUrl
        val context = ClawApplication.instance
        // If GPU previously failed during inference, force CPU
        val backend = if (gpuFailed) com.google.ai.edge.litertlm.Backend.CPU() else EngineHolder.preferredBackend()

        try {
            val shared = EngineHolder.getOrCreate(modelPath, context.cacheDir.path, backend)
            if (engine !== shared) {
                XLog.i(TAG, "ensureEngine: obtained shared engine for $modelPath (${backend.javaClass.simpleName})")
                conversation = null
                processedMessageCount = 0
                sendCount = 0
                engine = shared
            }
        } catch (e: Exception) {
            XLog.e(TAG, "ensureEngine: failed to get engine from EngineHolder", e)
            throw e
        }
    }

    /**
     * Force engine to recreate with CPU backend. Called when GPU inference fails
     * (e.g. OpenCL library not found).
     */
    private fun fallbackToCpu() {
        XLog.w(TAG, "fallbackToCpu: GPU inference failed, switching to CPU")
        gpuFailed = true
        EngineHolder.rememberGpuFailure()
        processedMessageCount = 0
        sendCount = 0
        try { conversation?.close() } catch (_: Exception) {}
        conversation = null
        EngineHolder.close()
        engine = null
        ensureEngine()
    }

    /**
     * Create a new conversation with system prompt and tool declarations.
     */
    private fun createConversation(systemPrompt: String, toolSpecs: List<ToolSpecification>) {
        // LiteRT-LM only supports one session at a time — close existing first
        try { conversation?.close() } catch (_: Exception) {}
        conversation = null

        // Convert tool specs to native LiteRT-LM tools
        val nativeTools = toolSpecs.mapNotNull { spec ->
            try {
                val paramsJson = try { GSON.toJson(spec.parameters()) } catch (_: Exception) { "{}" }
                com.google.ai.edge.litertlm.tool(object : com.google.ai.edge.litertlm.OpenApiTool {
                    override fun getToolDescriptionJsonString(): String = GSON.toJson(mapOf(
                        "name" to spec.name(),
                        "description" to (spec.description() ?: ""),
                        "parameters" to try { GSON.fromJson(paramsJson, Any::class.java) } catch (_: Exception) { emptyMap<String, Any>() }
                    ))
                    override fun execute(params: String): String = "{}" // Execution handled by DefaultAgentService
                })
            } catch (e: Exception) {
                XLog.w(TAG, "Failed to wrap tool: ${spec.name()}", e)
                null
            }
        }

        XLog.i(TAG, "createConversation: ${nativeTools.size} native tools")

        val eng = engine ?: throw RuntimeException("LiteRT-LM engine not initialized — check model path: ${config.baseUrl}")
        val convConfig = ConversationConfig(
            systemInstruction = Contents.of(systemPrompt),
            tools = nativeTools,
            samplerConfig = SamplerConfig(
                topK = 64,
                topP = 0.95,
                temperature = config.temperature
            ),
            automaticToolCalling = false  // We handle execution in DefaultAgentService
        )

        // Retry with backoff — another client (chat UI) may still be closing its session
        var lastError: Exception? = null
        for (attempt in 1..5) {
            try {
                conversation = eng.createConversation(convConfig)
                processedMessageCount = 0
                return
            } catch (e: Exception) {
                lastError = e
                XLog.w(TAG, "createConversation attempt $attempt failed: ${e.message}")
                if (attempt < 5) Thread.sleep(1500)
            }
        }
        throw RuntimeException("Failed to create conversation after 5 retries: ${lastError?.message}", lastError)
    }

    private var sendCount = 0

    override fun chat(messages: List<ChatMessage>, toolSpecs: List<ToolSpecification>): LlmResponse {
        return try {
            chatInternal(messages, toolSpecs)
        } catch (e: Exception) {
            // GPU inference failure (OpenCL not found) — fallback to CPU and retry once
            if (!gpuFailed && EngineHolder.preferredBackend() is Backend.GPU && EngineHolder.isGpuFailure(e)) {
                XLog.w(TAG, "chat: GPU inference failed, retrying with CPU: ${e.message}")
                fallbackToCpu()
                chatInternal(messages, toolSpecs)
            } else {
                throw e
            }
        }
    }

    private fun chatInternal(messages: List<ChatMessage>, toolSpecs: List<ToolSpecification>): LlmResponse {
        ensureEngine()

        // Detect new task or recreate needed
        if (processedMessageCount == 0 || messages.size < processedMessageCount || sendCount >= 8) {
            val systemPrompt = messages.filterIsInstance<SystemMessage>().firstOrNull()?.text()
                ?: config.systemPrompt.ifEmpty { LOCAL_SYSTEM_PROMPT }
            createConversation(systemPrompt, toolSpecs)
            sendCount = 0
            processedMessageCount = 0
        }

        // Find new messages to send
        val newMessages = messages.subList(
            processedMessageCount.coerceAtMost(messages.size),
            messages.size
        )

        var lastResponse: Any? = null

        for (msg in newMessages) {
            when (msg) {
                is SystemMessage -> { /* handled in createConversation */ }
                is UserMessage -> {
                    val conv = conversation ?: throw RuntimeException("LiteRT-LM conversation not initialized — engine may have failed to load the model")
                    XLog.d(TAG, "chat: sendMessage user (${msg.singleText().take(80)}...) sendCount=$sendCount")
                    lastResponse = conv.sendMessage(msg.singleText())
                    sendCount++
                }
                is AiMessage -> { /* already in conversation state */ }
                is ToolExecutionResultMessage -> {
                    // Truncate tool results to prevent token overflow + reduce crash risk
                    val truncatedResult = msg.text().take(400)
                    val toolResultText = "[Tool ${msg.toolName()} result]: $truncatedResult"
                    val conv = conversation ?: throw RuntimeException("LiteRT-LM conversation not initialized — engine may have failed to load the model")
                    XLog.d(TAG, "chat: sendMessage toolResult (${toolResultText.take(80)}...) sendCount=$sendCount")
                    lastResponse = conv.sendMessage(toolResultText)
                    sendCount++
                }
            }
        }

        processedMessageCount = messages.size
        return parseResponse(lastResponse,toolSpecs)
    }

    override fun chatStreaming(
        messages: List<ChatMessage>,
        toolSpecs: List<ToolSpecification>,
        listener: StreamingListener
    ): LlmResponse {
        // For now, delegate to blocking chat and simulate streaming
        // LiteRT-LM streaming requires Flow or MessageCallback which needs more integration
        val response = chat(messages, toolSpecs)
        if (!response.text.isNullOrEmpty()) {
            listener.onPartialText(response.text)
        }
        listener.onComplete(response)
        return response
    }

    /**
     * Parse LiteRT-LM response into LlmResponse.
     *
     * The response text may contain tool calls in Gemma's function calling format:
     * <tool_call>{"name": "tap", "arguments": {"x": 100, "y": 200}}</tool_call>
     *
     * Or it may be plain text (thinking + final answer).
     */
    private fun parseResponse(response: Any?, toolSpecs: List<ToolSpecification>): LlmResponse {
        val allowed=toolSpecs.associateBy { it.name() }
        fun validated(name:String,args:com.google.gson.JsonObject): ToolExecutionRequest {
            val spec=allowed[name] ?: throw InvalidToolOutput()
            val schema=spec.parameters()
            val required=schema?.required().orEmpty()
            val properties=schema?.properties().orEmpty()
            if(!required.all { args.has(it) && !args.get(it).isJsonNull }) throw InvalidToolOutput()
            if(!args.keySet().all { properties.containsKey(it) }) throw InvalidToolOutput()
            return ToolExecutionRequest.builder()
                .id("local_"+java.util.UUID.randomUUID().toString())
                .name(name).arguments(GSON.toJson(args)).build()
        }
        if(response is com.google.ai.edge.litertlm.Message && !response.toolCalls.isNullOrEmpty()) {
            if(response.toolCalls.size!=1) throw InvalidToolOutput()
            val calls=response.toolCalls.map { validated(it.name,ToolOutputGuard.objectFrom(GSON.toJson(it.arguments))) }
            // Never expose the model's internal tool markup as user-facing text.
            return LlmResponse(text=null,toolExecutionRequests=calls)
        }
        val text=response?.toString().orEmpty().trim()
        val call=ToolOutputGuard.parseText(text)
        if(call!=null) return LlmResponse(text=null,toolExecutionRequests=listOf(validated(call.name,call.arguments)))
        return LlmResponse(text=text,toolExecutionRequests=emptyList())
    }

    override fun close() {
        XLog.i(TAG, "close() — closing conversation only (engine stays in EngineHolder)")
        try { conversation?.close() } catch (e: Exception) { XLog.w(TAG, "close conversation error", e) }
        conversation = null
        engine = null
        processedMessageCount = 0
        XLog.i(TAG, "close() — done")
    }

    companion object {
        private const val TAG = "LocalLlmClient"

        private const val LOCAL_SYSTEM_PROMPT = """You control an Android phone via tools. Screen shows elements as: [n1] "text" [flags] (x,y) where n1 is the node ID and (x,y) is the tap target.

Rules:
- Use open_app(app_name) to open apps, e.g. open_app("Camera"), open_app("WhatsApp")
- Use tap_node(node_id) to tap elements by node ID (preferred), e.g. tap_node("n3")
- Use tap(x,y) only when you know exact coordinates and no node ID is available
- Use input_text(text) to type into focused editable fields
- Use system_key(key) with key="back","home","enter" for navigation
- Use finish(summary) when task is complete
- One tool per turn. Read screen after each action.
- To message someone: use send_message(contact="Name", message="text", app="WhatsApp"). This handles everything automatically.
- Do NOT try to navigate messaging apps manually — always use send_message tool instead."""

        // Pattern 1: Standard <tool_call>...</tool_call> tags (preferred format)
        private val TOOL_CALL_PATTERN = Regex("""<tool_call>(.*?)</tool_call>""", RegexOption.DOT_MATCHES_ALL)

        // Pattern 2: Gemma 4 native trained token format: <|tool_call>call:name{key:<|"|>value<|"|>}<tool_call|>
        // This is the format Gemma 4 E2B emits when using its built-in function calling tokens
        private val GEMMA4_NATIVE_PATTERN = Regex("""<\|tool_call>(.*?)<tool_call\|>""", RegexOption.DOT_MATCHES_ALL)

        // Pattern 3: Fenced code block format
        private val TOOL_CALL_BLOCK_PATTERN = Regex("""```tool_call\s*\n(.*?)\n\s*```""", RegexOption.DOT_MATCHES_ALL)

        // Pattern 4: Legacy functioncall/function_call prefix format
        private val FUNCTION_CALL_PATTERN = Regex("""(?:functioncall|function_call|tool_call)\s*:\s*(\{.*?\})""", RegexOption.DOT_MATCHES_ALL)
    }
}

/**
 * Wraps a LangChain4j ToolSpecification as a LiteRT-LM OpenApiTool.
 * Only declares the schema — execution is handled by the agent loop.
 */
private class DynamicOpenApiTool(private val spec: ToolSpecification) : OpenApiTool {

    override fun getToolDescriptionJsonString(): String {
        val json = buildMap {
            put("name", spec.name())
            put("description", spec.description() ?: "")
            spec.parameters()?.let { params ->
                put("parameters", buildMap {
                    put("type", "object")
                    val properties = mutableMapOf<String, Any>()
                    val required = mutableListOf<String>()

                    // Extract properties from JsonObjectSchema
                    params.properties()?.forEach { (name, schema) ->
                        val prop = mutableMapOf<String, Any>()
                        prop["description"] = schema.description() ?: ""
                        prop["type"] = when (schema.javaClass.simpleName) {
                            "JsonIntegerSchema" -> "integer"
                            "JsonNumberSchema" -> "number"
                            "JsonBooleanSchema" -> "boolean"
                            else -> "string"
                        }
                        properties[name] = prop
                    }
                    put("properties", properties)

                    params.required()?.let { put("required", it) }
                })
            }
        }
        return Gson().toJson(json)
    }

    override fun execute(paramsJsonString: String): String {
        // Not called with automaticToolCalling = false
        return """{"result": "ok"}"""
    }
}
