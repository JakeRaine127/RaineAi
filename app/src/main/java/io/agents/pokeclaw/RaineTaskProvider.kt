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
import io.agents.pokeclaw.agent.RaineVocabulary
import io.agents.pokeclaw.agent.NaturalVoiceRouter
import io.agents.pokeclaw.agent.ExecutionPlanning
import io.agents.pokeclaw.agent.ConditionalExecution
import io.agents.pokeclaw.agent.ExecutionHistory
import io.agents.pokeclaw.agent.ExecutionVerification
import io.agents.pokeclaw.agent.VoiceMemory
import io.agents.pokeclaw.agent.TaskPlanEditor
import io.agents.pokeclaw.agent.StructuredTaskPlan
import io.agents.pokeclaw.agent.OperationQueue
import io.agents.pokeclaw.agent.GuardianDirectRoute
import io.agents.pokeclaw.agent.WorkspaceRoute
import io.agents.pokeclaw.agent.AppNavigationRoute
import io.agents.pokeclaw.agent.NotificationRoute
import io.agents.pokeclaw.service.RaineNotifications
import io.agents.pokeclaw.agent.GuardianDirectClient
import io.agents.pokeclaw.agent.OperationQueue.Status
import io.agents.pokeclaw.agent.VoicePlanningCommands
import io.agents.pokeclaw.agent.VoiceTaskState.Stage
import io.agents.pokeclaw.agent.VoicePlanningCommands.Action
import io.agents.pokeclaw.agent.llm.VoiceChat
import io.agents.pokeclaw.agent.llm.ModelTaskPlanner
import java.util.concurrent.Executors
import io.agents.pokeclaw.service.RaineExecutionService

class RaineTaskProvider : ContentProvider() {
    companion object {
        private val lock = Any()
        private var taskId = ""
        private var state = "idle"
        private var detail = ""
        private var restored = false
        private var mode = VoiceIntentRouter.Mode.CHAT
        private var activeExecutionId = ""
        private var guardianInFlight = false
        private var docsRequest:JSONObject?=null
        private var docsCompletion:((Boolean,String)->Unit)?=null
        private val guardianExecutor = Executors.newSingleThreadExecutor()
        private val readExecutor = Executors.newFixedThreadPool(4)
        private val chatExecutor = Executors.newSingleThreadExecutor()
        private val terminal = setOf("completed", "failed", "cancelled")
        fun executionStatus(id:String):Pair<String,String>? = synchronized(lock){if(taskId==id&&mode==VoiceIntentRouter.Mode.AUTOMATION)state to detail else null}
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
                    taskId=saved.optString("parentId").ifBlank{saved.optString("id")}
                    mode=if(saved.optString("mode")=="CHAT") VoiceIntentRouter.Mode.CHAT else VoiceIntentRouter.Mode.AUTOMATION
                    state=saved.optString("state","idle")
                    detail=saved.optString("detail")
                    if((state !in terminal && state!="idle" && mode==VoiceIntentRouter.Mode.AUTOMATION) || VoiceTaskState.get().stage==Stage.RECOVERY_REQUIRED) {
                        state="recovery_required"
                        detail="Previous task saved, but live engine was lost. Review recovery record; no automatic replay."
                        TaskJournal.update(saved.optString("id")) { it.put("state",state).put("detail",detail) }
                    }
                }
            }
            if(VoiceTaskState.get().stage==Stage.RECOVERY_REQUIRED && state!="recovery_required"){taskId=VoiceTaskState.get().taskId;mode=VoiceIntentRouter.Mode.AUTOMATION;state="recovery_required";detail="Saved execution requires review; no automatic replay."}
            fun persist() { TaskJournal.update(activeExecutionId.ifBlank{taskId}) { it.put("state",state).put("detail",detail) }; if(mode==VoiceIntentRouter.Mode.AUTOMATION) VoiceTaskState.execution(taskId,state,detail) }
            if(method=="clearConversationMemory") {
                if(state in setOf("queued","running","pausing","paused","cancelling"))return failure("Wait for the active request to finish")
                if(!VoiceChat.clearMemory())return failure("Conversation is busy")
                return Bundle().apply{putBoolean("ok",true)}
            }
            if(method=="getContext") return snapshot().apply { putStringArrayList("instructions",ArrayList(VoiceTaskState.get().instructions)); putString("docsRequest",docsRequest?.toString()); putString("queue",org.json.JSONArray().apply { VoiceTaskState.get().queue.forEach { e -> put(JSONObject().put("operationId",e.operationId).put("status",e.status.name.lowercase()).put("result",e.result)) } }.toString()); putString("operations",org.json.JSONArray().apply { VoiceTaskState.get().operations.forEach { op -> put(JSONObject().put("id",op.id).put("instruction",op.instruction).put("sourceIndex",op.sourceIndex).put("dependsOn",org.json.JSONArray(op.dependsOn))) } }.toString()) }
            if(method=="completeDocsOperation"){
                if(arg!=docsRequest?.optString("id")||docsCompletion==null)return failure("Document request expired")
                val result=extras?.getString("result").orEmpty()
                if(result.length>20000)return failure("Document response too large")
                val callback=docsCompletion
                docsCompletion=null;docsRequest=null
                callback?.invoke(extras?.getBoolean("success")==true,result)
                return snapshot()
            }
            if(method=="getRecoveryRecord") {
                if(arg!=taskId || taskId.isBlank()) return failure("Task unavailable")
                return snapshot().apply { putString("recovery",TaskJournal.read()?.toString());putString("queueSummary",OperationQueue.summary(VoiceTaskState.get().queue)) }
            }
            if (method == "getTask") {
                if (arg != taskId || taskId.isBlank()) return failure("Task unavailable")
                if(state=="pausing" && !guardianInFlight && appViewModel.taskOrchestrator.externalTaskPaused(activeExecutionId.ifBlank{taskId})) { state="paused"; detail="Task suspended; context retained"; persist() }
                return snapshot()
            }
            if (method in setOf("interruptTask","resumeTask","cancelTask")) {
                if (arg != taskId || taskId.isBlank()) return failure("Task unavailable")
                if (state in terminal) return snapshot()
                if(state=="recovery_required") {
                    if(method=="cancelTask") { val saved=VoiceTaskState.get(); VoiceTaskState.save(saved.copy(stage=Stage.CANCELLED,queue=OperationQueue.stop(saved.queue),planningActive=false)); state="cancelled"; detail="Saved task discarded; uncertain operations retained in record"; persist(); return snapshot() }
                    return failure("Live engine lost. Review saved task before starting a replacement; automatic replay disabled.")
                }
                if(mode==VoiceIntentRouter.Mode.CHAT) {
                    return failure("A conversational reply is generating; no phone actions are running. Wait for it to finish.")
                }
                val id = activeExecutionId.ifBlank{taskId}
                if(docsRequest!=null){
                    when(method){
                        "interruptTask" -> {state="pausing";detail="Pausing after document request";persist();return snapshot()}
                        "resumeTask" -> {if(state!="pausing")return failure("Task is not paused");state="running";persist();return snapshot()}
                        "cancelTask" -> {state="cancelling";detail="Cancelling after document request";persist();return snapshot()}
                    }
                }
                if(guardianInFlight){
                    when(method){
                        "interruptTask" -> {state="pausing";detail="Pausing after Guardian returns";persist();return snapshot()}
                        "resumeTask" -> {if(state!="pausing")return failure("Task is not paused");state="running";detail="Guardian request in progress";persist();return snapshot()}
                        "cancelTask" -> {state="cancelling";detail="Stopping queue after current Guardian request returns";persist();return snapshot()}
                    }
                }
                if(activeExecutionId.isBlank() && state in setOf("running","queued","paused","pausing")){
                    when(method){
                        "interruptTask" -> {state="paused";detail="Queue paused between operations";persist();return snapshot()}
                        "resumeTask" -> {if(state!="paused")return failure("Task is not paused");state="running";detail="Resuming queue";persist();return snapshot()}
                        "cancelTask" -> {val ctx=VoiceTaskState.get();VoiceTaskState.save(ctx.copy(queue=OperationQueue.stop(ctx.queue)));state="cancelled";detail="Remaining operations cancelled";persist();return snapshot()}
                    }
                }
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
            val rawInput = extras?.getString("text")?.trim().orEmpty()
            val input = RaineVocabulary.normalize(rawInput)
            if (input.isEmpty() || input.length > 4000) return failure("Invalid task")
            if (!KVUtils.hasLlmConfig() || KVUtils.getLlmProvider() != "LOCAL") return failure("Configure the on-device model in Raine AI first")
            val resumeSaved=state=="recovery_required" && input.trim().trimEnd('.','!','?').equals("resume verified task",true)
            if(resumeSaved&&!OperationQueue.canResume(VoiceTaskState.get().queue))return failure("Cannot resume: unfinished execution includes uncertain or failed operations. Review the record first.")
            if(state=="recovery_required"&&!resumeSaved){
                when(input.trim().trimEnd('.','!','?').lowercase(java.util.Locale.ROOT)){
                    "task status","show task plan","review recovery" -> return snapshot().apply { putString("message","Recovery required. No actions replayed.\n"+OperationQueue.summary(VoiceTaskState.get().queue)+"\nSay resume verified task to continue only if all dispatched operations are verified, or discard task to abandon the remaining work.") }
                    "discard task","cancel task" -> {val saved=VoiceTaskState.get();VoiceTaskState.save(saved.copy(stage=Stage.CANCELLED,queue=OperationQueue.stop(saved.queue),planningActive=false));state="cancelled";detail="Saved task discarded. Uncertain outcomes retained.";persist();return snapshot()}
                    else -> return failure("Review recovery or discard task before continuing")
                }
            }
            if (state in setOf("queued","running","pausing","paused","cancelling") || appViewModel.taskOrchestrator.externalEngineBusy()) return failure("Another AI task is running")
            val context=VoiceTaskState.get()
            val originalDecision=VoicePlanningCommands.decide(input,context.planningActive)
            val previous=if(context.stage==Stage.COMPLETED)context.operations.filter{op->context.queue.any{it.operationId==op.id&&it.status==Status.COMPLETED}}.map{it.instruction}else emptyList()
            val resolved=if(originalDecision.action==Action.CHAT&&(WorkspaceRoute.resolve(rawInput)!=null||AppNavigationRoute.resolve(rawInput)!=null||NotificationRoute.resolve(rawInput)!=null))NaturalVoiceRouter.Resolution(rawInput)else if(originalDecision.action==Action.CHAT)NaturalVoiceRouter.resolve(input,previous)else NaturalVoiceRouter.Resolution(input)
            val command=resolved.command
            val parallel=if(originalDecision.action==Action.CHAT && resolved.clarification==null)ExecutionPlanning.parallelReads(command)else null
            val automaticPlan=if(originalDecision.action==Action.CHAT && resolved.clarification==null)if(WorkspaceRoute.resolve(command)!=null||AppNavigationRoute.resolve(command)!=null||NotificationRoute.resolve(command)!=null)listOf(command)else parallel?:ExecutionPlanning.directPlan(command)else null
            val immediate=automaticPlan!=null
            val decision=if(resumeSaved||immediate)VoicePlanningCommands.Decision(Action.BEGIN,command) else originalDecision
            fun acknowledge(message:String):Bundle {
                taskId="raine_voice_"+UUID.randomUUID().toString()
                mode=VoiceIntentRouter.Mode.CHAT
                state="completed";detail=message
                // Planning acknowledgements must not overwrite execution recovery records.
                return snapshot()
            }
            if(input.trim().trimEnd('.','!','?').equals("task history",true))return acknowledge(ExecutionHistory.summary())
            resolved.clarification?.let{return acknowledge(it)}
            if(input.trim().trimEnd('.','!','?').equals("clear conversation memory",true)) {
                if(!VoiceChat.clearMemory())return failure("Conversation is busy")
                return acknowledge("Conversation memory cleared. Saved task context is unchanged.")
            }
            val semanticRequest=Regex("""^(?:plan|make a plan for|generate a task plan for)\s*:\s*(.+)$""",RegexOption.IGNORE_CASE).matchEntire(rawInput)?.groupValues?.get(1)
            if(semanticRequest!=null&&!resumeSaved){
                val draftId="raine_plan_"+UUID.randomUUID().toString()
                taskId=draftId;mode=VoiceIntentRouter.Mode.CHAT;state="queued";detail="Generating a proposed plan; no actions will run"
                Handler(Looper.getMainLooper()).post {
                    appViewModel.onBeforeTask?.invoke()
                    val config=appViewModel.getAgentConfig()
                    chatExecutor.submit{
                        val generated=runCatching{ModelTaskPlanner.generate(config,semanticRequest)}
                        synchronized(lock){
                            if(taskId==draftId){
                                generated.fold(onSuccess={commands->
                                    val plan=StructuredTaskPlan.build(commands)
                                    VoiceTaskState.save(VoiceTaskState.Context(Stage.PLANNING,commands,planningActive=true,operations=plan.operations))
                                    state="completed";detail="Proposed plan; no actions performed. Review every step before saying begin task.\n"+plan.describe()
                                },onFailure={state="failed";detail="Could not produce a supported plan. No action performed: "+it.message})
                            }
                        }
                    }
                }
                return snapshot()
            }
            var text=decision.text
            val id=if(resumeSaved)context.taskId else "raine_voice_"+UUID.randomUUID().toString()
            when(decision.action){
                Action.START_PLAN -> {
                    if(context.stage==Stage.RECOVERY_REQUIRED)return failure("Review or discard the saved task before creating another.")
                    val existing=if(context.stage==Stage.PLANNING)context.instructions else emptyList()
                    val instructions=existing+listOfNotNull(text.takeIf{it.isNotBlank()})
                    if(instructions.size>20 || instructions.sumOf{it.length}>16000)return failure("Task plan is full.")
                    val ops=if(instructions.isEmpty()) emptyList() else try { StructuredTaskPlan.build(instructions).operations } catch(e:IllegalArgumentException){ return failure(e.message ?: "Invalid plan") }
                    VoiceTaskState.save(VoiceTaskState.Context(Stage.PLANNING,instructions,planningActive=true,operations=ops,undoInstructions=if(context.stage==Stage.PLANNING)context.instructions else null))
                    return acknowledge(if(text.isBlank())"Task planning ready. Tell me what to do, then say begin task." else "Instruction added. Add more or say begin task.")
                }
                Action.APPEND -> {
                    val instructions=context.instructions+text
                    if(instructions.size>20 || instructions.sumOf{it.length}>16000)return failure("Task plan is full.")
                    val ops=try { StructuredTaskPlan.build(instructions).operations } catch(e:IllegalArgumentException){ return failure(e.message ?: "Invalid plan") }
                    VoiceTaskState.save(context.copy(stage=Stage.PLANNING,instructions=instructions,planningActive=true,operations=ops))
                    return acknowledge("Instruction added. Say begin task when ready.")
                }
                Action.EDIT, Action.UNDO -> {
                    if(context.stage!=Stage.PLANNING)return acknowledge("No editable draft. Say perform this task to create a plan.")
                    if(!context.planningActive)return acknowledge("Say return to task before editing the saved plan.")
                    val instructions=try {
                        if(decision.action==Action.UNDO) context.undoInstructions ?: return acknowledge("No change to undo.")
                        else TaskPlanEditor.apply(if(context.operations.isNotEmpty())context.operations else if(context.instructions.isNotEmpty())StructuredTaskPlan.build(context.instructions).operations else emptyList(),requireNotNull(decision.edit))
                    } catch(e:IllegalArgumentException){return acknowledge(e.message ?: "Invalid edit")}
                    val ops=if(instructions.isEmpty())emptyList() else try{StructuredTaskPlan.build(instructions).operations}catch(e:IllegalArgumentException){return acknowledge(e.message ?: "Invalid plan")}
                    VoiceTaskState.save(context.copy(instructions=instructions,operations=ops,queue=emptyList(),undoInstructions=if(decision.action==Action.UNDO)null else context.instructions))
                    return acknowledge(if(ops.isEmpty())"Plan is empty. Add instructions before beginning." else "Plan updated.\n"+StructuredTaskPlan.Plan(ops).describe()+"\nSay begin task when ready.")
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
                    if(!resumeSaved && !immediate && (context.stage!=Stage.PLANNING || context.instructions.isEmpty()))return acknowledge("No task instructions saved. Say perform this task first.")
                    val plan=try { if(resumeSaved)StructuredTaskPlan.Plan(context.operations)else if(parallel!=null)ExecutionPlanning.parallelPlan(parallel)else StructuredTaskPlan.build(if(immediate)requireNotNull(automaticPlan) else context.instructions) } catch(e:IllegalArgumentException){ return failure(e.message ?: "Invalid plan") }
                    text=plan.executionPrompt()
                    mode=VoiceIntentRouter.Mode.AUTOMATION
                    VoiceTaskState.save(context.copy(instructions=if(immediate)requireNotNull(automaticPlan) else context.instructions,stage=Stage.EXECUTING,taskId=id,planningActive=false,result="",operations=plan.operations,queue=if(resumeSaved)context.queue else OperationQueue.initialize(plan.operations)))
                }
                Action.CHAT -> { NaturalVoiceRouter.unsupportedReply(input)?.let{return acknowledge(it)}; mode=VoiceIntentRouter.Mode.CHAT }
            }
            taskId=id
            state="queued"; detail="Waiting for local model"
            TaskJournal.write(JSONObject().put("id",id).put("prompt",text).put("mode",mode.name).put("state",state).put("detail",detail).put("createdAt",System.currentTimeMillis()))
            if(mode==VoiceIntentRouter.Mode.AUTOMATION&&!RaineExecutionService.start(c,id)){
                state="failed";detail="Android blocked foreground execution. Open Raine AI or Launcher and retry. No action dispatched."
                VoiceTaskState.execution(id,state,detail);persist()
                return snapshot()
            }
            Handler(Looper.getMainLooper()).post {
                fun update(next: String, message: String) = synchronized(lock) {
                    if (taskId == id && state !in terminal) {
                        if(state=="cancelling") { if(next in terminal || next=="recovery_required") { state=if(next=="recovery_required")next else "cancelled"; detail=message.take(8000) } }
                        else if(state !in setOf("pausing","paused") || next in terminal || next=="recovery_required") { state=next; detail=message.take(8000) }
                        TaskJournal.update(activeExecutionId.ifBlank{id}) { it.put("state",state).put("detail",detail) }
                        if(mode==VoiceIntentRouter.Mode.AUTOMATION) { VoiceTaskState.execution(id,state,detail); if(state in terminal||state=="recovery_required"){runCatching{ExecutionHistory.record(id,state,VoiceTaskState.get())};RaineNotifications.taskFinished(c,id,state);RaineExecutionService.stop(c)} }
                    }
                }
                try {
                    if (synchronized(lock) { taskId!=id || state in terminal || (mode==VoiceIntentRouter.Mode.CHAT && state!="queued") }) return@post
                    if (appViewModel.taskOrchestrator.externalEngineBusy()) { update("failed","Another AI task is running"); return@post }
                    if (KVUtils.getLlmProvider() != "LOCAL") { update("failed","Local model required"); return@post }
                    if(mode==VoiceIntentRouter.Mode.CHAT) {
                        // Release the native chat UI's idle conversation before using shared engine.
                        appViewModel.onBeforeTask?.invoke()
                        update("running","")
                        val config=appViewModel.getAgentConfig()
                        chatExecutor.submit {
                            try {
                                val finalReply=VoiceChat.answer(config,text,VoiceMemory.taskContext(context)) { partial ->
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
                    // Each operation owns its native execution ID. The parent ID remains stable for Launcher polling.
                    val handler=Handler(Looper.getMainLooper())
                    val deadline=longArrayOf(0L)
                    lateinit var dispatch:Runnable
                    dispatch=Runnable {
                        synchronized(lock) {
                            if(taskId!=id||state in terminal||state=="recovery_required")return@Runnable
                            if(state=="paused"||state=="pausing"){handler.postDelayed(dispatch,250);return@Runnable}
                            if(state=="cancelling"){update("cancelled","Task cancelled");return@Runnable}
                            if(appViewModel.taskOrchestrator.externalEngineBusy()){
                                if(deadline[0]==0L)deadline[0]=android.os.SystemClock.elapsedRealtime()+15000
                                if(android.os.SystemClock.elapsedRealtime()>deadline[0]){update("failed","Previous operation has not released the engine");return@Runnable}
                                handler.postDelayed(dispatch,100);return@Runnable
                            }
                            deadline[0]=0
                            val ctx=VoiceTaskState.get()
                            val ready=ctx.operations.filter{op->op.dependsOn.isEmpty()&&ctx.queue.any{it.operationId==op.id&&it.status==Status.PENDING}}
                            if(ready.size in 2..4 && ready.all{GuardianDirectRoute.resolve(it.instruction)?.mutation==false}){
                                val requests=ready.map{it.id to requireNotNull(GuardianDirectRoute.resolve(it.instruction))}
                                guardianInFlight=true;activeExecutionId=id
                                VoiceTaskState.save(ctx.copy(queue=OperationQueue.startReadBatch(ctx.queue,ready.map{it.id},id)))
                                update("running","Reading "+ready.size+" independent device results in parallel")
                                guardianExecutor.submit {
                                    val jobs=requests.map{(opId,req)->opId to readExecutor.submit<GuardianDirectClient.Result>{GuardianDirectClient.execute(req)}}
                                    val results=jobs.associate{(opId,future)->val result=runCatching{future.get(45,java.util.concurrent.TimeUnit.SECONDS)}.getOrElse{future.cancel(true);GuardianDirectClient.Result(Status.FAILED,"Read unavailable: "+it.message)};opId to ((if(result.status==Status.COMPLETED)Status.COMPLETED else Status.FAILED) to result.message)}
                                    handler.post{ synchronized(lock){
                                        if(taskId!=id||activeExecutionId!=id)return@synchronized
                                        val latest=VoiceTaskState.get()
                                        val queue=OperationQueue.finishReadBatch(latest.queue,results)
                                        VoiceTaskState.save(latest.copy(queue=queue))
                                        guardianInFlight=false;activeExecutionId=""
                                        update(if(state=="cancelling")"cancelled" else if(queue.all{it.status==Status.COMPLETED})"completed" else "failed",OperationQueue.summary(queue))
                                    }}
                                }
                                return@Runnable
                            }
                            val op=OperationQueue.next(ctx.operations,ctx.queue)
                            if(op==null){
                                val all=ctx.queue.isNotEmpty()&&ctx.queue.all{it.status==Status.COMPLETED}
                                update(if(all)"completed" else "failed",OperationQueue.summary(ctx.queue))
                                return@Runnable
                            }
                            val executionId=id+"_"+op.id
                            activeExecutionId=executionId
                            VoiceTaskState.save(ctx.copy(queue=OperationQueue.start(ctx.queue,op.id,executionId)))
                            // Journal the actual child execution ID so in-flight device actions are tracked.
                            TaskJournal.write(JSONObject().put("id",executionId).put("parentId",id).put("prompt",op.instruction).put("mode","AUTOMATION").put("state","running").put("createdAt",System.currentTimeMillis()))
                            update("running","Running "+op.id+": "+op.instruction)
                            val appBranch=ConditionalExecution.parseApp(op.instruction)
                            val docs=RaineVocabulary.docs(appBranch?.read?:op.instruction)
                            if(docs!=null){
                                var attempt=0
                                fun requestId()=executionId+"_r"+attempt
                                docsRequest=JSONObject().put("id",requestId()).put("action",docs.action).put("query",docs.query)
                                update("running","App integration: "+docs.action)
                                lateinit var completion:(Boolean,String)->Unit
                                fun armTimeout(){val request=requestId();handler.postDelayed({synchronized(lock){if(docsRequest?.optString("id")==request){val callback=docsCompletion;docsRequest=null;docsCompletion=null;callback?.invoke(false,"App integration did not respond. Open Launcher and sign into Raine Projects.")}}},45000)}
                                completion={ok,result->
                                    handler.post {
                                        synchronized(lock){
                                            if(taskId!=id||activeExecutionId!=executionId)return@synchronized
                                            val cancelling=state=="cancelling"
                                            val pausing=state=="pausing"
                                            val latest=VoiceTaskState.get()
                                            if(!ok&&!cancelling&&!pausing&&attempt<2&&ExecutionPlanning.readOnly(docs.action)&&ExecutionPlanning.retryable(result)){
                                                attempt++
                                                docsRequest=JSONObject().put("id",requestId()).put("action",docs.action).put("query",docs.query)
                                                docsCompletion=completion
                                                update("running","Retrying read-only integration ("+attempt+"/2)")
                                                armTimeout()
                                                return@synchronized
                                            }
                                            if(appBranch!=null&&ok&&!cancelling){
                                                val data=runCatching{JSONObject(result)}.getOrNull()
                                                val condition=data?.let{ConditionalExecution.evaluate(it,appBranch)}
                                                val selected=if(condition==true)appBranch.yes else if(condition==false)appBranch.no else ""
                                                if(condition!=null&&selected.isNotBlank()){
                                                    guardianInFlight=true
                                                    update("running","Condition "+condition+"; executing "+selected)
                                                    guardianExecutor.submit{
                                                        val outcome=GuardianDirectClient.execute(requireNotNull(GuardianDirectRoute.resolve(selected)),{message->handler.post{synchronized(lock){if(taskId==id&&activeExecutionId==executionId&&state=="running")detail=message.take(4000)}}},{synchronized(lock){taskId!=id||state=="cancelling"}})
                                                        handler.post{synchronized(lock){
                                                            if(taskId!=id||activeExecutionId!=executionId)return@synchronized
                                                            val fresh=VoiceTaskState.get()
                                                            var next=OperationQueue.finish(fresh.queue,op.id,outcome.status,"Condition "+condition+": "+outcome.message)
                                                            if(state=="cancelling")next=OperationQueue.stop(next)
                                                            VoiceTaskState.save(fresh.copy(queue=next))
                                                            TaskJournal.update(executionId){it.put("state",outcome.status.name.lowercase()).put("detail",outcome.message.take(4000))}
                                                            guardianInFlight=false;activeExecutionId=""
                                                            if(outcome.status==Status.UNKNOWN)update("recovery_required",OperationQueue.summary(next))
                                                            else if(state=="cancelling"||outcome.status==Status.CANCELLED)update("cancelled",OperationQueue.summary(next))
                                                            else if(outcome.status!=Status.COMPLETED)update("failed",OperationQueue.summary(next))
                                                            else if(next.all{it.status==Status.COMPLETED})update("completed",OperationQueue.summary(next))
                                                            else {if(state=="pausing"){state="paused";persist()};handler.postDelayed(dispatch,100)}
                                                        }}
                                                    }
                                                    return@synchronized
                                                }
                                            }
                                            val status=if(appBranch!=null&&ok&&ConditionalExecution.evaluate(runCatching{JSONObject(result)}.getOrDefault(JSONObject()),appBranch)==null)Status.FAILED else ExecutionVerification.status(docs.action,ok,result)
                                            var queue=OperationQueue.finish(latest.queue,op.id,status,result)
                                            if(cancelling)queue=OperationQueue.stop(queue)
                                            VoiceTaskState.save(latest.copy(queue=queue))
                                            TaskJournal.update(executionId){it.put("state",status.name.lowercase()).put("detail",result.take(4000))}
                                            activeExecutionId=""
                                            if(status==Status.UNKNOWN)update("recovery_required",OperationQueue.summary(queue))
                                            else if(cancelling)update("cancelled",OperationQueue.summary(queue))
                                            else if(status!=Status.COMPLETED)update("failed",OperationQueue.summary(queue))
                                            else if(queue.all{it.status==Status.COMPLETED})update("completed",OperationQueue.summary(queue))
                                            else {if(pausing){state="paused";detail="Queue paused after document operation";persist()};handler.postDelayed(dispatch,100)}
                                        }
                                    }
                                }
                                docsCompletion=completion
                                armTimeout()
                                return@Runnable
                            }
                            val branch=ConditionalExecution.parse(op.instruction)
                            val direct=GuardianDirectRoute.resolve(op.instruction)
                            if(direct!=null||branch!=null){
                                guardianInFlight=true
                                update("running",if(branch!=null)"Evaluating verified condition" else "Guardian: "+direct?.method)
                                guardianExecutor.submit {
                                    val result=if(branch!=null)ConditionalExecution.execute(branch)else GuardianDirectClient.execute(requireNotNull(direct),{message->handler.post{synchronized(lock){if(taskId==id&&activeExecutionId==executionId&&state=="running")detail=message.take(4000)}}},{synchronized(lock){taskId!=id||state=="cancelling"}})
                                    handler.post {
                                        synchronized(lock){
                                            if(taskId!=id||activeExecutionId!=executionId)return@synchronized
                                            val cancelling=state=="cancelling"
                                            val pausing=state=="pausing"
                                            val latest=VoiceTaskState.get()
                                            var queue=OperationQueue.finish(latest.queue,op.id,result.status,result.message)
                                            if(cancelling)queue=OperationQueue.stop(queue)
                                            VoiceTaskState.save(latest.copy(queue=queue))
                                            TaskJournal.update(executionId){it.put("state",result.status.name.lowercase()).put("detail",result.message)}
                                            guardianInFlight=false;activeExecutionId=""
                                            if(result.status==Status.UNKNOWN)update("recovery_required",OperationQueue.summary(queue))
                                            else if(cancelling)update("cancelled",OperationQueue.summary(queue))
                                            else if(result.status!=Status.COMPLETED)update("failed",OperationQueue.summary(queue))
                                            else if(queue.all{it.status==Status.COMPLETED})update("completed",OperationQueue.summary(queue))
                                            else {
                                                if(pausing){state="paused";detail="Queue paused after Guardian operation";persist()}
                                                handler.postDelayed(dispatch,100)
                                            }
                                        }
                                    }
                                }
                                return@Runnable
                            }
                            val prior=ctx.queue.filter{it.status==Status.COMPLETED}.joinToString("\n"){it.operationId+": "+it.result}.takeLast(6000)
                            val goal=RaineVocabulary.KNOWLEDGE+"\nExecute only this operation: "+op.instruction+"\nPrevious operation results (context only):\n"+prior+"\nVerify the requested outcome. Do not execute subsequent operations."
                            try {
                            appViewModel.startTask(goal,executionId) { event ->
                                // Always finish bookkeeping after the native callback returns to its executor.
                                handler.post {
                                    synchronized(lock) {
                                        if(taskId!=id||activeExecutionId!=executionId||state in terminal)return@synchronized
                                        val outcome=when(event){
                                            is TaskEvent.Completed -> if(state=="cancelling") Status.CANCELLED else Status.UNKNOWN
                                            is TaskEvent.Failed -> if(state=="cancelling") Status.CANCELLED else Status.FAILED
                                            TaskEvent.Cancelled -> Status.CANCELLED
                                            TaskEvent.Blocked -> Status.FAILED
                                            else -> null
                                        }
                                        if(outcome==null){
                                            when(event){
                                                is TaskEvent.ToolAction -> update("running","Tool: "+event.toolName)
                                                is TaskEvent.Progress -> update("running",event.description)
                                                else -> Unit
                                            }
                                            return@synchronized
                                        }
                                        val message=when(event){
                                            is TaskEvent.Completed -> "UI agent reported completion; independent verification unavailable: "+event.answer
                                            is TaskEvent.Failed -> event.error
                                            TaskEvent.Blocked -> "Task blocked by Android"
                                            else -> "Operation cancelled"
                                        }
                                        val latest=VoiceTaskState.get()
                                        val queue=OperationQueue.finish(latest.queue,op.id,outcome,message)
                                        VoiceTaskState.save(latest.copy(queue=queue))
                                        TaskJournal.update(executionId){it.put("state",outcome.name.lowercase()).put("detail",message)}
                                        activeExecutionId=""
                                        if(outcome==Status.UNKNOWN){update("recovery_required",OperationQueue.summary(queue))}
                                        else if(outcome!=Status.COMPLETED){update(if(outcome==Status.CANCELLED)"cancelled" else "failed",OperationQueue.summary(queue))}
                                        else if(queue.all{it.status==Status.COMPLETED})update("completed",OperationQueue.summary(queue))
                                        else {if(state=="pausing"){state="paused";detail="Queue paused between operations";persist()};handler.postDelayed(dispatch,100)}
                                    }
                                }
                            }
                            }catch(e:Exception){
                                val latest=VoiceTaskState.get()
                                val queue=OperationQueue.finish(latest.queue,op.id,Status.UNKNOWN,e.message?:"Dispatch outcome unknown")
                                VoiceTaskState.save(latest.copy(queue=queue))
                                activeExecutionId=""
                                update("recovery_required",OperationQueue.summary(queue))
                            }
                        }
                    }
                    handler.post(dispatch)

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
