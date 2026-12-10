package io.agents.pokeclaw.agent
import org.junit.Test
import org.junit.Assert.*
class StructuredTaskPlanTest {
    @Test fun sequentialOperations(){
        val p=StructuredTaskPlan.build(listOf("Check workers, then restart the market worker","Check portfolios"))
        assertEquals(listOf("Check workers","restart the market worker","Check portfolios"),p.operations.map{it.instruction})
        assertEquals(listOf("op-1"),p.operations[1].dependsOn)
        assertEquals(listOf(0,0,1),p.operations.map{it.sourceIndex})
    }
    @Test fun conditionsPreserved(){
        val text="Check workers and then restart them if offline"
        assertEquals(text,StructuredTaskPlan.build(listOf(text)).operations.single().instruction)
    }
    @Test fun quotedTextPreserved(){
        val text="Type \"hello then goodbye\""
        assertEquals(text,StructuredTaskPlan.build(listOf(text)).operations.single().instruction)
    }
    @Test(expected=IllegalArgumentException::class) fun invalidDependency(){
        StructuredTaskPlan.validate(StructuredTaskPlan.Plan(listOf(StructuredTaskPlan.Operation("a","Check",0,listOf("a")))),1)
    }
}
