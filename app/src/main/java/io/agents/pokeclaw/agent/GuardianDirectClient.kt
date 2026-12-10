package io.agents.pokeclaw.agent
import android.net.Uri
import android.os.Bundle
import io.agents.pokeclaw.ClawApplication
import org.json.JSONObject

/** Invoke signed Guardian IPC off the main thread. An ambiguous mutation is never retried. */
object GuardianDirectClient {
    data class Result(val status:OperationQueue.Status,val message:String)
    private val uri=Uri.parse("content://com.raine.guardian.control")
    fun execute(req:GuardianDirectRoute.Request):Result {
        var invoked=false
        return try {
            val resolver=ClawApplication.instance.contentResolver
            if(req.method=="executeCapability"){
                val catalog=resolver.call(uri,"getCapabilities",null,null)
                if(catalog?.getBoolean("ok")!=true)return Result(OperationQueue.Status.FAILED,"Guardian capabilities unavailable")
                val entries=JSONObject(catalog.getString("json").orEmpty()).getJSONArray("capabilities")
                val available=(0 until entries.length()).any { i -> val e=entries.getJSONObject(i);e.optString("id")==req.argument&&e.optBoolean("available") }
                if(!available)return Result(OperationQueue.Status.FAILED,"Guardian capability unavailable: "+req.argument)
            }
            invoked=true
            val reply=resolver.call(uri,req.method,req.argument,Bundle().apply{putString("json","{}")})
            if(reply==null)return Result(if(req.mutation)OperationQueue.Status.UNKNOWN else OperationQueue.Status.FAILED,"Guardian returned no response")
            val raw=reply.getString("json").orEmpty()
            if(!reply.getBoolean("ok"))return Result(if(req.mutation)OperationQueue.Status.UNKNOWN else OperationQueue.Status.FAILED,raw.ifBlank{"Guardian rejected request"})
            if(reply.getInt("apiVersion")!=1)return Result(if(req.mutation)OperationQueue.Status.UNKNOWN else OperationQueue.Status.FAILED,"Unsupported Guardian API version")
            val data=JSONObject(raw)
            if(req.method=="getWorkers" && !data.optBoolean("snapshotFresh"))return Result(OperationQueue.Status.FAILED,"Guardian worker status is stale; no current worker health confirmed")
            Result(OperationQueue.Status.COMPLETED,(if(req.mutation)"Guardian acknowledged request; health not independently verified. " else "Guardian result: ")+data.toString())
        }catch(e:Exception){
            Result(if(invoked&&req.mutation)OperationQueue.Status.UNKNOWN else OperationQueue.Status.FAILED,"Guardian call failed: "+(e.message?:e.javaClass.simpleName))
        }
    }
}
