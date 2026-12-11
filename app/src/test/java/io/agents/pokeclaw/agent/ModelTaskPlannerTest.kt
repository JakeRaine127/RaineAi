package io.agents.pokeclaw.agent
import io.agents.pokeclaw.agent.llm.ModelTaskPlanner
import org.junit.Test
import org.junit.Assert.*
class ModelTaskPlannerTest {
 @Test fun rejectsUnregisteredOperations(){
  assertEquals(listOf("check battery","list my projects"),ModelTaskPlanner.validate("[\"check battery\",\"list my projects\"]"))
  assertTrue(runCatching{ModelTaskPlanner.validate("[\"send all outreach emails\"]")}.isFailure)
  assertTrue(runCatching{ModelTaskPlanner.validate("[]")}.isFailure)
 }
}
