package io.agents.pokeclaw.agent.llm

import io.agents.pokeclaw.agent.*
import io.agents.pokeclaw.ClawApplication
import com.google.ai.edge.litertlm.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONArray

/** Generate a draft only. Model output is untrusted and cannot dispatch tools. */
object ModelTaskPlanner {
    fun validate(raw:String):List<String>{
        require(raw.length<=16000){"Plan too large"}
        val cleaned=raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val array=JSONArray(cleaned)
        require(array.length() in 1..20){"Plan must contain 1–20 operations"}
        return (0 until array.length()).map{i->
            val command=array.get(i) as? String?:throw IllegalArgumentException("Expected command string")
            require(command.length in 1..1000){"Invalid command length"}
            require(ConditionalExecution.parseApp(command)!=null||ConditionalExecution.parse(command)!=null||GuardianDirectRoute.resolve(command)!=null||RaineVocabulary.docs(command)!=null){"Unsupported operation: "+command.take(100)}
            require(StructuredTaskPlan.build(listOf(command)).operations.size==1){"Compound command must be split"}
            command
        }
    }
    fun generate(config:AgentConfig,request:String):List<String>{
        check(VoiceChat.releaseIdle()){"Conversation busy"}
        val engine=EngineHolder.getOrCreate(config.baseUrl,ClawApplication.instance.cacheDir.path,EngineHolder.preferredBackend())
        val prompt="""You translate user requests to a proposed plan. Output ONLY a JSON array of command strings. Never execute tools or claim completion. Do not invent actions. If unclear output []. Every command must use an exact supported route. Examples: show latest rota; show upcoming shifts; list rota payments; open rota; check music status; play music; pause music; next track; previous track; toggle shuffle; check Vercel deployments; open Royal CMS; check Royal CMS connection; open Freetobook; list notifications; list notifications from "Gmail"; check notification capabilities; check battery; check RAM; check storage; check network; list my projects; show today's tasks; list my Raine Docs; read document Notes in Raine Docs; create document called Notes containing text; create task Test in project Example; check workers; restart audit worker; set brightness to 20 percent; if {check battery} percent < 20 then {set brightness to 20 percent} else {check battery}. Only use confirm delete when user explicitly requests deletion; draft still requires human review. Guardian condition data fields include percent, charging, temperatureC, availableBytes, connected, wifi, cellular. Do not add actions. """
        val conversation=engine.createConversation(ConversationConfig(systemInstruction=Contents.of(prompt+"\n"+RaineVocabulary.KNOWLEDGE),tools=emptyList(),samplerConfig=SamplerConfig(topK=16,topP=0.8,temperature=0.1),automaticToolCalling=false))
        val latch=CountDownLatch(1);val output=StringBuilder();val lock=Any();var error:Throwable?=null
        try{
            conversation.sendMessageAsync(request,object:MessageCallback{
                override fun onMessage(message:Message){synchronized(lock){if(!message.toolCalls.isNullOrEmpty()){error=IllegalStateException("Unexpected tool call");return};if(output.length<16001)output.append(message.contents.toString().take(16001-output.length))}}
                override fun onDone(){latch.countDown()}
                override fun onError(throwable:Throwable){synchronized(lock){error=throwable};latch.countDown()}
            })
            check(latch.await(90,TimeUnit.SECONDS)){"Plan generation timed out"}
            return synchronized(lock){error?.let{throw IllegalStateException("Planning failed",it)};validate(output.toString())}
        }finally{conversation.close()}
    }
}
