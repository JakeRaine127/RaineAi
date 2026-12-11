package io.agents.pokeclaw.agent
import org.junit.Test
import org.junit.Assert.*
class NaturalVoiceRouterTest {
 @Test fun paraphrases(){
  assertEquals("List my projects",NaturalVoiceRouter.resolve("Could you give me a list of all my projects").command)
  assertEquals("Check battery level",NaturalVoiceRouter.resolve("What is my battery percentage?").command)
  assertEquals("docs.create",RaineVocabulary.docs(NaturalVoiceRouter.resolve("Create a new document for me that's unassigned and just say test document").command)?.action)
 }
 @Test fun safeReferences(){
  assertEquals("restart the audit worker",NaturalVoiceRouter.resolve("Restart it",listOf("Get audit worker logs")).command)
  assertNotNull(NaturalVoiceRouter.resolve("Restart it").clarification)
  assertNotNull(NaturalVoiceRouter.resolve("Delete document Notes").clarification)
  assertNull(NaturalVoiceRouter.unsupportedReply("What can you do with Termux?"))
  assertNotNull(NaturalVoiceRouter.unsupportedReply("Send all outreach emails"))
 }
}
