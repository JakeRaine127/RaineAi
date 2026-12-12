package io.agents.pokeclaw.agent

/** Exact, whole-operation allowlist. Never infer mutations or strip conditions. */
object GuardianDirectRoute {
    data class Request(val method:String,val argument:String?=null,val mutation:Boolean=false,val args:String="{}")
    fun resolve(instruction:String):Request? {
        WorkspaceRoute.resolve(instruction)?.let{return it}
        AppNavigationRoute.resolve(instruction)?.let{return it}
        NotificationRoute.resolve(instruction)?.let{return it}
        val text=instruction.trim().lowercase(java.util.Locale.ROOT).trimEnd('.','?','!').replace(Regex("""\s+""")," ").removePrefix("please ")
        Regex("""restart (?:the |my )?(discovery|audit|market) worker if (?:it(?:'s| is) )?offline""").matchEntire(text)?.let{return Request("restartIfOffline",it.groupValues[1],true)}
        fun setting(id:String,args:org.json.JSONObject)=Request("executeCapability",id,true,args.toString())
        if(text in setOf("check capabilities","list capabilities","check integration health"))return Request("getCapabilities")
        Regex("""set (?:screen )?brightness to (\d{1,3})(?: percent|%)""").matchEntire(text)?.let{val n=it.groupValues[1].toInt();if(n in 0..100)return setting("display.brightness.set",org.json.JSONObject().put("value",(n*255+50)/100))}
        Regex("""(?:set|turn) (?:auto brightness|adaptive brightness|auto rotation|screen rotation) (?:to )?(on|off)""").matchEntire(text)?.let{return setting(if(text.contains("brightness"))"display.adaptive.set" else "display.rotation.set",org.json.JSONObject().put("enabled",it.groupValues[1]=="on"))}
        Regex("""set screen timeout to (\d{1,3}) seconds""").matchEntire(text)?.let{val n=it.groupValues[1].toInt();if(n in 15..600)return setting("display.timeout.set",org.json.JSONObject().put("milliseconds",n*1000))}
        Regex("""set (?:media )?volume to (\d{1,2})""").matchEntire(text)?.let{return setting("audio.volume.set",org.json.JSONObject().put("value",it.groupValues[1].toInt()))}
        Regex("""set ringer to (silent|vibrate|normal)""").matchEntire(text)?.let{return setting("audio.ringer.set",org.json.JSONObject().put("mode",listOf("silent","vibrate","normal").indexOf(it.groupValues[1])))}
        Regex("""turn (?:do not disturb|dnd) (on|off)""").matchEntire(text)?.let{return setting("audio.dnd.set",org.json.JSONObject().put("filter",if(it.groupValues[1]=="on")3 else 1))}
        Regex("""(?:check|get) app info for ([a-z][a-z0-9_.]+)""").matchEntire(text)?.let{return Request("executeCapability","apps.info",args=org.json.JSONObject().put("package",it.groupValues[1]).toString())}
        Regex("""if (?:the )?(discovery|audit|market) worker is offline,? (?:then )?restart (?:it|the worker)(?:,? (?:else|otherwise) (?:leave it alone|do nothing))?""").matchEntire(text)?.let{return Request("restartIfOffline",it.groupValues[1],true)}
        Regex("""(?:check|wait for) (?:the )?(discovery|audit|market) worker until (?:it(?:'s| is) )?online""").matchEntire(text)?.let{return Request("waitUntilOnline",it.groupValues[1])}
        Regex("""restart (?:the )?(discovery|audit|market) worker unless (?:it(?:'s| is) )?online""").matchEntire(text)?.let{return Request("restartIfOffline",it.groupValues[1],true)}
        if(text in setOf("check termux capabilities","list termux commands"))return Request("getTermuxCapabilities")
        Regex("""run approved (?:termux )?script ([a-z][a-z0-9-]{0,47})""").matchEntire(text)?.let{return Request("runTermuxJob","script-"+it.groupValues[1],true)}
        val termux=when(text){
            "check termux","test termux","test termux connection"->"probe"
            "check termux uptime","run termux uptime"->"uptime"
            "check termux disk","check termux storage"->"disk"
            "list termux processes","check termux processes"->"processes"
            "check termux memory","check termux ram"->"memory"
            "check termux python version","check python version"->"python-version"
            "check termux node version","check node version"->"node-version"
            "check termux git version","check git version"->"git-version"
            else->null
        }
        if(termux!=null)return Request("runTermuxJob",termux)
        if(text in setOf("check native integration health","check raine native health","list native capabilities"))return Request("nativeEcosystemHealth")
        val cap=when(text){
            "check battery","check my battery","check battery level","get battery level","what is my battery level","check battery percentage"->"device.battery"
            "check memory","check ram","check available memory","check phone memory"->"device.memory"
            "check storage","check available storage","check phone storage"->"device.storage"
            "check device info","check phone info","get device info"->"device.info"
            "check thermal status","check device thermal status"->"device.thermal"
            "check uptime","check device uptime"->"device.uptime"
            "check network","check network status","check internet connection"->"network.info"
            "check display info","get display info"->"display.info"
            "check brightness","get brightness"->"display.brightness.get"
            "check volume","check media volume","get volume"->"audio.volume.get"
            "check ringer mode"->"audio.ringer.get"
            "check do not disturb","check dnd"->"audio.dnd.get"
            "list installed apps","list apps"->"apps.list"
            else->null
        }
        if(cap!=null)return Request("executeCapability",cap)
        if(text in setOf("check guardian","check guardian status","get guardian status"))return Request("getStatus")
        if(text in setOf("check workers","check my workers","check all workers","check all three workers","check worker status","get workers"))return Request("getWorkers")
        if(text in setOf("check recovery statistics","get recovery statistics"))return Request("getRecoveryStatistics")
        if(text in setOf("restart all workers","restart all three workers"))return Request("restartAllWorkers",mutation=true)
        Regex("""(start|stop|restart) (?:the |my )?(discovery|audit|market) worker""").matchEntire(text)?.let{
            return Request(it.groupValues[1]+"Worker",it.groupValues[2],true)
        }
        Regex("""(?:check|show|get|read) (?:the )?(discovery|audit|market|supervisor)(?: worker)? logs""").matchEntire(text)?.let{return Request("getLogs",it.groupValues[1])}
        return null
    }
}
