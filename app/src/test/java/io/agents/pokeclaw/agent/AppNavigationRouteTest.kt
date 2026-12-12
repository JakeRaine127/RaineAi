package io.agents.pokeclaw.agent
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
class AppNavigationRouteTest{
 @Test fun navigationRoutes(){
  val app=AppNavigationRoute.resolve("open app \"Samsung Internet\"")!!
  assertEquals("apps.launch",app.argument)
  assertTrue(app.mutation)
  assertEquals("Samsung Internet",JSONObject(app.args).getString("name"))
  val link=AppNavigationRoute.resolve("open link https://example.com/CaseSensitive?a=B")!!
  assertEquals("https://example.com/CaseSensitive?a=B",JSONObject(link.args).getString("url"))
  assertEquals("apps.foreground",AppNavigationRoute.resolve("what app is open?")?.argument)
  assertNull(AppNavigationRoute.resolve("open link file:///data/private"))
  assertNull(AppNavigationRoute.resolve("open link intent://settings"))
 }
}
