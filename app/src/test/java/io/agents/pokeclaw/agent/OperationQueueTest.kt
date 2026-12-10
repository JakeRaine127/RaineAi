package io.agents.pokeclaw.agent
import org.junit.Test
import org.junit.Assert.*
import io.agents.pokeclaw.agent.OperationQueue.Status
class OperationQueueTest {
    private val ops=StructuredTaskPlan.build(listOf("Check workers","Check portfolios")).operations
    @Test fun dependencyOrder(){
        var q=OperationQueue.initialize(ops)
        assertEquals("op-1",OperationQueue.next(ops,q)?.id)
        q=OperationQueue.start(q,"op-1","child")
        assertNull(OperationQueue.next(ops,q))
        q=OperationQueue.finish(q,"op-1",Status.COMPLETED,"Reported done")
        assertEquals("op-2",OperationQueue.next(ops,q)?.id)
    }
    @Test fun failureBlocksDependents(){
        val q=OperationQueue.finish(OperationQueue.start(OperationQueue.initialize(ops),"op-1","child"),"op-1",Status.FAILED,"Error")
        assertEquals(Status.BLOCKED,q[1].status)
        assertNull(OperationQueue.next(ops,q))
    }
    @Test fun recoveryDoesNotReplay(){
        val q=OperationQueue.recover(OperationQueue.start(OperationQueue.initialize(ops),"op-1","child"))
        assertEquals(Status.UNKNOWN,q[0].status)
        assertNull(OperationQueue.next(ops,q))
    }
}
