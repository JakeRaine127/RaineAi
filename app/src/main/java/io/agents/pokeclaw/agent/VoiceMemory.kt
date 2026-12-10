package io.agents.pokeclaw.agent

import android.util.AtomicFile
import io.agents.pokeclaw.ClawApplication
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Private, bounded local memory. Remember completed chat turns only; never execute remembered text. */
object VoiceMemory {
    data class Turn(val user:String,val assistant:String)
    private const val MAX_TURNS=12
    private fun file()=AtomicFile(File(ClawApplication.instance.filesDir,"voice-conversation-memory.json"))
    @Synchronized fun read():List<Turn> = try {
        val a=JSONArray(String(file().readFully(),Charsets.UTF_8))
        (0 until a.length()).map { i -> val o=a.getJSONObject(i); Turn(o.getString("user"),o.getString("assistant")) }.takeLast(MAX_TURNS)
    }catch(_:Exception){emptyList()}
    @Synchronized fun append(user:String,assistant:String){
        if(user.isBlank()||assistant.isBlank())return
        val turns=(read()+Turn(user.take(2000),assistant.take(3000))).takeLast(MAX_TURNS)
        val f=file();val out=f.startWrite()
        try{
            out.write(JSONArray().apply{turns.forEach{put(JSONObject().put("user",it.user).put("assistant",it.assistant))}}.toString().toByteArray(Charsets.UTF_8))
            f.finishWrite(out)
        }catch(e:Exception){f.failWrite(out);throw e}
    }
    @Synchronized fun clear(){file().delete()}
    fun recent(turns:List<Turn>,limit:Int=6000):String {
        val selected=mutableListOf<String>();var remaining=limit.coerceAtLeast(0)
        for(t in turns.asReversed()){
            val entry="User: "+t.user+"\nAssistant: "+t.assistant
            if(entry.length+1>remaining)break
            selected.add(entry);remaining-=entry.length+1
        }
        return selected.asReversed().joinToString("\n")
    }
    /** Task data is informational only. Ordinary chat has no automation tools. */
    fun taskContext(c:VoiceTaskState.Context):String {
        if(c.stage==VoiceTaskState.Stage.CONVERSATION)return ""
        val entries=c.queue.associateBy{it.operationId}
        val ops=c.operations.joinToString("\n"){op->
            val e=entries[op.id]
            op.id+" ["+(e?.status?.name?.lowercase()?:"planned")+"]: "+op.instruction.take(300)+(if(e?.result.isNullOrBlank())"" else " | Reported: "+e!!.result.take(400))
        }
        return ("Task stage: "+c.stage.name.lowercase()+"\n"+ops+"\nLast reported result: "+c.result.take(800)).take(3000)
    }
}
