package io.agents.pokeclaw.agent

import org.json.JSONObject

/** Bounded branching on verified Guardian data, with strict typed predicates. */
object ConditionalExecution {
    data class Branch(val read:String,val field:String,val operator:String,val value:String,val yes:String,val no:String)
    private val pattern=Regex("""^if \{(.+?)\} ([a-zA-Z][a-zA-Z0-9_.]*) (==|!=|>=|<=|>|<) ("[^"]*"|true|false|-?[0-9]+(?:\.[0-9]+)?) then \{(.+?)\}(?: else \{(.+?)\})?$""",RegexOption.IGNORE_CASE)
    fun parse(text:String):Branch? = parseInternal(text,false)
    fun parseApp(text:String):Branch? = parseInternal(text,true)
    private fun parseInternal(text:String,app:Boolean):Branch?{
        val m=pattern.matchEntire(text.trim())?:return null
        val b=Branch(m.groupValues[1],m.groupValues[2],m.groupValues[3],m.groupValues[4],m.groupValues[5],m.groupValues[6])
        if(app){
            val read=RaineVocabulary.docs(b.read)?:return null
            if(!ExecutionPlanning.readOnly(read.action))return null
            if(listOf(b.yes,b.no).filter{it.isNotBlank()}.any{GuardianDirectRoute.resolve(it)==null})return null
        }else{
            val read=GuardianDirectRoute.resolve(b.read)?:return null
            if(read.mutation||read.method!="executeCapability"||read.argument?.endsWith(".set")==true)return null
            if(listOf(b.yes,b.no).filter{it.isNotBlank()}.any{GuardianDirectRoute.resolve(it)==null})return null
        }
        return b
    }
    fun evaluate(data:JSONObject,b:Branch):Boolean?{
        var actual:Any=data
        for(key in b.field.split('.'))actual=(actual as? JSONObject)?.opt(key)?:return null
        val expected:Any=when{b.value=="true"->true;b.value=="false"->false;b.value.startsWith('"')->b.value.removeSurrounding("\"");else->b.value.toDoubleOrNull()?:return null}
        if(actual is Number&&expected is Number){
            val a=actual.toDouble();val e=expected.toDouble()
            if(!a.isFinite()||!e.isFinite())return null
            return when(b.operator){"=="->a==e;"!="->a!=e;">"->a>e;"<"->a<e;">="->a>=e;"<="->a<=e;else->null}
        }
        if(actual is Boolean&&expected is Boolean||actual is String&&expected is String)return when(b.operator){"=="->actual==expected;"!="->actual!=expected;else->null}
        return null
    }
    fun execute(b:Branch):GuardianDirectClient.Result{
        val result=GuardianDirectClient.execute(requireNotNull(GuardianDirectRoute.resolve(b.read)))
        if(result.status!=OperationQueue.Status.COMPLETED)return result
        val data=runCatching{JSONObject(result.message.removePrefix("Guardian result: "))}.getOrNull()
            ?:return GuardianDirectClient.Result(OperationQueue.Status.FAILED,"Condition response not valid JSON")
        val predicate=evaluate(data,b)?:return GuardianDirectClient.Result(OperationQueue.Status.FAILED,"Condition field missing or incompatible; no branch executed")
        val chosen=if(predicate)b.yes else b.no
        if(chosen.isBlank())return GuardianDirectClient.Result(OperationQueue.Status.COMPLETED,"Condition false; no action requested")
        val outcome=GuardianDirectClient.execute(requireNotNull(GuardianDirectRoute.resolve(chosen)))
        return outcome.copy(message="Condition "+predicate+"; selected: "+chosen+"\n"+outcome.message)
    }
}
