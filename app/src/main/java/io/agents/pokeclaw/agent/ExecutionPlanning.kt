package io.agents.pokeclaw.agent

/** Auto-plan only fully recognised operations. Unknown clauses never run implicitly. */
object ExecutionPlanning {
    fun directPlan(text:String):List<String>? {
        val plan=runCatching{StructuredTaskPlan.build(listOf(text))}.getOrNull()?:return null
        val commands=plan.operations.map{op->
            val resolved=NaturalVoiceRouter.resolve(op.instruction)
            if(resolved.clarification!=null)return null
            val command=resolved.command
            if(RaineVocabulary.docs(command)==null&&GuardianDirectRoute.resolve(command)==null)return null
            command
        }
        return commands.takeIf{it.isNotEmpty()}
    }
    fun readOnly(action:String):Boolean = action in setOf("list","search","read","projects.list","projects.today","projects.tasks","projects.search","outreach.status","outreach.prospects","outreach.search","outreach.replies","market.status","market.signals","market.portfolios","market.positions")
    fun retryable(message:String):Boolean = Regex("""timeout|timed out|temporar|unavailable|connection|stale|did not respond|no response""",RegexOption.IGNORE_CASE).containsMatchIn(message)
}
