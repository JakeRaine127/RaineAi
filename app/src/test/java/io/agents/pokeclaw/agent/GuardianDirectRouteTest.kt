package io.agents.pokeclaw.agent
import org.junit.Assert.*
import org.junit.Test
class GuardianDirectRouteTest {
    @Test fun exactRead(){assertEquals("device.battery",GuardianDirectRoute.resolve("Check my battery")?.argument)}
    @Test fun explicitMutation(){val r=GuardianDirectRoute.resolve("Restart the market worker");assertEquals("restartWorker",r?.method);assertEquals("market",r?.argument);assertTrue(r?.mutation==true)}
    @Test fun noConditionalMutation(){assertNull(GuardianDirectRoute.resolve("Restart the market worker if offline"));assertNull(GuardianDirectRoute.resolve("Do not restart the market worker"));assertNull(GuardianDirectRoute.resolve("Explain how to restart the market worker"))}
    @Test fun noUnsupported(){assertNull(GuardianDirectRoute.resolve("Set brightness to 80%"));assertNull(GuardianDirectRoute.resolve("Check portfolios"))}
}
