package io.agents.pokeclaw.agent

/** A lossless deterministic first-stage planner. Conditions remain attached to their instructions.
 * No generated operation is executed here. The next phase owns dispatch and dependency scheduling.
 */
object StructuredTaskPlan {
    data class Operation(val id:String,val instruction:String,val sourceIndex:Int,val dependsOn:List<String>)
    data class Plan(val operations:List<Operation>) {
        fun describe():String = operations.mapIndexed { i,op -> "${i+1}. ${op.instruction}" }.joinToString("\n")
        fun executionPrompt():String = "Complete these operations in order. Preserve every condition and verify results before moving on. Do not add unrequested actions.\n"+describe()
    }
    // Split only explicit sequential separators outside quotes/brackets.
    private val separator=Regex("""(?:;|\n|,?\s+(?:and\s+then|then|after\s+that)\s+)""",RegexOption.IGNORE_CASE)
    private val conditional=Regex("""\b(?:if|unless|otherwise|when|until|provided that|only if|in case)\b""",RegexOption.IGNORE_CASE)
    private fun split(text:String):List<String> {
        // Keep conditional compound statements intact rather than risk removing their scope.
        if(WorkspaceRoute.resolve(text)!=null||AppNavigationRoute.resolve(text)!=null||NotificationRoute.resolve(text)!=null)return listOf(text.trim())
        if(conditional.containsMatchIn(text))return listOf(text.trim())
        val parts=mutableListOf<String>()
        var start=0
        var quote:Char?=null
        var depth=0
        var i=0
        while(i<text.length){
            val c=text[i]
            if(quote!=null){
                if(c=='\\' && i+1<text.length){i+=2;continue}
                if(c==quote)quote=null
                i++;continue
            }
            if(c=='"' || c=='“'){quote=if(c=='“')'”' else c;i++;continue}
            if(c=='\'' && (i==0 || !text[i-1].isLetterOrDigit())){quote=c;i++;continue}
            if(c in "([{")depth++
            if(c in ")]}")depth=(depth-1).coerceAtLeast(0)
            if(depth==0){
                val match=separator.find(text,i)
                if(match!=null && match.range.first==i){
                    val part=text.substring(start,i).trim()
                    if(part.isNotEmpty())parts.add(part)
                    i=match.range.last+1;start=i;continue
                }
            }
            i++
        }
        val last=text.substring(start).trim()
        if(last.isNotEmpty())parts.add(last)
        return parts.ifEmpty{listOf(text.trim())}
    }
    fun build(instructions:List<String>):Plan {
        require(instructions.isNotEmpty() && instructions.size<=20 && instructions.sumOf{it.length}<=16000){"Task plan is empty or too large"}
        val operations=mutableListOf<Operation>()
        instructions.forEachIndexed{source,text->
            require(text.isNotBlank()){"Empty task instruction"}
            split(text).forEach{part->
                val id="op-"+(operations.size+1)
                operations.add(Operation(id,part,source,operations.lastOrNull()?.let{listOf(it.id)}?:emptyList()))
            }
        }
        require(operations.size<=40){"Too many operations; split this plan into smaller tasks"}
        return Plan(operations).also{validate(it,instructions.size)}
    }
    fun validate(plan:Plan,sourceCount:Int){
        require(plan.operations.isNotEmpty() && plan.operations.size<=40)
        val seen=mutableSetOf<String>()
        plan.operations.forEach{op->
            require(op.id.isNotBlank() && op.id !in seen && op.instruction.isNotBlank() && op.sourceIndex in 0 until sourceCount)
            require(op.dependsOn.distinct().size==op.dependsOn.size && op.dependsOn.all{it in seen}){"Invalid or cyclic dependencies"}
            seen.add(op.id)
        }
        require(plan.operations.map{it.sourceIndex}.toSet()==(0 until sourceCount).toSet()){"Missing source instruction"}
    }
}
