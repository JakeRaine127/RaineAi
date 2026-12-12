package io.agents.pokeclaw.agent

import org.json.JSONObject

/** Exact workspace grammar. Paths and file contents retain original case and punctuation. */
object WorkspaceRoute {
    fun resolve(input:String):GuardianDirectRoute.Request?{
        val text=input.trim().removePrefix("Please ").removePrefix("please ")
        fun match(pattern:String)=Regex(pattern,RegexOption.IGNORE_CASE).matchEntire(text)
        fun request(op:String,path:String="",destination:String?=null,content:String?=null,query:String?=null,confirm:Boolean=false):GuardianDirectRoute.Request{
            val args=JSONObject().put("operation",op).put("path",path)
            destination?.let{args.put("destination",it)}
            content?.let{args.put("content",it)}
            query?.let{args.put("query",it)}
            if(confirm)args.put("confirm",true)
            return GuardianDirectRoute.Request("executeWorkspaceFile",op,op !in setOf("list","search","read"),args.toString())
        }
        match("""list workspace files(?: in "([^"]+)")?""")?.let{return request("list",it.groupValues[1])}
        match("""search workspace files for "([^"]+)"(?: in "([^"]+)")?""")?.let{return request("search",it.groupValues[2],query=it.groupValues[1])}
        match("""read workspace file "([^"]+)"""")?.let{return request("read",it.groupValues[1])}
        match("""create workspace folder "([^"]+)"""")?.let{return request("mkdir",it.groupValues[1])}
        match("""(create|replace|append to) workspace file "([^"]+)" (?:containing|with) ([\s\S]+)""")?.let{return request(when(it.groupValues[1].lowercase()){ "append to"->"append";else->it.groupValues[1].lowercase()},it.groupValues[2],content=it.groupValues[3].removeSurrounding("\""))}
        match("""(copy|move|rename) workspace file "([^"]+)" to "([^"]+)"""")?.let{return request(it.groupValues[1].lowercase(),it.groupValues[2],destination=it.groupValues[3])}
        match("""confirm delete workspace file "([^"]+)"""")?.let{return request("delete",it.groupValues[1],confirm=true)}
        return null
    }
}
