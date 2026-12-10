package io.agents.pokeclaw

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import io.agents.pokeclaw.utils.KVUtils
import java.util.UUID
import io.agents.pokeclaw.agent.TaskJournal
import org.json.JSONObject
import io.agents.pokeclaw.agent.VoiceIntentRouter
import io.agents.pokeclaw.agent.VoiceTaskState
import io.agents.pokeclaw.agent.StructuredTaskPlan
import io.agents.pokeclaw.agent.VoicePlanningCommands
import io.agents.pokeclaw.agent.VoiceTaskState.Stage
import io.agents.pokeclaw.agent.VoicePlanningCommands.Action
import io.agents.pokeclaw.agent.llm.VoiceChat
import java.util.concurrent.Executors

class RaineTaskProvider : ContentProvider() {
    companion object {
        private val lock = Any()
        private var taskId = ""
        private var state = "idle"
        private var detail = ""
        private var restored = false
        private var mode = VoiceIntentRouter.Mode.CHAT
        private val chatExecutor = Executors.newSingleThreadExecutor()
        private val terminal = setOf("completed", "failed", "cancelled")
    }
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val c = requireNotNull(context)
        c.enforceCallingOrSelfPermission("io.agents.pokeclaw.permission.RAINE_TASK", "Raine AI signature permission required")
        if (c.packageManager.checkSignatures(Binder.getCallingUid(), android.os.Process.myUid()) != PackageManager.SIGNATURE_MATCH)
            throw SecurityException("Raine AI signing certificate mismatch")
        fun failure(message: String) = Bundle().apply { putBoolean("ok",false); putString("error",message) }
        fun snapshot() = Bundle().apply { putBoolean("ok",true); putString("taskId",taskId); putString("state",state); putString("message",detail); putString("mode",mode.name.lowercase()); putString("taskStage",VoiceTaskState.get().stage.name.lowercase()); putBoolean("planningActive",VoiceTaskState.get().planningActive) }
        synchronized(lock) {
            if(!restored) {
                restored=true
                TaskJournal.read()?.let { saved ->
                    taskId=saved.optString("id")
                    mode=if(saved.optString("mode")=="CHAT") VoiceIntentRouter.Mode.CHAT else VoiceIntentRouter.Mode.AUTOMATION
                    state=saved.optString("state","idle")
                    detail=saved.optString("detail")
                    if(state !in terminal && state!="idle") {
                        state="recovery_required"
                        detail="Previous task saved, but live engine was lost. Review recovery record; no automatic replay."
                        TaskJournal.update(taskId) { it.put("state",state).put("detail",detail) }
                    }
                }
            }
            fun persist() { TaskJournal.update(taskId) { it.put("state",state).put("detail",detail) }; if(mode==VoiceIntentRouter.Mode.AUTOMATION) VoiceTaskState.execution(taskId,state,detail) }
            if(method=="getContext") return snapshot().apply { putStringArrayList("instructions",ArrayList(VoiceTaskState.get().instructions)); putString("operations",org.json.JSONArray().apply { VoiceTaskState.get().operations.forEach { op -> put(JSONObject().put("id",op.id).put("instruction",op.instruction).put("sourceIndex",op.sourceIndex).put("dependsOn",org.json.JSONArray(op.dependsOn))) } }.toString()) }
            if(method=="getRecoveryRecord") {
                if(arg!=taskId || taskId.isBlank()) return failure("Task unavailable")
                return snapshot().apply { putString("recovery",TaskJournal.read()?.toString()) }
            }
            if (method == "getTask") {
                if (arg != taskId || taskId.isBlank()) return failure("Task unavailable")
                if(state=="pausing" && appViewModel.taskOrchestrator.externalTaskPaused(taskId)) { state="paused"; detail="Task suspended; context retained"; persist() }
                return snapshot()
            }
            if (method in setOf("interruptTask","resumeTask","cancelTask")) {
                if (arg != taskId || taskId.isBlank()) return failure("Task unavailable")
                if (state in terminal) return snapshot()
                if(state=="recovery_required") {
                    if(method=="cancelTask") { state="cancelled"; detail="Saved task discarded"; persist(); return snapshot() }
                    return failure("Live engine lost. Review saved task before starting a replacement; automatic replay disabled.")
                }
                if(mode==VoiceIntentRouter.Mode.CHAT) {
                    return failure("A conversational reply is generating; no phone actions are running. Wait for it to finish.")
                }
                val id = taskId
                when(method) {
                    "interruptTask" -> {
                        if (state == "paused" || state == "pausing") return snapshot()
                        if (state != "running") return failure("Task not ready to pause")
                        if (!appViewModel.taskOrchestrator.interruptExternalTask(id)) return failure("Task cannot be paused at this stage")
                        state="pausing"; detail="Waiting for a safe stopping point"
                    }
                    "resumeTask" -> {
                        if (state !in setOf("paused","pausing")) return failure("Task is not paused")
                        if (!appViewModel.taskOrchestrator.resumeExternalTask(id)) return failure("Task cannot be resumed")
                        state="running"; detail="Resuming existing task"
                    }
                    "cancelTask" -> {
                        if (!appViewModel.taskOrchestrator.cancelExternalTask(id)) return failure("Task cannot be cancelled")
                        state="cancelling"; detail="Cancelling task"
                    }
                }
                persist()
                return snapshot()
            }
            if (method != "submitTask") return failure("Unknown operation")
            val input = extras?.getString("text")?.trim().orEmpty()
            if (input.isEmpty() || input.length > 4000) return failure("Invalid task")
            if (!KVUtils.hasLlmConfig() || KVUtils.getLlmProvider() != "LOCAL") return failure("Configure the on-device model in Raine AI first")
            if (state in setOf("queued","running","pausing","paused","cancelling","recovery_required") || appViewModel.taskOrchestrator.externalEngineBusy()) return failure("Another AI task is running")
            val context=VoiceTaskState.get()
            val decision=VoicePlanningCommands.decide(input,context.planningActive)
            fun acknowledge(message:String):Bundle {
                taskId="raine_voice_"+UUID.randomUUID().toString()
                mode=VoiceIntentRouter.Mode.CHAT
                state="completed";detail=message
                // Planning acknowledgements must not overwrite execution recovery records.
                return snapshot()
            }
            var text=decision.text
            val id="raine_voice_"+UUID.randomUUID().toString()
            when(decision.action){
                Action.START_PLAN -> {
                    if(context.stage==Stage.RECOVERY_REQUIRED)return failure("Review or discard the saved task before creating another.")
                    val existing=if(context.stage==Stage.PLANNING)context.instructions else emptyList()
                    val instructions=existing+listOfNotNull(text.takeIf{it.isNotBlank()})
                    if(instructions.size>20 || instructions.sumOf{it.length}>16000)return failure("Task plan is full.")
                    val ops=if(instructions.isEmpty()) emptyList() else try { StructuredTaskPlan.build(instructions).operations } catch(e:IllegalArgumentException){ return failure(e.message ?: "Invalid plan") }
                    VoiceTaskState.save(VoiceTaskState.Context(Stage.PLANNING,instructions,planningActive=true,operations=ops))
                    return acknowledge(if(text.isBlank())"Task planning ready. Tell me what to do, then say begin task." else "Instruction added. Add more or say begin task.")
                }
                Action.APPEND -> {
                    val instructions=context.instructions+text
                    if(instructions.size>20 || instructions.sumOf{it.length}>16000)return failure("Task plan is full.")
                    val ops=try { StructuredTaskPlan.build(instructions).operations } catch(e:IllegalArgumentException){ return failure(e.message ?: "Invalid plan") }
                    VoiceTaskState.save(context.copy(stage=Stage.PLANNING,instructions=instructions,planningActive=true,operations=ops))
                    return acknowledge("Instruction added. Say begin task when ready.")
                }
                Action.LEAVE -> {
                    VoiceTaskState.save(context.copy(planningActive=false))
                    return acknowledge("Conversation mode. Your task plan is retained.")
                }
                Action.RETURN -> {
                    if(context.stage!=Stage.PLANNING)return acknowledge("There is no saved plan to continue.")
                    VoiceTaskState.save(context.copy(planningActive=true))
                    return acknowledge("Task planning resumed. Add instructions or say begin task.")
                }
                Action.CANCEL -> {
                    VoiceTaskState.save(VoiceTaskState.Context(Stage.CANCELLED))
                    return acknowledge("Task plan cancelled.")
                }
                Action.STATUS -> return acknowledge("Task state: "+context.stage.name.lowercase().replace('_',' ')+
                    if(context.instructions.isEmpty()) "." else "\n"+(if(context.operations.isNotEmpty()) StructuredTaskPlan.Plan(context.operations).describe() else StructuredTaskPlan.build(context.instructions).describe()))
                Action.BEGIN -> {
                    if(context.stage!=Stage.PLANNING || context.instructions.isEmpty())return acknowledge("No task instructions saved. Say perform this task first.")
                    val plan=try { StructuredTaskPlan.build(context.instructions) } catch(e:IllegalArgumentException){ return failure(e.message ?: "Invalid plan") }
                    text=plan.executionPrompt()
                    mode=VoiceIntentRouter.Mode.AUTOMATION
                    VoiceTaskState.save(context.copy(stage=Stage.EXECUTING,taskId=id,planningActive=false,result="",operations=plan.operations))
                }
                Action.CHAT -> mode=VoiceIntentRouter.Mode.CHAT
            }
            taskId=id
            state="queued"; detail="Waiting for local model"
            TaskJournal.write(JSONObject().put("id",id).put("prompt",text).put("mode",mode.name).put("state",state).put("detail",detail).put("createdAt",System.currentTimeMillis()))
            Handler(Looper.getMainLooper()).post {
                fun update(next: String, message: String) = synchronized(lock) {
                    if (taskId == id && state !in terminal) {
                        if(state=="cancelling") { if(next in terminal) { state="cancelled"; detail="Task cancelled" } }
                        else if(state !in setOf("pausing","paused") || next in terminal) { state=next; detail=message.take(8000) }
                        TaskJournal.update(id) { it.put("state",state).put("detail",detail) }
                        if(mode==VoiceIntentRouter.Mode.AUTOMATION) VoiceTaskState.execution(id,state,detail)
                    }
                }
                try {
                    if (synchronized(lock) { taskId!=id || state!="queued" }) return@post
                    if (appViewModel.taskOrchestrator.externalEngineBusy()) { update("failed","Another AI task is running"); return@post }
                    if (KVUtils.getLlmProvider() != "LOCAL") { update("failed","Local model required"); return@post }
                    if(mode==VoiceIntentRouter.Mode.CHAT) {
                        // Release the native chat UI's idle conversation before using shared engine.
                        appViewModel.onBeforeTask?.invoke()
                        update("running","")
                        val config=appViewModel.getAgentConfig()
                        chatExecutor.submit {
                            try {
                                val finalReply=VoiceChat.answer(config,text) { partial ->
                                    // Do not write to the recovery journal for every token.
                                    synchronized(lock) {
                                        if(taskId==id && state=="running") detail=partial
                                    }
                                }
                                update("completed",finalReply)
                            }
                            catch(e:Exception) { update("failed",e.message ?: "Unable to generate reply") }
                        }
                        return@post
                    }
                    update("running","Running local task")
                    appViewModel.startTask(text,id) { event ->
                        when(event) {
                            is TaskEvent.Completed -> update("completed",event.answer)
                            is TaskEvent.Failed -> update("failed",event.error)
                            TaskEvent.Cancelled -> update("cancelled","Task cancelled")
                            TaskEvent.Blocked -> update("failed","Task blocked by Android")
                            is TaskEvent.ToolAction -> update("running","Tool: "+event.toolName)
                            is TaskEvent.Progress -> update("running",event.description)
                            else -> Unit
                        }
                    }
                } catch(e:Exception) { update("failed",e.message ?: "Unable to start AI") }
            }
            return snapshot()
        }
    }
    override fun query(uri:Uri,projection:Array<out String>?,selection:String?,selectionArgs:Array<out String>?,sortOrder:String?):Cursor? = throw UnsupportedOperationException()
    override fun getType(uri:Uri):String?=null
    override fun insert(uri:Uri,values:ContentValues?):Uri?=throw UnsupportedOperationException()
    override fun update(uri:Uri,values:ContentValues?,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
    override fun delete(uri:Uri,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
}
