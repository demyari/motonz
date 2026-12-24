package nz.motonz

import android.app.AlertDialog
import android.content.Context
import android.os.BatteryManager
import kotlin.math.*

fun Context.charge():Int?=getSystemService(BatteryManager::class.java)
    ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf{it in 0..100}

class RideReport(private val start:Long,private val power:Int?){
    private var last:Long?=null
    private var lastSpeed:Int?=null
    private var covered=0.0
    private var moving=0L
    private var tracked=0L
    private var weak=0
    private var lost=false
    private var fixes=0
    private var errors=.0
    private var blackSince:Long?=null
    private var blackMs=0L
    var changes=0
    fun dim(on:Boolean,t:Long){
        if(on && blackSince==null)blackSince=t
        if(!on){blackSince?.let{blackMs+=max(0L,t-it)};blackSince=null}
    }
    fun gap(){
        if(!lost && last!=null)weak++
        lost=true;last=null;lastSpeed=null
    }
    fun accept(fix:NavFix){
        val old=last
        if(old!=null && fix.time<=old)return
        if(fix.accuracy !in 0f..25f){gap();return}
        if(old!=null){
            val dt=fix.time-old
            if(dt in 1..6000){
                tracked+=dt
                val a=lastSpeed;val b=fix.speed
                if(a!=null && b!=null && a+b>=8) {
                    moving+=dt
                    covered+=(a+b)*dt/7200000.0
                }
            }else gap()
        }
        fixes++;errors+=fix.accuracy;lost=false
        last=fix.time;lastSpeed=fix.speed
    }
    fun describe(t:Long,end:Int?):String {
        val elapsed=max(0L,t-start)
        val dimTime=blackMs+(blackSince?.let{max(0L,t-it)} ?: 0L)
        fun duration(ms:Long)="${ms/60000}m ${(ms/1000)%60}s"
        val accuracy=if(fixes==0)"No fixes" else "$fixes fixes · Mean reported accuracy ±${(errors/fixes).roundToInt()} m"
        val battery=if(power==null || end==null)"Battery unavailable" else "Battery  $power% → $end%"
        val length=if(moving==0L)"No moving samples" else String.format(java.util.Locale.US,"%.1f km estimated from GPS speed",covered)
        return listOf(length,"Ride  ${duration(elapsed)}  ·  Moving  ${duration(moving)}",
            "Black screen  ${duration(dimTime)}",battery,"",accuracy,
            "GPS coverage  ${duration(tracked)}","$weak interruptions  ·  $changes route changes",
            "","Estimates exclude gaps in GPS speed. Battery is for the entire phone.").joinToString("\n")
    }
}
fun MainActivity.lastReport(){
    AlertDialog.Builder(this).setTitle("Last ride")
        .setMessage(prefs.getString("report","End guidance to see GPS coverage, motion, black screen time and battery change here."))
        .setPositiveButton("Done",null)
        .setNeutralButton("Clear"){_,_->prefs.edit().remove("report").apply()}.show()
}

fun Guidance.afterTurn():Cue? {
    val current=cue ?: return null
    if(ride.route.track || ahead>420 || current.type in 4..6)return null
    val i=ride.route.cues.indexOf(current)
    if(i<0)return null
    return ride.route.cues.getOrNull(i+1)?.takeIf{it.at-current.at in 4.0..260.0}
}
fun Note.group()=when(kind) {
    "red","spot","speed","gate"->"cameras"
    "school","grounds","rail"->"crossings"
    "stop","give_way"->"junctions"
    "bend","advice"->"bends"
    else->"limits"
}
val voiceCategories=listOf("turns" to "Turn instructions","cameras" to "Camera sites and sections",
    "crossings" to "School areas and rail crossings","junctions" to "Stop and give-way signs",
    "bends" to "Bends and advisory speeds","limits" to "Speed limit changes",
    "events" to "Road reports and weather")
fun MainActivity.speechOptions(){
    val enabled=voiceCategories.map{prefs.getBoolean("say_"+it.first,true)}.toBooleanArray()
    AlertDialog.Builder(this).setTitle("Spoken guidance")
        .setMultiChoiceItems(voiceCategories.map{it.second}.toTypedArray(),enabled){_,i,b->enabled[i]=b}
        .setPositiveButton("Apply"){_,_->
            val edit=prefs.edit()
            voiceCategories.forEachIndexed{i,v->edit.putBoolean("say_"+v.first,enabled[i])}
            edit.apply()
        }.setNegativeButton("Cancel",null).show()
}
