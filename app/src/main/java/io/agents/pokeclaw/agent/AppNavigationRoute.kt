package io.agents.pokeclaw.agent
import org.json.JSONObject
object AppNavigationRoute{
 fun resolve(input:String):GuardianDirectRoute.Request?{
  val text=input.trim().replace(Regex("^please ",RegexOption.IGNORE_CASE),"")
  fun match(pattern:String)=Regex(pattern,RegexOption.IGNORE_CASE).matchEntire(text)
  fun nav(id:String,args:JSONObject)=GuardianDirectRoute.Request("executeCapability",id,true,args.toString())
  if(text.trimEnd('?','.').lowercase() in setOf("check foreground app","what app is open","which app is open","check current app"))return GuardianDirectRoute.Request("executeCapability","apps.foreground")
  match("""open (?:android )?(wifi|wi-fi|bluetooth|display|sound|battery|notifications|accessibility|storage) settings[.]?""")?.let{return nav("apps.openSettings",JSONObject().put("screen",it.groupValues[1].lowercase().replace("wi-fi","wifi")))}
  if(text.trimEnd('.').lowercase() in setOf("open settings","open android settings"))return nav("apps.openSettings",JSONObject().put("screen","settings"))
  match("""open app settings for "([^"]{1,120})"[.]?""")?.let{return nav("apps.openSettings",JSONObject().put("screen","app").put("name",it.groupValues[1]))}
  match("""open (?:link|url) (https://[^\s"]{1,2000})(?: in app "([^"]{1,120})")?""")?.let{
   val args=JSONObject().put("url",it.groupValues[1])
   if(it.groupValues[2].isNotBlank())args.put("name",it.groupValues[2])
   return nav("apps.openLink",args)
  }
  match("""(?:launch|open) (?:android )?app "([^"]{1,120})"[.]?""")?.let{return nav("apps.launch",JSONObject().put("name",it.groupValues[1]))}
  match("""launch app ([a-zA-Z0-9][a-zA-Z0-9 ._-]{0,119})""")?.let{return nav("apps.launch",JSONObject().put("name",it.groupValues[1]))}
  return null
 }
}
