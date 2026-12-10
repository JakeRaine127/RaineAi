package io.agents.pokeclaw.agent
import org.junit.Test
import org.junit.Assert.*
class RaineVocabularyTest {
    @Test fun aliases(){assertEquals("Check Termux workers and Raine Docs",RaineVocabulary.normalize("Check turmeric workers and rain docks"));assertEquals("Add turmeric",RaineVocabulary.normalize("Add turmeric"))}
    @Test fun routes(){assertEquals("list",RaineVocabulary.docs("List my Raine Docs")?.action);assertEquals("Notes",RaineVocabulary.docs("Read Notes in Raine Docs")?.query);assertNull(RaineVocabulary.docs("Delete Notes in Raine Docs"))}
}
