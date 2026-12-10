package io.agents.pokeclaw.agent
import org.junit.Assert.*
import org.junit.Test
class TaskPlanEditorTest {
    private val ops=StructuredTaskPlan.build(listOf("Check workers","Check portfolios","Report results")).operations
    private fun edit(text:String)=TaskPlanEditor.apply(ops,requireNotNull(TaskPlanEditor.parse(text)))
    @Test fun edits(){
        assertEquals(listOf("Check workers","Report results"),edit("Remove operation 2"))
        assertEquals(listOf("Check workers","Check battery","Report results"),edit("Replace step 2 with Check battery"))
        assertEquals(listOf("Check workers","Verify recovery","Check portfolios","Report results"),edit("Before operation 2: Verify recovery"))
        assertEquals(listOf("Check portfolios","Check workers","Report results"),edit("Move operation 1 after operation 2"))
        assertEquals("Check battery",edit("Also do this: Check battery").last())
    }
    @Test(expected=IllegalArgumentException::class) fun invalidReference(){edit("Remove operation 99")}
    @Test(expected=IllegalArgumentException::class) fun ambiguousReference(){edit("Don't do that part")}
}
