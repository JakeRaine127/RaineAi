package io.agents.pokeclaw.agent

import android.util.AtomicFile
import io.agents.pokeclaw.ClawApplication
import org.json.JSONObject
import org.json.JSONArray
import java.io.File

/** Separate durable planning context; no saved command is automatically replayed. */
object VoiceTaskState {
    enum class Stage { CONVERSATION, PLANNING, EXECUTING, SUSPENDED, AWAITING_INPUT, COMPLETED, FAILED, CANCELLED, RECOVERY_REQUIRED }
    data class Context(val stage: Stage = Stage.CONVERSATION, val instructions: List<String> = emptyList(),
        val taskId: String = "", val result: String = "", val planningActive: Boolean = false,
        val operations: List<StructuredTaskPlan.Operation> = emptyList(), val queue: List<OperationQueue.Entry> = emptyList(), val undoInstructions: List<String>? = null)
    private fun file() = AtomicFile(File(ClawApplication.instance.filesDir,"voice-context.json"))
    private var current: Context? = null
    @Synchronized fun get(): Context {
        current?.let { return it }
        val saved = try { JSONObject(String(file().readFully(),Charsets.UTF_8)) } catch (_: Exception) { JSONObject() }
        val old = runCatching { Stage.valueOf(saved.optString("stage")) }.getOrDefault(Stage.CONVERSATION)
        val stage = if(old in setOf(Stage.EXECUTING,Stage.SUSPENDED,Stage.AWAITING_INPUT)) Stage.RECOVERY_REQUIRED else old
        val arr = saved.optJSONArray("instructions") ?: JSONArray()
        val instructions=(0 until arr.length()).map { arr.getString(it) }
        val ops=saved.optJSONArray("operations") ?: JSONArray()
        val operations=runCatching {
            (0 until ops.length()).map { i ->
                val op=ops.getJSONObject(i)
                val deps=op.optJSONArray("dependsOn") ?: JSONArray()
                StructuredTaskPlan.Operation(op.getString("id"),op.getString("instruction"),op.getInt("sourceIndex"),(0 until deps.length()).map{deps.getString(it)})
            }.also { if(it.isNotEmpty()) StructuredTaskPlan.validate(StructuredTaskPlan.Plan(it),instructions.size) }
        }.getOrDefault(emptyList())
        val q=saved.optJSONArray("queue") ?: JSONArray()
        val entries=runCatching { (0 until q.length()).map { i -> val e=q.getJSONObject(i); OperationQueue.Entry(e.getString("operationId"),OperationQueue.Status.valueOf(e.getString("status")),e.optString("result"),e.optString("executionId")) } }.getOrDefault(emptyList())
        val undo=saved.optJSONArray("undoInstructions")?.let { a -> (0 until a.length()).map { a.getString(it) } }
        val restored = Context(stage,instructions,saved.optString("taskId"),saved.optString("result"),false,operations,OperationQueue.recover(entries),undo)
        save(restored)
        return restored
    }
    @Synchronized fun save(value: Context) {
        val f=file()
        val out=f.startWrite()
        try {
            out.write(JSONObject().put("stage",value.stage.name).put("instructions",JSONArray(value.instructions))
                .put("operations",JSONArray().apply { value.operations.forEach { op -> put(JSONObject().put("id",op.id).put("instruction",op.instruction).put("sourceIndex",op.sourceIndex).put("dependsOn",JSONArray(op.dependsOn))) } })
                .put("queue",JSONArray().apply { value.queue.forEach { e -> put(JSONObject().put("operationId",e.operationId).put("status",e.status.name).put("result",e.result).put("executionId",e.executionId)) } })
                .put("undoInstructions",value.undoInstructions?.let{JSONArray(it)} ?: JSONObject.NULL)
                .put("taskId",value.taskId).put("result",value.result).put("planningActive",value.planningActive)
                .toString().toByteArray(Charsets.UTF_8))
            f.finishWrite(out)
            current=value
        } catch(e:Exception){f.failWrite(out);throw e}
    }
    @Synchronized fun execution(id:String, status:String, detail:String) {
        val c=get()
        if(c.taskId!=id)return
        val stage=when(status){
            "queued","running","pausing","cancelling" -> Stage.EXECUTING
            "paused" -> Stage.SUSPENDED
            "completed" -> Stage.COMPLETED
            "failed" -> Stage.FAILED
            "cancelled" -> Stage.CANCELLED
            "recovery_required" -> Stage.RECOVERY_REQUIRED
            else -> return
        }
        if(c.stage!=stage || stage in setOf(Stage.COMPLETED,Stage.FAILED,Stage.CANCELLED))
            save(c.copy(stage=stage,result=detail.take(8000),planningActive=false))
    }
}
