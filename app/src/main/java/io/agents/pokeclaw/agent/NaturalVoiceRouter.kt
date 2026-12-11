package io.agents.pokeclaw.agent

import org.json.JSONObject

/** Deterministic intent expansion. Never use generated text as authorization. */
object NaturalVoiceRouter {
    data class Resolution(val command:String, val clarification:String?=null)
    private fun supported(s:String)=RaineVocabulary.docs(s)!=null || GuardianDirectRoute.resolve(s)!=null
    fun resolve(raw:String, previous:List<String> = emptyList()):Resolution {
        val original=raw.trim()
        val s=original.replace(Regex("""^(?:(?:okay|ok|yeah|right|please|go ahead and|can you|could you|would you|i want you to|i need you to|now)[\s,]+)+""",RegexOption.IGNORE_CASE),"").trim()
        if(s.startsWith("confirm delete",true))return Resolution(s)
        if(Regex("""^(?:delete|remove) (?:the )?(?:document|project|task) (.+)$""",RegexOption.IGNORE_CASE).matches(s))return Resolution(original,"No deletion performed. To authorize deletion, say confirm delete followed by the item type and exact name.")
        if(supported(s))return Resolution(s)
        val aliases=listOf(
            """(?:get|retrieve|fetch|give me|tell me|display) (?:a list of )?(?:all )?(?:my )?projects(?: (?:from|in) Raine Projects)?""" to "List my projects",
            """(?:what are|what(?:'s| is)|give me|retrieve|show me) (?:my )?(?:tasks for today|today's tasks|today’s tasks|on my schedule today)""" to "Show today's tasks",
            """(?:what(?:'s| is)|tell me|give me|show me) (?:my )?(?:phone )?battery(?: level| percentage)?""" to "Check battery level",
            """(?:are|how are) (?:my |the |all )?workers(?: running| online| doing)?""" to "Check workers",
            """(?:give me|retrieve|show me|fetch) (?:all )?(?:my )?(?:Raine Docs|documents)""" to "List my Raine Docs",
            """(?:show me|give me|retrieve|fetch) (?:all )?(?:my )?(?:trading )?portfolios""" to "List my portfolios"
        )
        for((pattern,command) in aliases)if(Regex(pattern,RegexOption.IGNORE_CASE).matches(s.trimEnd('?','.','!')))return Resolution(command)
        val create=Regex("""^(?:make|write|create) (?:me )?(?:(?:a|an) )?(?:new )?(?:unassigned )?document(?: for me)?(?: (?:that's|that is) unassigned)?(?: and)? (?:just )?(?:say|says|that says|containing|with text) (.+)$""",RegexOption.IGNORE_CASE).matchEntire(s)
        if(create!=null)return Resolution("Create an unassigned document containing "+create.groupValues[1])
        // Reference only a single target from a previously completed, verified operation.
        val pronoun=Regex("""^(read|open|rename|append|replace|restart|start|stop|complete|reopen) (?:it|that document|that task|that worker|that project)(.*)$""",RegexOption.IGNORE_CASE).matchEntire(s)
        if(pronoun!=null){
            val candidates=previous.mapNotNull { command ->
                val req=RaineVocabulary.docs(command)
                if(req!=null){
                    val title=if(req.action.startsWith("docs.")||req.action.startsWith("projects.write.")) runCatching{JSONObject(req.query).optString(if(req.action.endsWith("rename",true))"newTitle" else if(req.action.endsWith("Rename"))"value" else "title")}.getOrNull() else req.query
                    val kind=when{req.action.startsWith("docs.")||req.action in setOf("read","open")->"document";req.action.contains("Task",true)||req.action in setOf("projects.complete","projects.reopen")->"task";else->""}
                    if(kind.isNotEmpty()&&!title.isNullOrBlank()&& !req.action.endsWith("delete",true)) kind to title else null
                }else GuardianDirectRoute.resolve(command)?.argument?.takeIf{it in setOf("audit","discovery","market")}?.let{"worker" to it}
            }.distinct()
            val verb=pronoun.groupValues[1].lowercase();val suffix=pronoun.groupValues[2]
            val eligible=candidates.filter{(kind,_)->when(verb){"restart","start","stop"->kind=="worker";"complete","reopen"->kind=="task";"read","open","append","replace"->kind=="document";else->kind in setOf("document","task")}}
            if(eligible.size==1){
                val (kind,title)=eligible.single()
                val command=when(kind){"worker"->"$verb the $title worker$suffix";"document"->if(verb in setOf("read","open"))"$verb document $title in Raine Docs$suffix" else "$verb document $title$suffix";else->"$verb task $title$suffix"}
                if(supported(command))return Resolution(command)
            }
            return Resolution(original,"Which exact item do you mean? No action has been performed.")
        }
        if(Regex("""^(?:create|make|add) (?:(?:a|an|new) )*(?:document|project|task)[.!?]?$""",RegexOption.IGNORE_CASE).matches(s))return Resolution(original,"What name should I use, and for a task, which project? No action has been performed.")
        return Resolution(original)
    }
    fun unsupportedReply(text:String):String? {
        val s=text.trim()
        if(Regex("""^(?:what|why|how|when|where|who|explain|describe|tell me about|can you explain)\b""",RegexOption.IGNORE_CASE).containsMatchIn(s))return null
        if(RaineVocabulary.actionLike(s)||Regex("""^(?:please )?(?:create|make|add|delete|remove|rename|edit|set|send|restart|start|stop|export|attach|detach|format|append|replace|run|execute)\b""",RegexOption.IGNORE_CASE).containsMatchIn(s))
            return "No action has been performed. I need a supported operation and its exact target. Ask what I can do, or provide the item name and action."
        return null
    }
}
