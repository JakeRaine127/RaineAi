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

class RaineTaskProvider : ContentProvider() {
    companion object {
        private val lock = Any()
        private var taskId = ""
        private var state = "idle"
        private var detail = ""
        private val terminal = setOf("completed", "failed", "cancelled")
    }
    override fun onCreate() = true
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val c = requireNotNull(context)
        c.enforceCallingOrSelfPermission("io.agents.pokeclaw.permission.RAINE_TASK", "Raine AI signature permission required")
        if (c.packageManager.checkSignatures(Binder.getCallingUid(), android.os.Process.myUid()) != PackageManager.SIGNATURE_MATCH)
            throw SecurityException("Raine AI signing certificate mismatch")
        fun failure(message: String) = Bundle().apply { putBoolean("ok",false); putString("error",message) }
        fun snapshot() = Bundle().apply { putBoolean("ok",true); putString("taskId",taskId); putString("state",state); putString("message",detail) }
        synchronized(lock) {
            if (method == "getTask") {
                if (arg != taskId || taskId.isBlank()) return failure("Task unavailable")
                return snapshot()
            }
            if (method == "interruptTask") {
                if (arg != taskId || taskId.isBlank()) return failure("Task unavailable")
                if (state in terminal) return snapshot()
                val id = taskId
                if (state == "queued") { state="cancelled"; detail="Superseded by voice"; return snapshot() }
                state="interrupting"; detail="Stopping at the next safe boundary"
                Handler(Looper.getMainLooper()).post {
                    synchronized(lock) {
                        if(taskId==id && state=="interrupting") appViewModel.taskOrchestrator.interruptExternalTask(id)
                    }
                }
                return snapshot()
            }
            if (method != "submitTask") return failure("Unknown operation")
            val text = extras?.getString("text")?.trim().orEmpty()
            if (text.isEmpty() || text.length > 4000) return failure("Invalid task")
            if (!KVUtils.hasLlmConfig() || KVUtils.getLlmProvider() != "LOCAL") return failure("Configure the on-device model in Raine AI first")
            if (state in setOf("queued","running","interrupting") || appViewModel.taskOrchestrator.externalEngineBusy()) return failure("Another AI task is running")
            val id = "raine_voice_" + UUID.randomUUID().toString()
            taskId=id; state="queued"; detail="Waiting for local model"
            Handler(Looper.getMainLooper()).post {
                fun update(next: String, message: String) = synchronized(lock) {
                    if (taskId == id && state !in terminal) {
                        if(state=="interrupting") { if(next in terminal) { state="cancelled"; detail="Superseded by voice" } }
                        else { state=next; detail=message.take(8000) }
                    }
                }
                try {
                    if (synchronized(lock) { taskId!=id || state!="queued" }) return@post
                    if (appViewModel.taskOrchestrator.externalEngineBusy()) { update("failed","Another AI task is running"); return@post }
                    if (KVUtils.getLlmProvider() != "LOCAL") { update("failed","Local model required"); return@post }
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
