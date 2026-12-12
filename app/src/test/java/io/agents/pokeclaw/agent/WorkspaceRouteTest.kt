package io.agents.pokeclaw.agent
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class WorkspaceRouteTest {
 @Test fun preservesContent(){
  val r=WorkspaceRoute.resolve("create workspace file \"Notes.txt\" containing Hello; then Goodbye!")!!
  assertEquals("Notes.txt",JSONObject(r.args).getString("path"))
  assertEquals("Hello; then Goodbye!",JSONObject(r.args).getString("content"))
  assertTrue(r.mutation)
  assertEquals(1,StructuredTaskPlan.build(listOf("create workspace file \"Notes.txt\" containing Hello; then Goodbye!")).operations.size)
  assertNull(WorkspaceRoute.resolve("delete workspace file \"Notes.txt\""))
  assertTrue(JSONObject(WorkspaceRoute.resolve("confirm delete workspace file \"Notes.txt\"")!!.args).getBoolean("confirm"))
 }
}
