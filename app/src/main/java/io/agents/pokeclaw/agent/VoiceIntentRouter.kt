package io.agents.pokeclaw.agent

/** Conservative, zero-inference routing: only explicit device operations enter the agent. */
object VoiceIntentRouter {
    enum class Mode { CHAT, AUTOMATION }
    private val conversational = Regex("""^(?:what|who|why|when|where|which|how|explain|describe|tell me|give me|suggest|brainstorm|write|draft|translate|summari[sz]e|compare|imagine|help me (?:write|draft|understand|plan))\b""")
    private val action = Regex("""^(?:(?:please|can you|could you|would you|i want you to|i need you to)\s+)*(?:open|launch|tap|click|swipe|scroll|press|send|call|dial|take a (?:photo|screenshot)|set (?:an? |the )?(?:alarm|timer|brightness|volume)|turn (?:on|off)|enable|disable|restart|start|stop|check|show|read|monitor|play|search|go to|navigate|close)\b""")
    private val deviceTarget = Regex("""\b(?:phone|device|app|apps|camera|screenshot|settings|whatsapp|youtube|spotify|browser|bluetooth|wifi|wi-fi|alarm|timer|brightness|volume|worker|workers|guardian|market worker|audit worker|discovery worker|battery|notification|notifications|portfolio|portfolios|rota|calendar|email|message|messages|contact|contacts)\b""")
    private val direct = Regex("""^(?:(?:please|can you|could you|would you)\s+)*(?:open|launch|tap|click|swipe|scroll|press|dial|go to|navigate to|take a screenshot|take a photo|set an alarm|set a timer)\b""")
    private val queryDevice = Regex("""^(?:(?:what(?:'s| is| are)|how (?:much|many)|are|is)\s+)(?:my |the |all |our )?(?:battery(?: level| percentage)?|(?:market |audit |discovery )?workers?)(?:\s+(?:running|online|offline|status|at|left|now))*[?.!]*$""")
    fun route(input: String): Mode {
        val text = input.lowercase(java.util.Locale.ROOT).trim().replace(Regex("""\s+"""), " ")
        if (text.startsWith("task:") || text.startsWith("automation:")) return Mode.AUTOMATION
        if (queryDevice.containsMatchIn(text)) return Mode.AUTOMATION
        if (conversational.containsMatchIn(text)) return Mode.CHAT
        if (direct.containsMatchIn(text) || (action.containsMatchIn(text) && deviceTarget.containsMatchIn(text))) return Mode.AUTOMATION
        return Mode.CHAT
    }
}
