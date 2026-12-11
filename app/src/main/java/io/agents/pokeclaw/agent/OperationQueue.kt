package io.agents.pokeclaw.agent

/** Pure dependency scheduler; completion means reported completion, not independent verification. */
object OperationQueue {
    enum class Status { PENDING, RUNNING, COMPLETED, FAILED, CANCELLED, BLOCKED, UNKNOWN }
    data class Entry(val operationId:String,val status:Status=Status.PENDING,val result:String="",val executionId:String="")
    fun initialize(ops:List<StructuredTaskPlan.Operation>)=ops.map{Entry(it.id)}
    fun next(ops:List<StructuredTaskPlan.Operation>,entries:List<Entry>):StructuredTaskPlan.Operation? {
        if(entries.any{it.status==Status.RUNNING || it.status==Status.UNKNOWN})return null
        val byId=entries.associateBy{it.operationId}
        return ops.firstOrNull{op->byId[op.id]?.status==Status.PENDING && op.dependsOn.all{byId[it]?.status==Status.COMPLETED}}
    }
    fun start(entries:List<Entry>,id:String,executionId:String):List<Entry>{
        require(entries.none{it.status==Status.RUNNING||it.status==Status.UNKNOWN})
        require(entries.any{it.operationId==id&&it.status==Status.PENDING})
        return entries.map{if(it.operationId==id)it.copy(status=Status.RUNNING,executionId=executionId)else it}
    }
    fun finish(entries:List<Entry>,id:String,status:Status,result:String):List<Entry>{
        require(status in setOf(Status.COMPLETED,Status.FAILED,Status.CANCELLED,Status.UNKNOWN))
        require(entries.any{it.operationId==id&&it.status==Status.RUNNING})
        return entries.map{e->when{
            e.operationId==id->e.copy(status=status,result=result.take(4000))
            e.status==Status.PENDING&&status!=Status.COMPLETED->e.copy(status=Status.BLOCKED,result="Execution stopped before this operation")
            else->e
        }}
    }
    fun startReadBatch(entries:List<Entry>,ids:List<String>,parent:String):List<Entry>{
        require(ids.size in 2..4 && ids.distinct().size==ids.size && entries.all{it.status==Status.PENDING||it.status==Status.COMPLETED})
        require(ids.all{id->entries.any{it.operationId==id&&it.status==Status.PENDING}})
        return entries.map{if(it.operationId in ids)it.copy(status=Status.RUNNING,executionId=parent+"_"+it.operationId)else it}
    }
    fun finishReadBatch(entries:List<Entry>,results:Map<String,Pair<Status,String>>):List<Entry>{
        require(entries.filter{it.status==Status.RUNNING}.map{it.operationId}.toSet()==results.keys)
        require(results.values.all{it.first==Status.COMPLETED||it.first==Status.FAILED})
        return entries.map{e->results[e.operationId]?.let{e.copy(status=it.first,result=it.second.take(4000))}?:e}
    }
    fun stop(entries:List<Entry>):List<Entry> = entries.map{if(it.status==Status.PENDING)it.copy(status=Status.CANCELLED)else it}
    fun recover(entries:List<Entry>):List<Entry> = entries.map{if(it.status==Status.RUNNING)it.copy(status=Status.UNKNOWN,result="Execution interrupted; outcome not verified")else it}
    /** Only explicitly reviewed, never-dispatched entries may resume. */
    fun canResume(entries:List<Entry>):Boolean=entries.isNotEmpty()&&entries.any{it.status==Status.PENDING}&&entries.all{it.status==Status.PENDING||it.status==Status.COMPLETED}
    fun summary(entries:List<Entry>):String=entries.joinToString("\n"){e->e.operationId+": "+e.status.name.lowercase()+(if(e.result.isBlank())"" else " — "+e.result)}.take(8000)
}
