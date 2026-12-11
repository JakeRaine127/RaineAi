package io.agents.pokeclaw.agent
import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
class ConditionalExecutionTest{
 @Test fun typedBranches(){
  val branch=ConditionalExecution.parse("if {check battery} percent < 20 then {set brightness to 20 percent} else {check battery}")!!
  assertEquals(true,ConditionalExecution.evaluate(JSONObject().put("percent",10),branch))
  assertEquals(false,ConditionalExecution.evaluate(JSONObject().put("percent",80),branch))
  assertNull(ConditionalExecution.evaluate(JSONObject(),branch))
  assertNull(ConditionalExecution.parse("if {restart audit worker} percent < 20 then {check battery}"))
 }
}
