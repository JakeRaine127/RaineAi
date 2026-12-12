package io.agents.pokeclaw.agent
import org.junit.Test
import org.junit.Assert.*
import org.json.JSONObject
class EcosystemRouteTest{
 @Test fun ecosystem(){
  assertEquals("ecosystem.health",RaineVocabulary.docs("check ecosystem health")?.action)
  assertEquals("nativeEcosystemHealth",GuardianDirectRoute.resolve("check native integration health")?.method)
  val b=ConditionalExecution.parseApp("if {show today's tasks} count > 0 then {create notification \"Tasks\" saying Tasks remain}")!!
  assertEquals(true,ConditionalExecution.evaluate(JSONObject().put("count",3),b))
  assertNull(ConditionalExecution.parseApp("if {create project Test} count > 0 then {check battery}"))
 }
}
