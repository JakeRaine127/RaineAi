package io.agents.pokeclaw.tool.impl

import android.net.Uri
import android.os.Bundle
import io.agents.pokeclaw.ClawApplication
import io.agents.pokeclaw.tool.BaseTool
import io.agents.pokeclaw.tool.ToolParameter
import io.agents.pokeclaw.tool.ToolResult
import org.json.JSONObject

class GuardianTool : BaseTool() {
    override fun getName() = "raine_guardian"
    override fun getDisplayName() = "Raine Guardian"
    override fun getDescriptionEN() = "Manage local Raine workers and read Android capabilities via Guardian. Use getStatus/getWorkers/getRecoveryStatistics/getCapabilities, getLogs with a worker, restartWorker/startWorker/stopWorker with discovery/audit/market, restartAllWorkers, or executeCapability with an operation ID and JSON arguments. Only make changes explicitly requested by the user. No arbitrary shell."
    override fun getDescriptionCN() = getDescriptionEN()
    override fun getParameters() = listOf(
        ToolParameter("method","string","Guardian method from description",true),
        ToolParameter("argument","string","Worker name or capability ID when required",false),
        ToolParameter("json","string","JSON object for executeCapability only",false)
    )
    override fun execute(params: Map<String,Any>): ToolResult {
        val method=requireString(params,"method")
        val allowed=setOf("getStatus","getWorkers","getRecoveryStatistics","getCapabilities","getLogs","restartWorker","startWorker","stopWorker","restartAllWorkers","executeCapability")
        if(method !in allowed) return ToolResult.error("Operation not allowed")
        val arg=optionalString(params,"argument","").ifBlank { null }
        return try {
            val raw=optionalString(params,"json","{}")
            require(raw.length<=4096)
            val args=Bundle().apply { putString("json",JSONObject(raw).toString()) }
            val r=ClawApplication.instance.contentResolver.call(Uri.parse("content://com.raine.guardian.control"),method,arg,args)
                ?: return ToolResult.error("Guardian unavailable")
            val data=r.getString("json").orEmpty()
            if(r.getBoolean("ok")) ToolResult.success(data) else ToolResult.error(data)
        } catch(e:Exception) { ToolResult.error("Guardian call failed: "+(e.message ?: e.javaClass.simpleName)) }
    }
}
