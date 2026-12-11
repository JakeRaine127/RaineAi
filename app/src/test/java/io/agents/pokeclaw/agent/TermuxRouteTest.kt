package io.agents.pokeclaw.agent
import org.junit.Test
import org.junit.Assert.*
class TermuxRouteTest{
 @Test fun exactDiagnosticAllowlist(){
  assertEquals("processes",GuardianDirectRoute.resolve("List Termux processes")?.argument)
  assertEquals("runTermuxJob",GuardianDirectRoute.resolve("Check Termux disk")?.method)
  assertNull(GuardianDirectRoute.resolve("Run Termux rm -rf /"))
  assertNull(GuardianDirectRoute.resolve("Check Termux disk; echo secret"))
 }
}
