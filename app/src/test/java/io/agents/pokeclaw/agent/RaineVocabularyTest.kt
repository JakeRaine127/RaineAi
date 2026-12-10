package io.agents.pokeclaw.agent
import org.junit.Test
import org.junit.Assert.*
class RaineVocabularyTest {
    @Test fun aliases(){assertEquals("Check Termux workers and Raine Docs",RaineVocabulary.normalize("Check turmeric workers and rain docks"));assertEquals("Add turmeric",RaineVocabulary.normalize("Add turmeric"))}
    @Test fun fuzzyAndCatalog(){
        assertEquals("Open Termux",RaineVocabulary.normalize("Open trmx"))
        assertEquals("Run Termux",RaineVocabulary.normalize("Run termex"))
        assertEquals("Raine Outreach and Raine Trading",RaineVocabulary.normalize("Rain out reach and reign trading"))
        assertEquals("Add turmeric to dinner",RaineVocabulary.normalize("Add turmeric to dinner"))
        assertTrue(RaineVocabulary.KNOWLEDGE.contains("Discovery finds companies"))
    }
    @Test fun routes(){assertEquals("list",RaineVocabulary.docs("List my Raine Docs")?.action);assertEquals("Notes",RaineVocabulary.docs("Read Notes in Raine Docs")?.query);assertNull(RaineVocabulary.docs("Delete Notes in Raine Docs"))}
}
