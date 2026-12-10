package io.agents.pokeclaw.agent

object RaineVocabulary {
    const val KNOWLEDGE = "Raine is the name of the user's software ecosystem. Termux is an Android terminal running local workers. Raine Launcher is the home interface. Raine Guardian supervises workers and device capabilities. Raine Docs is the local document editor within Raine Projects. Explicit task mode can list, search, read and open Raine Docs documents through Launcher. Do not claim to have read a document unless its actual contents have been returned. Ordinary conversation has no device tools."
    fun normalize(text:String):String {
        var s=text
        val aliases=listOf(
            "raine?\\s*(?:docs|docks)" to "Raine Docs",
            "raine?\\s*launcher" to "Raine Launcher",
            "raine?\\s*guardian" to "Raine Guardian",
            "raine?\\s*projects" to "Raine Projects",
            "raine?\\s*ai" to "Raine AI",
            "termux|terbucks|termucks|ter mux|term x" to "Termux"
        )
        for((pattern,value) in aliases)s=Regex("\\b(?:$pattern)\\b",RegexOption.IGNORE_CASE).replace(s,value)
        // Turmeric is a real word; only correct it in explicit computing context.
        if(Regex("""\b(?:worker|workers|terminal|script|command|commands|shell|bash|supervisor)\b""",RegexOption.IGNORE_CASE).containsMatchIn(s))
            s=Regex("""\bturmeric\b""",RegexOption.IGNORE_CASE).replace(s,"Termux")
        return s
    }
    data class DocsRequest(val action:String,val query:String="")
    fun docs(text:String):DocsRequest? {
        val s=text.trim().trimEnd('.','?','!')
        if(Regex("""(?:list|show|check) (?:my |all |all my )?(?:documents|docs)(?: in| on| from) Raine Docs|(?:list|show|check) (?:my )?Raine Docs(?: documents)?""",RegexOption.IGNORE_CASE).matches(s))return DocsRequest("list")
        Regex("""(?:search|find)(?: in)? Raine Docs for (.+)""",RegexOption.IGNORE_CASE).matchEntire(s)?.let{return DocsRequest("search",it.groupValues[1].trim())}
        Regex("""(read|open) (?:the )?(?:document )?(.+?) (?:in|from|on) Raine Docs""",RegexOption.IGNORE_CASE).matchEntire(s)?.let{return DocsRequest(it.groupValues[1].lowercase(),it.groupValues[2].trim().trim('"'))}
        Regex("""(read|open) (?:the )?Raine Docs document (.+)""",RegexOption.IGNORE_CASE).matchEntire(s)?.let{return DocsRequest(it.groupValues[1].lowercase(),it.groupValues[2].trim().trim('"'))}
        return null
    }
}
