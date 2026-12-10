package io.agents.pokeclaw.agent

/** Canonical local ecosystem catalog. Describes features separately from callable integrations. */
object RaineVocabulary {
    data class App(val name:String,val aliases:String,val purpose:String,val direct:String)
    val apps=listOf(
        App("Raine AI","ai|a\\s*i|assistant","On-device Gemma chat, task planning, operation queue and contextual memory","Explicit task orchestration"),
        App("Raine Launcher","launcher|launch her","Android home, app drawer, shortcuts, project and hotel views, voice overlay, edge panels, music, notifications, day/night modes","Hosts Docs bridge; other panels are UI features"),
        App("Raine Guardian","guardian|guard ian","Native device monitoring and worker supervision, recovery, logs, battery, RAM, storage, network, display and audio capabilities","Worker status/start/stop/restart/logs and supported device reads"),
        App("Raine Docs","docs|docks|documents","Local IndexedDB document editor in Raine Projects; create, edit, attach to projects, export HTML, delete with confirmation","List, title search, read and open only"),
        App("Raine Projects","projects|project","Project and task management, deadlines, completion, schedules and deployment links","No dedicated data bridge yet"),
        App("Raine Rota","rota|rotor|rotas","Royal Hotel shift PDF history, current week, hours and projected take-home payroll","No dedicated data bridge yet"),
        App("Raine Trading","trading|market","Market worker, historical calibration, strategy portfolios, open and closed simulated positions, P/L and diagnostics; paper trading only","Worker lifecycle via Guardian; no portfolio data bridge yet"),
        App("Raine Outreach","outreach|out reach|cold reach","Company discovery and CSV imports, qualification, website audits, email audit, cold email review, replies and do-not-contact management","Worker lifecycle via Guardian; no email or prospect data bridge yet"),
        App("Raine Industry","industry|industries","Web development business site, services, projects and contact enquiries","No dedicated data bridge yet"),
        App("Raine Workers","workers|worker","Discovery finds companies; Audit analyses websites and discovers/validates emails; Market collects market data and runs simulated strategies in Termux","Guardian worker lifecycle and logs"),
        App("Raine Today","today|today tasks","Today's scheduled project tasks, completion and adding tasks","No dedicated data bridge yet"),
        App("Raine Music","music","Launcher music playback controls","No dedicated data bridge yet"),
        App("Raine Vercel","vercel","Deployment status widget","No dedicated data bridge yet"),
        App("Royal CMS","", "Hotel admin tools for housekeeping, cash-up, bottle-up, checklists, parking, reviews and newsletters","No dedicated data bridge yet"),
        App("Freetobook","","Hotel reservations and room management interface","No dedicated data bridge yet")
    )
    val KNOWLEDGE = "Raine is the user's software ecosystem. Termux is the Android terminal running Discovery, Audit and Market workers. Termux is not turmeric. Ordinary chat has no device tools. Explicit task mode can use registered direct integrations; other features require UI access or a future integration. Never claim data was retrieved or an action completed without evidence.\n"+apps.joinToString("\n"){it.name+": "+it.purpose+". Direct: "+it.direct+"."}
    private val technical=Regex("""\b(?:worker|workers|terminal|script|command|commands|shell|bash|supervisor|guardian|restart|termux|launch|open|run|install)\b""",RegexOption.IGNORE_CASE)
    private fun distance(a:String,b:String):Int {
        var previous=IntArray(b.length+1){it}
        for(i in a.indices){
            val row=IntArray(b.length+1);row[0]=i+1
            for(j in b.indices)row[j+1]=minOf(row[j]+1,previous[j+1]+1,previous[j]+if(a[i]==b[j])0 else 1)
            previous=row
        }
        return previous[b.length]
    }
    fun normalize(text:String):String {
        var s=text
        for(app in apps.filter{it.aliases.isNotEmpty()}){
            s=Regex("\\b(?:raine|rain|reign)\\s*(?:${app.aliases})\\b",RegexOption.IGNORE_CASE).replace(s,app.name)
        }
        s=Regex("""\b(?:termux|terbucks|termucks|ter mux|term x|t e r m u x|trmx|termx|termex|termax)\b""",RegexOption.IGNORE_CASE).replace(s,"Termux")
        val contextual=technical.containsMatchIn(s)
        s=Regex("""\b[a-zA-Z]{4,12}\b""").replace(s){m->
            val token=m.value.lowercase(java.util.Locale.ROOT)
            val skeleton=token.replace(Regex("[aeiou]"),"")
            val exactSkeleton=skeleton=="trmx" || skeleton=="trmks"
            val near=contextual&&token.startsWith("ter")&&distance(token,"termux")<=2
            if(exactSkeleton||near||(contextual&&token=="turmeric"))"Termux" else m.value
        }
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
