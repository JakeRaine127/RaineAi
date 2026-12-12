package io.agents.pokeclaw.agent
import org.json.JSONObject

/** Bridge acknowledgements are not evidence of mutation success. */
object ExecutionVerification {
    fun requiresProof(action:String)=action.startsWith("projects.write.")||action in setOf("music.play","music.pause","music.next","music.previous","music.shuffle","rota.open","royal.open","freetobook.open","projects.complete","projects.reopen","docs.create","docs.replace","docs.append","docs.rename","docs.delete","docs.attach","docs.detach","docs.format")
    fun status(action:String,ok:Boolean,result:String):OperationQueue.Status {
        if(requiresProof(action)){
            val verified=runCatching{JSONObject(result).optBoolean("verified",false)}.getOrDefault(false)
            return if(ok&&verified)OperationQueue.Status.COMPLETED else OperationQueue.Status.UNKNOWN
        }
        if(action=="docs.export")return if(ok)OperationQueue.Status.UNKNOWN else OperationQueue.Status.FAILED
        return if(ok)OperationQueue.Status.COMPLETED else OperationQueue.Status.FAILED
    }
}
