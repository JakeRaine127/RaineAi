package io.agents.pokeclaw.agent
import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
class NotificationRouteTest{
 @Test fun explicitNotificationRoutes(){
  val read=NotificationRoute.resolve("Summarise my notifications")!!
  assertFalse(read.mutation)
  assertEquals("summary",read.argument)
  val post=NotificationRoute.resolve("Create notification \"Test\" saying Hello; then Goodbye!")!!
  assertTrue(post.mutation)
  assertEquals("Hello; then Goodbye!",JSONObject(post.args).getString("message"))
  assertEquals(1,StructuredTaskPlan.build(listOf("Create notification \"Test\" saying Hello; then Goodbye!")).operations.size)
  assertNull(NotificationRoute.resolve("Dismiss notifications from \"Gmail\""))
  assertTrue(NotificationRoute.resolve("Confirm dismiss notifications from \"Gmail\"")!!.mutation)
  assertNull(NotificationRoute.resolve("Reply to notification from \"Gmail\""))
 }
}
