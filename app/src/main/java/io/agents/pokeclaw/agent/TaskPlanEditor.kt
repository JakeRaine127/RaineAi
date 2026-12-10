package io.agents.pokeclaw.agent

/** Explicit edits to a draft, never to an executing or previously executed queue. */
object TaskPlanEditor {
    enum class Kind { ADD, REMOVE, REPLACE, BEFORE, AFTER, MOVE, INVALID }
    data class Edit(val kind:Kind,val index:Int=0,val target:Int=0,val text:String="")
    private val number="""(?:operation|step)\s+(?:op-)?(\d+)"""
    private fun match(pattern:String,input:String)=Regex(pattern,RegexOption.IGNORE_CASE).matchEntire(input)
    fun parse(input:String):Edit? {
        val text=input.trim()
        match("""(?:remove|delete|skip|don't do|do not do)\s+$number[.!]?""",text)?.let{return Edit(Kind.REMOVE,it.groupValues[1].toIntOrNull()?:0)}
        match("""(?:replace|change)\s+$number\s+(?:with|to)\s+(.+)""",text)?.let{return Edit(Kind.REPLACE,it.groupValues[1].toIntOrNull()?:0,text=it.groupValues[2])}
        match("""(?:before|after)\s+$number\s*[:,]?\s+(.+)""",text)?.let{return Edit(if(text.startsWith("before",true))Kind.BEFORE else Kind.AFTER,it.groupValues[1].toIntOrNull()?:0,text=it.groupValues[2])}
        match("""move\s+$number\s+(before|after)\s+$number[.!]?""",text)?.let{return Edit(Kind.MOVE,it.groupValues[1].toIntOrNull()?:0,it.groupValues[3].toIntOrNull()?:0,it.groupValues[2].lowercase())}
        match("""(?:also do this|also do|add operation|add step)\s*[:,]?\s+(.+)""",text)?.let{return Edit(Kind.ADD,text=it.groupValues[1])}
        if(Regex("""^(?:(?:remove|delete|skip|replace|change|move|before|after)\s+(?:operation|step)\b|don't do that part\b|before that\b|after that\b)""",RegexOption.IGNORE_CASE).containsMatchIn(text))return Edit(Kind.INVALID)
        return null
    }
    fun apply(operations:List<StructuredTaskPlan.Operation>,edit:Edit):List<String>{
        val items=operations.map{it.instruction}.toMutableList()
        fun index(n:Int):Int { require(n in 1..items.size){"Operation $n does not exist. Say show task plan."};return n-1 }
        when(edit.kind){
            Kind.ADD -> items.add(edit.text)
            Kind.REMOVE -> items.removeAt(index(edit.index))
            Kind.REPLACE -> items[index(edit.index)]=edit.text
            Kind.BEFORE -> items.add(index(edit.index),edit.text)
            Kind.AFTER -> items.add(index(edit.index)+1,edit.text)
            Kind.MOVE -> {
                val from=index(edit.index);val to=index(edit.target)
                require(from!=to){"Choose two different operations"}
                val item=items.removeAt(from)
                val adjusted=to-(if(from<to)1 else 0)
                items.add(adjusted+(if(edit.text=="after")1 else 0),item)
            }
            Kind.INVALID -> throw IllegalArgumentException("Specify the operation number. Say show task plan.")
        }
        if(items.isNotEmpty())StructuredTaskPlan.build(items)
        return items
    }
}
