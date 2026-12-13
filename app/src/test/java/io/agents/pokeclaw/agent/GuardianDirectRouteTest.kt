package io.agents.pokeclaw.agent
import org.junit.Assert.*
import org.junit.Test
class GuardianDirectRouteTest {
    @Test fun exactRead(){assertEquals("device.battery",GuardianDirectRoute.resolve("Check my battery")?.argument)}
    @Test fun explicitMutation(){val r=GuardianDirectRoute.resolve("Restart the market worker");assertEquals("restartWorker",r?.method);assertEquals("market",r?.argument);assertTrue(r?.mutation==true)}
    @Test fun noConditionalMutation(){assertNull(GuardianDirectRoute.resolve("Restart the market worker if battery is low"));assertNull(GuardianDirectRoute.resolve("Do not restart the market worker"));assertNull(GuardianDirectRoute.resolve("Explain how to restart the market worker"))}
    @Test fun supportedConditionalMutation(){val r=GuardianDirectRoute.resolve("Restart the market worker if offline");assertEquals("restartIfOffline",r?.method);assertEquals("market",r?.argument);assertTrue(r?.mutation==true)}
    @Test fun supportedBrightness(){val r=GuardianDirectRoute.resolve("Set brightness to 80%");assertEquals("executeCapability",r?.method);assertEquals("display.brightness.set",r?.argument);assertTrue(r?.mutation==true);assertEquals(204,org.json.JSONObject(requireNotNull(r).args).getInt("value"))}
    @Test fun noUnsupported(){assertNull(GuardianDirectRoute.resolve("Set brightness to 180%"));assertNull(GuardianDirectRoute.resolve("Check portfolios"))}
}
