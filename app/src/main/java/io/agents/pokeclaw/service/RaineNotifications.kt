package io.agents.pokeclaw.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** On-demand active notification access only. No message reply or automatic dismissal. */
object RaineNotifications{
    private const val CHANNEL="raine_alerts"
    fun prefs(c:Context)=c.getSharedPreferences("raine_notifications",Context.MODE_PRIVATE)
    private fun manager(c:Context)=c.getSystemService(NotificationManager::class.java)
    private fun posting(c:Context)=manager(c).areNotificationsEnabled()&&(Build.VERSION.SDK_INT<33||c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)
    fun capabilities(c:Context)=JSONObject().put("postingAllowed",posting(c)).put("listenerConnected",ClawNotificationListener.isConnected()).put("readEnabled",prefs(c).getBoolean("read",false)).put("dismissEnabled",prefs(c).getBoolean("dismiss",false)).put("taskAlerts",prefs(c).getBoolean("task_alerts",true))
    private fun label(c:Context,pkg:String):String=runCatching{val pm=c.packageManager;pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).toString()}.getOrDefault(pkg)
    private fun select(c:Context,filter:String):List<StatusBarNotification>{
        val active=ClawNotificationListener.snapshotActive().toList()
        if(filter.isBlank())return active
        val matches=active.map{it.packageName}.distinct().filter{it.equals(filter,true)||label(c,it).equals(filter,true)}
        require(matches.size<=1){"Ambiguous app name; specify package ID"}
        return active.filter{it.packageName in matches}
    }
    fun post(c:Context,title:String,message:String,tag:String=UUID.randomUUID().toString()):JSONObject{
        require(title.length in 1..100&&message.length in 1..500){"Notification title or text exceeds limit"}
        require(posting(c)){"Allow Raine AI notifications in Android settings"}
        val nm=manager(c)
        if(Build.VERSION.SDK_INT>=26){
            nm.createNotificationChannel(NotificationChannel(CHANNEL,"Raine alerts",NotificationManager.IMPORTANCE_DEFAULT))
            require(nm.getNotificationChannel(CHANNEL).importance!=NotificationManager.IMPORTANCE_NONE){"Raine alerts channel disabled"}
        }
        val builder=if(Build.VERSION.SDK_INT>=26)Notification.Builder(c,CHANNEL)else Notification.Builder(c)
        nm.notify(tag,7320,builder.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title).setContentText(message).setStyle(Notification.BigTextStyle().bigText(message)).setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).build())
        val verified=nm.activeNotifications.any{it.tag==tag&&it.id==7320}
        return JSONObject().put("tag",tag).put("verified",verified).put("requested",true)
    }
    fun taskFinished(c:Context,id:String,state:String){
        if(!prefs(c).getBoolean("task_alerts",true))return
        val message=when(state){
            "completed"->"Your task completed."
            "failed"->"Your task failed. Open Raine AI for details."
            "cancelled"->"Your task was cancelled."
            "recovery_required"->"Task outcome uncertain. Review before retrying."
            else->return
        }
        runCatching{post(c,"Raine AI",message,"task-"+id)}
    }
    fun execute(c:Context,op:String,args:JSONObject):JSONObject{
        if(op=="capabilities")return capabilities(c)
        if(op=="create")return post(c,args.getString("title"),args.getString("message"))
        require(prefs(c).getBoolean("read",false)){"Enable AI notification reading in Raine AI settings"}
        val filter=args.optString("app")
        val selected=select(c,filter)
        if(op=="list"||op=="summary"){
            val sorted=selected.sortedByDescending{it.postTime}
            val rows=JSONArray()
            sorted.take(12).forEach{n->
                val extras=n.notification.extras
                rows.put(JSONObject().put("app",label(c,n.packageName)).put("package",n.packageName).put("title",extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().take(100)).put("text",extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty().take(160)).put("postedAt",n.postTime).put("clearable",n.isClearable))
            }
            val counts=JSONArray()
            selected.groupingBy{it.packageName}.eachCount().entries.sortedByDescending{it.value}.take(30).forEach{counts.put(JSONObject().put("app",label(c,it.key)).put("count",it.value))}
            return JSONObject().put("activeCount",selected.size).put("byApp",counts).put("notifications",rows).put("truncated",selected.size>12).put("scope","Active notifications only; not unread or historical messages").put("verified",true)
        }
        if(op=="dismiss"){
            require(prefs(c).getBoolean("dismiss",false)){"Enable AI notification dismissal in Raine AI settings"}
            require(args.optBoolean("confirm")&&filter.isNotBlank()){"Explicit app-specific confirmation required"}
            val keys=selected.filter{it.isClearable&&!it.isOngoing}.map{it.key}.toSet()
            keys.forEach{ClawNotificationListener.dismissKey(it)}
            val deadline=android.os.SystemClock.elapsedRealtime()+3000
            var remaining=keys
            do{
                remaining=ClawNotificationListener.snapshotActive().map{it.key}.toSet().intersect(keys)
                if(remaining.isEmpty())break
                Thread.sleep(150)
            }while(android.os.SystemClock.elapsedRealtime()<deadline)
            return JSONObject().put("requested",keys.size).put("dismissed",keys.size-remaining.size).put("remaining",remaining.size).put("protected",selected.size-keys.size).put("verified",remaining.isEmpty())
        }
        throw IllegalArgumentException("Unsupported notification operation")
    }
}
