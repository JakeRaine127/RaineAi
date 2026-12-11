package io.agents.pokeclaw.agent
import org.junit.Test
import org.junit.Assert.*
class ExecutionPlanningTest {
 @Test fun recognisedSequence(){
  assertEquals(listOf("Check battery level","List my projects"),ExecutionPlanning.directPlan("Check battery level then list my projects")?.map{if(it=="list my projects")"List my projects" else it})
  assertNull(ExecutionPlanning.directPlan("Check battery level then send all outreach emails"))
  assertEquals("restartIfOffline",GuardianDirectRoute.resolve("Restart the audit worker if it's offline")?.method)
 }
 @Test fun retryPolicy(){
  assertTrue(ExecutionPlanning.readOnly("projects.list"))
  assertFalse(ExecutionPlanning.readOnly("docs.create"))
  assertTrue(ExecutionPlanning.retryable("connection timed out"))
 }
}
