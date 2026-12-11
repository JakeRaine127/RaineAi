package io.agents.pokeclaw.service

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.*
import android.net.Uri
import io.agents.pokeclaw.RaineTaskProvider

/** Keeps a user-started native execution alive; never launches/replays tasks on its own. */
class RaineExecutionService:Service(){
    companion object {
        private const val CHANNEL="raine_execution"
        private const val NOTIFICATION=7319
        fun start(c:Context,id:String):Boolean=try{
            val i=Intent(c,RaineExecutionService::class.java).putExtra("taskId",id)
            if(Build.VERSION.SDK_INT>=26)c.startForegroundService(i) else c.startService(i)
            true
        }catch(_:Exception){false}
        fun stop(c:Context){runCatching{c.stopService(Intent(c,RaineExecutionService::class.java))}}
    }
    private val handler=Handler(Looper.getMainLooper())
    private var id=""
    private var wake:PowerManager.WakeLock?=null
    private fun notification(text:String):Notification{
        val open=packageManager.getLaunchIntentForPackage(packageName)
        val pending=open?.let{PendingIntent.getActivity(this,7319,it,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)}
        val builder=if(Build.VERSION.SDK_INT>=26)Notification.Builder(this,CHANNEL)else Notification.Builder(this)
        builder.setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("Raine AI execution").setContentText(text.take(160)).setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE)
        if(pending!=null)builder.setContentIntent(pending)
        return builder.build()
    }
    private val tick=object:Runnable{
        override fun run(){
            val status=RaineTaskProvider.executionStatus(id)
            if(status==null||status.first in setOf("completed","failed","cancelled","recovery_required","idle")){stopSelf();return}
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION,notification(status.first.replace('_',' ')+" · "+status.second))
            handler.postDelayed(this,2000)
        }
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        id=intent?.getStringExtra("taskId").orEmpty()
        val nm=getSystemService(NotificationManager::class.java)
        if(Build.VERSION.SDK_INT>=26)nm.createNotificationChannel(NotificationChannel(CHANNEL,"Raine task execution",NotificationManager.IMPORTANCE_LOW))
        startForeground(NOTIFICATION,notification("Starting task"))
        if(id.isBlank()){stopSelf();return START_NOT_STICKY}
        if(wake?.isHeld!=true)wake=getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"RaineAI:execution").apply{acquire(10*60*1000L)}
        handler.removeCallbacks(tick);handler.post(tick)
        return START_NOT_STICKY
    }
    override fun onDestroy(){handler.removeCallbacks(tick);wake?.let{if(it.isHeld)it.release()};wake=null;super.onDestroy()}
    override fun onBind(intent:Intent?):IBinder?=null
}
