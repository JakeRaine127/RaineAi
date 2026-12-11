package io.agents.pokeclaw.agent
import org.junit.Test
import org.junit.Assert.*
class ExecutionVerificationTest {
 @Test fun mutationsRequireProof(){
  assertEquals(OperationQueue.Status.UNKNOWN,ExecutionVerification.status("docs.create",true,"{}"))
  assertEquals(OperationQueue.Status.COMPLETED,ExecutionVerification.status("docs.create",true,"{\"verified\":true}"))
  assertEquals(OperationQueue.Status.UNKNOWN,ExecutionVerification.status("projects.write.createTask",false,"timeout"))
  assertEquals(OperationQueue.Status.UNKNOWN,ExecutionVerification.status("docs.export",true,"{\"downloadRequested\":true}"))
  assertEquals(OperationQueue.Status.COMPLETED,ExecutionVerification.status("projects.list",true,"{}"))
 }
}
