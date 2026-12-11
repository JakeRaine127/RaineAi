package io.agents.pokeclaw.agent
import org.junit.Test
import org.junit.Assert.*
class ParallelExecutionTest {
 @Test fun independentReads(){
  val commands=ExecutionPlanning.parallelReads("Check battery and check RAM in parallel")!!
  val plan=ExecutionPlanning.parallelPlan(commands)
  assertTrue(plan.operations.all{it.dependsOn.isEmpty()})
  val q=OperationQueue.startReadBatch(OperationQueue.initialize(plan.operations),plan.operations.map{it.id},"parent")
  assertEquals(2,q.count{it.status==OperationQueue.Status.RUNNING})
  val done=OperationQueue.finishReadBatch(q,q.associate{it.operationId to (OperationQueue.Status.COMPLETED to "ok")})
  assertTrue(done.all{it.status==OperationQueue.Status.COMPLETED})
  assertNull(ExecutionPlanning.parallelReads("Check RAM and restart audit worker in parallel"))
 }
}
