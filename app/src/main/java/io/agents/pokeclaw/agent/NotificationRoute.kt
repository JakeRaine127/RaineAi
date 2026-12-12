package io.agents.pokeclaw.agent
import org.json.JSONObject

object NotificationRoute {
    fun resolve(input:String):GuardianDirectRoute.Request?{
        val text=input.trim().replace(Regex("^please ",RegexOption.IGNORE_CASE),"")
        fun match(pattern:String)=Regex(pattern,RegexOption.IGNORE_CASE).matchEntire(text)
        fun req(op:String,args:JSONObject=JSONObject())=GuardianDirectRoute.Request("localNotification",op,op in setOf("create","dismiss"),args.toString())
        if(text.trimEnd('.','?').lowercase() in setOf("check notification capabilities","check notification access"))return req("capabilities")
        match("""(?:list|show|summari[sz]e|summari[sz]e my|check my|check) (?:my )?(?:active )?notifications(?: from "([^"]{1,120})")?[.?]?""")?.let{return req("summary",JSONObject().put("app",it.groupValues[1]))}
        match("""confirm dismiss notifications from "([^"]{1,120})"[.]?""")?.let{return req("dismiss",JSONObject().put("app",it.groupValues[1]).put("confirm",true))}
        match("""(?:create|post|send me) (?:a )?notification(?: titled| called)? "([^"]{1,100})" (?:with|saying) ([\s\S]{1,500})""")?.let{return req("create",JSONObject().put("title",it.groupValues[1]).put("message",it.groupValues[2].removeSurrounding("\"")))}
        return null
    }
}
