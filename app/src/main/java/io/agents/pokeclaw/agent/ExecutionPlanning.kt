package io.agents.pokeclaw.agent

/** Auto-plan only fully recognised operations. Unknown clauses never run implicitly. */
object ExecutionPlanning {
    fun directPlan(text:String):List<String>? {
        val plan=runCatching{StructuredTaskPlan.build(listOf(text))}.getOrNull()?:return null
        val commands=plan.operations.map{op->
            val resolved=NaturalVoiceRouter.resolve(op.instruction)
            if(resolved.clarification!=null)return null
            val command=resolved.command
            if(ConditionalExecution.parseApp(command)==null&&ConditionalExecution.parse(command)==null&&RaineVocabulary.docs(command)==null&&GuardianDirectRoute.resolve(command)==null)return null
            command
        }
        return commands.takeIf{it.isNotEmpty()}
    }
    fun parallelReads(text:String):List<String>? {
        val match=Regex("""^(.+?) (?:in parallel|simultaneously)$""",RegexOption.IGNORE_CASE).matchEntire(text.trim().trimEnd('.','!','?'))?:return null
        val commands=match.groupValues[1].split(Regex("""\s+and\s+""",RegexOption.IGNORE_CASE)).map{NaturalVoiceRouter.resolve(it).command}
        if(commands.size !in 2..4 || commands.any{GuardianDirectRoute.resolve(it)?.mutation!=false})return null
        return commands
    }
    fun parallelPlan(commands:List<String>):StructuredTaskPlan.Plan {
        require(commands.size in 2..4 && commands.all{GuardianDirectRoute.resolve(it)?.mutation==false})
        return StructuredTaskPlan.Plan(commands.mapIndexed{i,command->StructuredTaskPlan.Operation("op-"+(i+1),command,i,emptyList())})
    }
    fun readOnly(action:String):Boolean = action in setOf("rota.latest","rota.shifts","rota.payments","music.status","vercel.status","royal.status","ecosystem.catalog","ecosystem.health","list","search","read","projects.list","projects.today","projects.tasks","projects.search","outreach.status","outreach.prospects","outreach.search","outreach.replies","market.status","market.signals","market.portfolios","market.positions")
    fun retryable(message:String):Boolean = Regex("""timeout|timed out|temporar|unavailable|connection|stale|did not respond|no response""",RegexOption.IGNORE_CASE).containsMatchIn(message)
}
