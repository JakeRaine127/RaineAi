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
    @Test fun appIntegrations(){
        assertEquals("projects.today",RaineVocabulary.docs("Show today's tasks")?.action)
        assertEquals("outreach.status",RaineVocabulary.docs("Check Raine Outreach")?.action)
        assertEquals("market.portfolios",RaineVocabulary.docs("Analyse all my portfolios")?.action)
        assertEquals("3A",RaineVocabulary.docs("Show portfolio 3A")?.query)
        assertEquals("projects.complete",RaineVocabulary.docs("Complete task Write report")?.action)
        assertNull(RaineVocabulary.docs("Send all outreach emails"))
    }
    @Test fun naturalRequests(){
        assertEquals("projects.list",RaineVocabulary.docs("Go ahead and list all my projects from rain projects")?.action)
        assertEquals("Raine Docs",RaineVocabulary.normalize("raindox"))
        assertEquals("Raine Docs",RaineVocabulary.normalize("rain dogs"))
        assertTrue(RaineVocabulary.actionLike("Create a new document"))
    }
    @Test fun writeRoutes(){
        assertEquals("docs.create",RaineVocabulary.docs("Create an unassigned document containing Test two".replace("an ","a "))?.action)
        assertEquals("docs.append",RaineVocabulary.docs("Append document Notes with Hello")?.action)
        assertEquals("projects.write.createTask",RaineVocabulary.docs("Create task Test in project Raine Launcher")?.action)
        assertEquals("projects.write.taskDeadline",RaineVocabulary.docs("Set task Test deadline to 2027-01-01")?.action)
        assertNull(RaineVocabulary.docs("Delete document Notes"))
        assertEquals("docs.delete",RaineVocabulary.docs("Confirm delete document Notes")?.action)
    }
    @Test fun routes(){assertEquals("list",RaineVocabulary.docs("List my Raine Docs")?.action);assertEquals("Notes",RaineVocabulary.docs("Read Notes in Raine Docs")?.query);assertNull(RaineVocabulary.docs("Delete Notes in Raine Docs"))}
}
