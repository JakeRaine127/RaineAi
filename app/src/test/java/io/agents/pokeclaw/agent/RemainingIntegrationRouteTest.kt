package io.agents.pokeclaw.agent
import org.junit.Test
import org.junit.Assert.*
class RemainingIntegrationRouteTest {
 @Test fun routes(){
  val examples=mapOf("show latest rota" to "rota.latest","when am I working next?" to "rota.shifts","give me my rota historical payments" to "rota.payments","open Raine Rota" to "rota.open","what song is playing?" to "music.status","play music" to "music.play","pause music" to "music.pause","next track" to "music.next","previous track" to "music.previous","toggle shuffle" to "music.shuffle","check Vercel deployments" to "vercel.status","open Royal CMS" to "royal.open","check Royal CMS connection" to "royal.status","open Freetobook" to "freetobook.open")
  for((command,action) in examples){
   assertEquals(command,action,RaineVocabulary.docs(command)?.action)
   assertNotNull(command,ExecutionPlanning.directPlan(command))
  }
  assertTrue(ExecutionPlanning.readOnly("rota.shifts"))
  assertFalse(ExecutionPlanning.readOnly("music.next"))
  assertEquals(OperationQueue.Status.UNKNOWN,ExecutionVerification.status("music.next",true,"{\"verified\":false}"))
  assertEquals(OperationQueue.Status.COMPLETED,ExecutionVerification.status("music.next",true,"{\"verified\":true}"))
  assertEquals(OperationQueue.Status.UNKNOWN,ExecutionVerification.status("royal.open",true,"{\"requested\":true,\"verified\":false}"))
  assertNull(RaineVocabulary.docs("cancel Freetobook reservation"))
 }
}
