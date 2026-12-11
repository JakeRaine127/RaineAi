package io.agents.pokeclaw.agent

import android.util.AtomicFile
import io.agents.pokeclaw.ClawApplication
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Bounded local execution audit. Never replay history. */
object ExecutionHistory {
    private fun file()=AtomicFile(File(ClawApplication.instance.filesDir,"voice-task-history.json"))
    @Synchronized fun read():JSONArray=try{JSONArray(String(file().readFully(),Charsets.UTF_8))}catch(_:Exception){JSONArray()}
    @Synchronized fun record(id:String,state:String,context:VoiceTaskState.Context){
        val old=read();val rows=(0 until old.length()).mapNotNull{old.optJSONObject(it)}.filter{it.optString("id")!=id}.takeLast(49)
        val item=JSONObject().put("id",id).put("state",state).put("time",System.currentTimeMillis()).put("operations",JSONArray().apply{context.operations.forEach{op->put(JSONObject().put("instruction",op.instruction.take(500)).put("status",context.queue.find{it.operationId==op.id}?.status?.name?: "UNKNOWN").put("result",context.queue.find{it.operationId==op.id}?.result?.take(1000).orEmpty()))}})
        val f=file();val out=f.startWrite()
        try{out.write(JSONArray().apply{rows.forEach{put(it)};put(item)}.toString().toByteArray(Charsets.UTF_8));f.finishWrite(out)}catch(e:Exception){f.failWrite(out);throw e}
    }
    fun summary():String{
        val rows=read()
        if(rows.length()==0)return "No recorded executions."
        return (0 until rows.length()).reversed().take(10).joinToString("\n"){i->val row=rows.getJSONObject(i);val ops=row.optJSONArray("operations")?:JSONArray();row.optString("state")+" — "+(0 until ops.length()).joinToString("; "){j->ops.getJSONObject(j).optString("instruction")}}.take(7000)
    }
}
