package io.agents.pokeclaw.agent

/** Canonical local ecosystem catalog. Describes features separately from callable integrations. */
object RaineVocabulary {
    data class App(val name:String,val aliases:String,val purpose:String,val direct:String)
    val apps=listOf(
        App("Raine AI","ai|a\\s*i|assistant","On-device Gemma chat, task planning, operation queue and contextual memory","Explicit task orchestration"),
        App("Raine Launcher","launcher|launch her","Android home, app drawer, shortcuts, project and hotel views, voice overlay, edge panels, music, notifications, day/night modes","Hosts Docs bridge; other panels are UI features"),
        App("Raine Guardian","guardian|guard ian","Native device monitoring and worker supervision, recovery, logs, battery, RAM, storage, network, display and audio capabilities","Worker status/start/stop/restart/logs and supported device reads"),
        App("Raine Docs","docs|docks|dox|dogs|documents","Local IndexedDB document editor in Raine Projects; create, edit, attach to projects, export HTML, delete with confirmation","List, search, read, open, create, replace, append, rename, attach, detach, format and export; delete with explicit confirmation"),
        App("Raine Projects","projects|project","Project and task management, deadlines, completion, schedules and deployment links","List, search, create, rename, notes, deadlines, priorities, complete/reopen tasks; delete empty projects or leaf tasks with explicit confirmation"),
        App("Raine Rota","rota|rotor|rotas","Royal Hotel shift PDF history, current week, hours and projected take-home payroll","Read latest rota attachments, cached upcoming shifts and recorded payments; open Rota"),
        App("Raine Trading","trading|market","Market worker, historical calibration, strategy portfolios, open and closed simulated positions, P/L and diagnostics; paper trading only","Worker lifecycle via Guardian; market scan status, signals, portfolio balances and positions via Launcher"),
        App("Raine Outreach","outreach|out reach|cold reach","Company discovery and CSV imports, qualification, website audits, email audit, cold email review, replies and do-not-contact management","Worker lifecycle via Guardian; import/audit counts, prospects, title search and reply metadata via Launcher"),
        App("Raine Industry","industry|industries","Web development business site, services, projects and contact enquiries","No dedicated data bridge yet"),
        App("Raine Workers","workers|worker","Discovery finds companies; Audit analyses websites and discovers/validates emails; Market collects market data and runs simulated strategies in Termux","Guardian worker lifecycle, logs and opt-in Termux diagnostic commands: uptime, disk, process list, memory and installed runtime versions"),
        App("Raine Today","today|today tasks","Today's scheduled project tasks, completion and adding tasks","No dedicated data bridge yet"),
        App("Raine Music","music","Launcher music playback controls","Read playback state; play, pause, next, previous and toggle shuffle through Launcher"),
        App("Raine Vercel","vercel","Deployment status widget","Read deployment status through Launcher"),
        App("Royal CMS","", "Hotel admin tools for housekeeping, cash-up, bottle-up, checklists, parking, reviews and newsletters","Open admin interface and inspect Launcher frame connection; no authenticated CMS data access"),
        App("Freetobook","","Hotel reservations and room management interface","Open booking interface; no reservation data access")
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
        s=Regex("""\b(?:termux|terbucks|turmox|termucks|ter mux|term x|t e r m u x|trmx|termx|termex|termax)\b""",RegexOption.IGNORE_CASE).replace(s,"Termux")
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
    fun actionLike(text:String):Boolean = Regex("""\b(?:create|make|delete|edit|list|retrieve|fetch|show|check|open|restart|start|stop|send|complete|reopen|analyse|analyze|read|search|find)\b""",RegexOption.IGNORE_CASE).containsMatchIn(text) && Regex("""\b(?:Raine|Termux|document|documents|projects|tasks|worker|workers|portfolio|portfolios|battery|storage)\b""",RegexOption.IGNORE_CASE).containsMatchIn(text)
    data class DocsRequest(val action:String,val query:String="")
    fun docs(text:String):DocsRequest? {
        when(text.trim().trimEnd('.','?','!').lowercase()){
            "list ecosystem capabilities","list raine integrations","check launcher capabilities"->return DocsRequest("ecosystem.catalog")
            "check ecosystem health","check raine integrations","check launcher health"->return DocsRequest("ecosystem.health")
        }
        val s=normalize(text).trim().replace(Regex("""^(?:(?:okay|ok|yeah|right|please|go ahead and|can you|could you|would you)\s+)+""",RegexOption.IGNORE_CASE),"").trimEnd('.','?','!')
        fun write(action:String,vararg fields:Pair<String,Any>):DocsRequest = DocsRequest(action,org.json.JSONObject().apply{fields.forEach{(k,v)->put(k,v)}}.toString())
        fun match(pattern:String)=Regex(pattern,RegexOption.IGNORE_CASE).matchEntire(s)
        match("""create (?:(?:a|an) )?(?:new )?(?:unassigned )?document (?:called|named) (.+?) (?:containing|with content) (.+)""")?.let{return write("docs.create","title" to it.groupValues[1].trim('"'),"content" to it.groupValues[2].trim('"'))}
        match("""create (?:(?:a|an) )?(?:new )?(?:unassigned )?document (?:containing|that says|with text) (.+)""")?.let{val body=it.groupValues[1].trim('"');return write("docs.create","title" to body.take(100),"content" to body)}
        match("""create (?:(?:a|an) )?(?:new )?(?:unassigned )?document (?:called|named) (.+)""")?.let{return write("docs.create","title" to it.groupValues[1].trim('"'),"content" to "")}
        match("""(replace|append) (?:content (?:of|to) )?document (.+?) with (.+)""")?.let{return write(if(it.groupValues[1].equals("append",true))"docs.append" else "docs.replace","title" to it.groupValues[2].trim('"'),"content" to it.groupValues[3].trim('"'))}
        match("""rename document (.+?) to (.+)""")?.let{return write("docs.rename","title" to it.groupValues[1].trim('"'),"newTitle" to it.groupValues[2].trim('"'))}
        match("""(attach|detach) document (.+?) (?:to|from) project (.+)""")?.let{return write("docs."+it.groupValues[1].lowercase(),"title" to it.groupValues[2].trim('"'),"project" to it.groupValues[3].trim('"'))}
        match("""format document (.+?) as (bold|italic|underline|heading)""")?.let{return write("docs.format","title" to it.groupValues[1].trim('"'),"format" to it.groupValues[2].lowercase())}
        match("""export document (.+)""")?.let{return write("docs.export","title" to it.groupValues[1].trim('"'))}
        match("""confirm delete document (.+)""")?.let{return write("docs.delete","title" to it.groupValues[1].trim('"'),"confirm" to true)}
        match("""create (?:a )?(?:new )?project (?:called |named )?(.+)""")?.let{return write("projects.write.createProject","title" to it.groupValues[1].trim('"'))}
        match("""create (?:a )?(?:new )?task (?:called |named )?(.+?) in (?:project )?(.+)""")?.let{return write("projects.write.createTask","title" to it.groupValues[1].trim('"'),"project" to it.groupValues[2].trim('"'))}
        match("""rename (project|task) (.+?) to (.+)""")?.let{return write("projects.write."+it.groupValues[1].lowercase()+"Rename","title" to it.groupValues[2].trim('"'),"value" to it.groupValues[3].trim('"'))}
        match("""set (project|task) (.+?) deadline to (\d{4}-\d{2}-\d{2})""")?.let{return write("projects.write."+it.groupValues[1].lowercase()+"Deadline","title" to it.groupValues[2].trim('"'),"value" to it.groupValues[3])}
        match("""set (project|task) (.+?) priority to (low|normal|high|urgent)""")?.let{return write("projects.write."+it.groupValues[1].lowercase()+"Priority","title" to it.groupValues[2].trim('"'),"value" to it.groupValues[3].lowercase().replaceFirstChar{c->c.uppercase()})}
        match("""set (project|task) (.+?) notes to (.+)""")?.let{return write("projects.write."+it.groupValues[1].lowercase()+"Notes","title" to it.groupValues[2].trim('"'),"value" to it.groupValues[3].trim('"'))}
        match("""confirm delete (project|task) (.+)""")?.let{return write("projects.write."+it.groupValues[1].lowercase()+"Delete","title" to it.groupValues[2].trim('"'),"confirm" to true)}
        if(Regex("""(?:list|show|check) (?:my |all |all my )?(?:documents|docs)(?: in| on| from) Raine Docs|(?:list|show|check) (?:my )?Raine Docs(?: documents)?""",RegexOption.IGNORE_CASE).matches(s))return DocsRequest("list")
        Regex("""(?:search|find)(?: in)? Raine Docs for (.+)""",RegexOption.IGNORE_CASE).matchEntire(s)?.let{return DocsRequest("search",it.groupValues[1].trim())}
        Regex("""(read|open) (?:the )?(?:document )?(.+?) (?:in|from|on) Raine Docs""",RegexOption.IGNORE_CASE).matchEntire(s)?.let{return DocsRequest(it.groupValues[1].lowercase(),it.groupValues[2].trim().trim('"'))}
        Regex("""(read|open) (?:the )?Raine Docs document (.+)""",RegexOption.IGNORE_CASE).matchEntire(s)?.let{return DocsRequest(it.groupValues[1].lowercase(),it.groupValues[2].trim().trim('"'))}
        val x=s.replace(Regex("""\bRaine Market\b""",RegexOption.IGNORE_CASE),"Raine Trading")
        val commands=mapOf(
            "rota.latest" to """(?:list|show|check|get|retrieve) (?:my )?(?:latest rotas?|rota history|recent rotas?|Raine Rota history)""",
            "rota.shifts" to """(?:(?:list|show|check|get|retrieve) (?:my )?(?:upcoming shifts|next shifts|rota shifts|Raine Rota shifts)|when (?:am i|do i) (?:working|work) next)""",
            "rota.payments" to """(?:list|show|check|get|retrieve|give me) (?:my )?(?:historical payments|rota payments|rota payment history|payroll history|Raine Rota payments|rota historical payments)""",
            "rota.open" to """(?:open|launch) (?:my )?(?:Raine )?Rota""",
            "music.status" to """(?:(?:check|show|get) (?:my )?(?:Raine Music|music)(?: status)?|(?:what(?:'s| is) (?:currently )?playing|what song is playing|(?:show|check) (?:the )?current (?:song|track)))""",
            "music.play" to """(?:play|resume) (?:my )?(?:Raine )?music""",
            "music.pause" to """pause (?:my )?(?:Raine )?music""",
            "music.next" to """(?:next (?:song|track)|skip (?:the )?(?:song|track)|skip to next (?:song|track))""",
            "music.previous" to """(?:previous (?:song|track)|skip (?:back|to previous (?:song|track)))""",
            "music.shuffle" to """(?:toggle shuffle|shuffle (?:my )?(?:Raine )?music)""",
            "vercel.status" to """(?:list|show|check|get|refresh) (?:my )?(?:Raine )?Vercel(?: deployment(?:s| status)?| status)?""",
            "royal.open" to """(?:open|launch) (?:the )?Royal CMS""",
            "royal.status" to """(?:check|show|get) (?:the )?Royal CMS (?:status|connection)""",
            "freetobook.open" to """(?:open|launch) (?:the )?Freetobook""",
            "projects.list" to """(?:list|show|check) (?:all )?(?:my )?(?:Raine Projects|projects)(?: from Raine Projects)?""",
            "projects.today" to """(?:list|show|check) (?:my )?(?:today's tasks|today’s tasks|tasks for today|today tasks)""",
            "outreach.status" to """(?:check|show|get|review) (?:my )?Raine Outreach(?: status| progress| statistics)?""",
            "outreach.prospects" to """(?:list|show|check) (?:my )?(?:Raine Outreach prospects|prospects in Raine Outreach)""",
            "outreach.replies" to """(?:list|show|check) (?:my )?(?:Raine Outreach replies|replies in Raine Outreach)""",
            "market.status" to """(?:check|show|get) (?:my )?Raine Trading(?: status| scan status| progress)?""",
            "market.signals" to """(?:list|show|check) (?:my )?(?:market signals|Raine Trading signals)""",
            "market.portfolios" to """(?:check|show|list|review|analyse|analyze) (?:all )?(?:my )?(?:Raine Trading )?(?:paper trading |trading )?portfolios""",
            "market.positions" to """(?:check|show|list|review) (?:my )?(?:Raine Trading )?(?:open and closed |open |closed )?positions"""
        )
        for((action,pattern) in commands)if(Regex(pattern,RegexOption.IGNORE_CASE).matches(x))return DocsRequest(action)
        val queries=mapOf(
            "projects.tasks" to """(?:list|show|check) tasks (?:in|for) (?:project )?(.+)""",
            "projects.search" to """(?:find|search for) (?:project )?tasks? (?:called |named )?(.+)""",
            "projects.complete" to """(?:complete|mark complete) (?:project )?task (?:called |named )?(.+)""",
            "projects.reopen" to """reopen (?:project )?task (?:called |named )?(.+)""",
            "outreach.search" to """(?:search|find)(?: in)? Raine Outreach for (.+)""",
            "market.portfolios" to """(?:check|show|review|analyse|analyze) (?:my )?portfolio ([123](?:[ABCD])?)""",
            "market.positions" to """(?:check|show|list) (?:open and closed |open |closed )?positions (?:in|for) portfolio ([123](?:[ABCD])?)"""
        )
        for((action,pattern) in queries)Regex(pattern,RegexOption.IGNORE_CASE).matchEntire(x)?.let{return DocsRequest(action,it.groupValues[1].trim().trim('"'))}
        return null
    }
}
