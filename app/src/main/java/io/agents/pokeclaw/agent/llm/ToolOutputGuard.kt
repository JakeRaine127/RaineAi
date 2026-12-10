package io.agents.pokeclaw.agent.llm

import com.google.gson.JsonObject
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader

class InvalidToolOutput : IllegalArgumentException("The local model generated an invalid tool command. No command from that response was executed.")

object ToolOutputGuard {
    val markers = listOf("<|tool_call", "<tool_call", "</tool_call", "<tool_call|>", "functioncall:", "function_call:", "tool_call:", "```tool_call", "finish(", "call:")
    fun hasControl(text: String): Boolean = markers.any { text.contains(it,true) }
    fun safePartial(text: String): String {
        if(hasControl(text)) throw InvalidToolOutput()
        val tail=markers.flatMap { marker -> (1 until marker.length).map { marker.substring(0,it) } }
            .filter { text.endsWith(it,true) }.maxOfOrNull { it.length } ?: 0
        return text.dropLast(tail)
    }
    // Strict JSON, no repaired braces, duplicate keys, trailing tokens or inferred arguments.
    fun objectFrom(text: String): JsonObject {
        try {
            val reader=JsonReader(StringReader(text))
            reader.isLenient=false
            val result=readObject(reader,0)
            if(reader.peek()!=JsonToken.END_DOCUMENT) throw InvalidToolOutput()
            reader.close()
            return result
        } catch(e: Exception) { throw InvalidToolOutput() }
    }
    private fun readObject(reader: JsonReader,depth:Int): JsonObject {
        if(depth>32) throw InvalidToolOutput()
        val result=JsonObject()
        reader.beginObject()
        while(reader.hasNext()) {
            val name=reader.nextName()
            if(result.has(name)) throw InvalidToolOutput()
            result.add(name,readValue(reader,depth+1))
        }
        reader.endObject()
        return result
    }
    private fun readValue(reader: JsonReader,depth:Int): com.google.gson.JsonElement {
        if(depth>32) throw InvalidToolOutput()
        return when(reader.peek()) {
            JsonToken.BEGIN_OBJECT -> readObject(reader,depth)
            JsonToken.BEGIN_ARRAY -> com.google.gson.JsonArray().apply {
                reader.beginArray()
                while(reader.hasNext()) add(readValue(reader,depth+1))
                reader.endArray()
            }
            JsonToken.STRING -> com.google.gson.JsonPrimitive(reader.nextString())
            JsonToken.NUMBER -> com.google.gson.JsonPrimitive(reader.nextString().toBigDecimal())
            JsonToken.BOOLEAN -> com.google.gson.JsonPrimitive(reader.nextBoolean())
            JsonToken.NULL -> { reader.nextNull(); com.google.gson.JsonNull.INSTANCE }
            else -> throw InvalidToolOutput()
        }
    }
    data class Call(val name:String,val arguments:JsonObject)
    fun parseText(text:String): Call? {
        if(!hasControl(text)) return null
        // Only a complete, explicitly delimited JSON envelope is accepted.
        val block=Regex("""\s*<tool_call>\s*(.*?)\s*</tool_call>\s*""",RegexOption.DOT_MATCHES_ALL).matchEntire(text)
            ?: Regex("""\s*```tool_call\s*(.*?)\s*```\s*""",RegexOption.DOT_MATCHES_ALL).matchEntire(text)
            ?: throw InvalidToolOutput()
        val root=objectFrom(block.groupValues[1])
        val name=root.get("name")?.takeIf{it.isJsonPrimitive && it.asJsonPrimitive.isString}?.asString ?: throw InvalidToolOutput()
        val args=root.get("arguments")?.takeIf{it.isJsonObject}?.asJsonObject ?: throw InvalidToolOutput()
        if(root.keySet()!=setOf("name","arguments")) throw InvalidToolOutput()
        return Call(name,args)
    }
}
