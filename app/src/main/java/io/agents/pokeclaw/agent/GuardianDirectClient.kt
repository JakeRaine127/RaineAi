package io.agents.pokeclaw.agent
import android.net.Uri
import android.os.Bundle
import io.agents.pokeclaw.ClawApplication
import org.json.JSONObject

/** Invoke signed Guardian IPC off the main thread. An ambiguous mutation is never retried. */
object GuardianDirectClient {
    data class Result(val status:OperationQueue.Status,val message:String)
    private val uri=Uri.parse("content://com.raine.guardian.control")
    private fun liveWorkers():JSONObject? = try {
        val r=ClawApplication.instance.contentResolver.call(uri,"getLiveWorkers",null,null)
        if(r?.getBoolean("ok")==true)JSONObject(r.getString("json").orEmpty()).optJSONObject("workers") else null
    }catch(_:Exception){null}
    private fun verify(req:GuardianDirectRoute.Request,before:JSONObject,after:JSONObject):Boolean {
        val names=if(req.method=="restartAllWorkers")listOf("discovery","audit","market") else listOfNotNull(req.argument)
        return names.isNotEmpty()&&names.all{name->
            val old=before.optJSONObject(name) ?: return@all false
            val now=after.optJSONObject(name) ?: return@all false
            val state=now.optString("state")
            val fresh=now.optDouble("heartbeatAgeSeconds",Double.NaN) in 0.0..30.0
            when(req.method){
                "stopWorker" -> state=="disabled" && now.isNull("heartbeatAgeSeconds")
                "startWorker" -> state=="online"&&fresh
                "restartWorker","restartAllWorkers" -> if(old.optString("state")=="disabled")req.method=="restartAllWorkers"&&state=="disabled" else state=="online"&&fresh&&now.optInt("starts",-1)>old.optInt("starts",Int.MAX_VALUE)
                else -> false
            }
        }
    }
    private fun termux(req:GuardianDirectRoute.Request,progress:(String)->Unit,cancel:()->Boolean):Result{
        val id=java.util.UUID.randomUUID().toString()
        val resolver=ClawApplication.instance.contentResolver
        fun call(method:String,arg:String?,args:String="{}"):JSONObject{
            val reply=resolver.call(uri,method,arg,Bundle().apply{putString("json",args)})?:throw IllegalStateException("Guardian unavailable")
            check(reply.getInt("apiVersion")==1){"Unsupported Guardian API"}
            val data=JSONObject(reply.getString("json").orEmpty())
            check(reply.getBoolean("ok")){data.optString("error","Guardian rejected job")}
            return data
        }
        var dispatched=false
        return try{
            val capabilities=call("getTermuxCapabilities",null)
            if(!capabilities.optBoolean("enabled")||!capabilities.optBoolean("permission"))return Result(OperationQueue.Status.FAILED,"Enable AI diagnostic Termux jobs and grant Termux permission in Guardian")
            val runner=capabilities.optJSONObject("runner")
            if(runner==null)return Result(OperationQueue.Status.FAILED,"Upgrade the Termux Guardian supervisor to enable live jobs")
            if(req.argument.orEmpty().startsWith("script-")){
                val names=runner.optJSONArray("scripts")?:return Result(OperationQueue.Status.FAILED,"No approved scripts")
                if((0 until names.length()).none{names.optString(it)==req.argument.orEmpty().removePrefix("script-")})return Result(OperationQueue.Status.FAILED,"Script not registered in Termux")
            }
            if(cancel())return Result(OperationQueue.Status.CANCELLED,"Cancelled before dispatch")
            dispatched=true
            var row=call("startLiveTermuxJob",id,JSONObject().put("command",req.argument).toString())
            val deadline=android.os.SystemClock.elapsedRealtime()+70000L
            var cancellationSent=false
            while(row.optString("state")=="running"&&android.os.SystemClock.elapsedRealtime()<deadline){
                progress("Termux · "+req.argument+"\n"+row.optString("stdout").takeLast(2800)+"\n"+row.optString("stderr").takeLast(800))
                if(cancel()&&!cancellationSent){row=call("cancelLiveTermuxJob",id);cancellationSent=true}
                Thread.sleep(500)
                row=call("getLiveTermuxJob",id)
            }
            val status=when(row.optString("state")){
                "completed"->if(row.optInt("exitCode",-1)==0)OperationQueue.Status.COMPLETED else OperationQueue.Status.UNKNOWN
                "failed","timed_out"->OperationQueue.Status.FAILED
                "cancelled"->OperationQueue.Status.CANCELLED
                else->OperationQueue.Status.UNKNOWN
            }
            Result(status,"Termux job "+id+" · "+row.optString("state")+" · exit "+row.optString("exitCode","unknown")+"\n"+row.optString("stdout").takeLast(2600)+"\n"+row.optString("stderr").takeLast(800)+(if(row.optBoolean("truncated"))"\nOutput truncated" else ""))
        }catch(e:Exception){Result(if(dispatched)OperationQueue.Status.UNKNOWN else OperationQueue.Status.FAILED,"Termux job "+id+": "+e.message)}
    }
    fun execute(req:GuardianDirectRoute.Request,progress:(String)->Unit={},cancel:()->Boolean={false}):Result {
        if(req.method=="nativeEcosystemHealth"){
            val c=ClawApplication.instance
            val result=JSONObject().put("observedAt",System.currentTimeMillis()).put("apiVersion",1)
            fun call(method:String):JSONObject{
                val reply=c.contentResolver.call(uri,method,null,null)?:throw IllegalStateException("Guardian unavailable")
                check(reply.getBoolean("ok")&&reply.getInt("apiVersion")==1){"Guardian API unavailable or incompatible"}
                return JSONObject(reply.getString("json").orEmpty())
            }
            result.put("guardian",runCatching{JSONObject().put("ready",true).put("catalog",call("getCapabilities"))}.getOrElse{JSONObject().put("ready",false).put("reason",it.message)})
            result.put("workers",runCatching{JSONObject().put("ready",true).put("snapshot",call("getLiveWorkers"))}.getOrElse{JSONObject().put("ready",false).put("reason",it.message)})
            result.put("termux",runCatching{val t=call("getTermuxCapabilities");t.put("ready",t.optBoolean("enabled")&&t.optBoolean("permission")&&t.optJSONObject("runner")!=null)}.getOrElse{JSONObject().put("ready",false).put("reason",it.message)})
            result.put("notifications",io.agents.pokeclaw.service.RaineNotifications.capabilities(c))
            result.put("ai",JSONObject().put("ready",true).put("version",io.agents.pokeclaw.BuildConfig.VERSION_NAME))
            return Result(OperationQueue.Status.COMPLETED,"Native integration results: "+result.toString())
        }
        if(req.method=="localNotification"){
            if(cancel())return Result(OperationQueue.Status.CANCELLED,"Cancelled before notification operation")
            return try{
                val data=io.agents.pokeclaw.service.RaineNotifications.execute(ClawApplication.instance,req.argument.orEmpty(),JSONObject(req.args))
                val verified=!req.mutation||data.optBoolean("verified")
                Result(if(verified)OperationQueue.Status.COMPLETED else OperationQueue.Status.UNKNOWN,"Notification result: "+data.toString())
            }catch(e:Exception){Result(if(req.mutation)OperationQueue.Status.UNKNOWN else OperationQueue.Status.FAILED,"Notification operation failed or unverified: "+e.message)}
        }
        if(req.method=="runTermuxJob")return termux(req,progress,cancel)
        if(req.method=="waitUntilOnline"){
            val deadline=android.os.SystemClock.elapsedRealtime()+30000L
            do{
                val worker=liveWorkers()?.optJSONObject(req.argument.orEmpty())
                if(worker?.optString("state")=="online"&&worker.optDouble("heartbeatAgeSeconds",Double.NaN) in 0.0..30.0)return Result(OperationQueue.Status.COMPLETED,"Worker online; fresh heartbeat verified")
                if(worker?.optString("state")=="disabled")return Result(OperationQueue.Status.FAILED,"Worker disabled; not starting it")
                Thread.sleep(1500)
            }while(android.os.SystemClock.elapsedRealtime()<deadline)
            return Result(OperationQueue.Status.FAILED,"Worker did not become online within the 30-second observation window")
        }
        if(req.method=="restartIfOffline"){
            val worker=liveWorkers()?.optJSONObject(req.argument.orEmpty())?:return Result(OperationQueue.Status.FAILED,"Cannot verify current worker state")
            val state=worker.optString("state")
            if(state=="online"&&worker.optDouble("heartbeatAgeSeconds",Double.NaN) in 0.0..30.0)return Result(OperationQueue.Status.COMPLETED,"Worker already online; no restart needed")
            if(state!="offline")return Result(OperationQueue.Status.FAILED,"Worker state is "+state+"; offline condition not verified")
            return execute(GuardianDirectRoute.Request("restartWorker",req.argument,true))
        }
        var result=executeOnce(req)
        if(!req.mutation)for(attempt in 1..2){
            if(result.status!=OperationQueue.Status.FAILED||!ExecutionPlanning.retryable(result.message))break
            Thread.sleep(500L*attempt)
            result=executeOnce(req)
        }
        return result
    }
    private fun executeOnce(req:GuardianDirectRoute.Request):Result {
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
            val before=if(req.mutation&&req.method!="executeCapability"&&req.method!="executeWorkspaceFile")liveWorkers() ?: return Result(OperationQueue.Status.FAILED,"Cannot verify worker state before execution; Guardian live health required") else null
            invoked=true
            val reply=resolver.call(uri,req.method,req.argument,Bundle().apply{putString("json",req.args)})
            if(reply==null)return Result(if(req.mutation)OperationQueue.Status.UNKNOWN else OperationQueue.Status.FAILED,"Guardian returned no response")
            val raw=reply.getString("json").orEmpty()
            if(!reply.getBoolean("ok"))return Result(if(req.mutation)OperationQueue.Status.UNKNOWN else OperationQueue.Status.FAILED,raw.ifBlank{"Guardian rejected request"})
            if(reply.getInt("apiVersion")!=1)return Result(if(req.mutation)OperationQueue.Status.UNKNOWN else OperationQueue.Status.FAILED,"Unsupported Guardian API version")
            val data=JSONObject(raw)
            if(req.method=="getWorkers" && !data.optBoolean("snapshotFresh"))return Result(OperationQueue.Status.FAILED,"Guardian worker status is stale; no current worker health confirmed")
            if(req.method=="executeWorkspaceFile"){
                val verified=data.optBoolean("verified",false)
                return Result(if(verified)OperationQueue.Status.COMPLETED else if(req.mutation)OperationQueue.Status.UNKNOWN else OperationQueue.Status.FAILED,"Workspace result: "+data.toString())
            }
            if(req.mutation&&req.method=="executeCapability"){
                val wanted=JSONObject(req.args)
                val verified=data.optBoolean("verified",false)
                return Result(if(verified)OperationQueue.Status.COMPLETED else OperationQueue.Status.UNKNOWN,if(verified)"Verified setting: "+data.toString() else "Setting response not verified: "+data.toString())
            }
            if(req.mutation&&before!=null){
                val deadline=android.os.SystemClock.elapsedRealtime()+75000L
                do{
                    val after=liveWorkers()
                    if(after!=null&&verify(req,before,after))return Result(OperationQueue.Status.COMPLETED,"Verified worker postcondition: "+after.toString())
                    Thread.sleep(1500)
                }while(android.os.SystemClock.elapsedRealtime()<deadline)
                return Result(OperationQueue.Status.UNKNOWN,"Guardian acknowledged command but postcondition was not verified. No retry performed.")
            }
            Result(OperationQueue.Status.COMPLETED,"Guardian result: "+data.toString())
        }catch(e:Exception){
            Result(if(invoked&&req.mutation)OperationQueue.Status.UNKNOWN else OperationQueue.Status.FAILED,"Guardian call failed: "+(e.message?:e.javaClass.simpleName))
        }
    }
}
