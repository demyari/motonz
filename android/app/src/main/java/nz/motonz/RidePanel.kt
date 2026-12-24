package nz.motonz

import android.view.*
import android.widget.*
import android.os.SystemClock
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.*

private val night=0xff0b151c.toInt()
private val panel=0xff192932.toInt()
private val orange=0xffff8557.toInt()
private val frost=0xffb8ced6.toInt()
private val gold=0xffffcf73.toInt()
private fun metres(d:Double)=if(d>=1000)String.format(java.util.Locale.US,"%.1f km",d/1000) else "${max(0,d.roundToInt())} m"

fun ZoneReadout.label():String {
    val avg=average?.let{String.format(java.util.Locale.US,"%.1f km/h",it)} ?: if(timed)"Measuring…" else "Unavailable"
    return when(phase) {
        Phase.APPROACH->"Average speed section in ${metres(metres)}  ·  ${section.limitText}"
        Phase.INSIDE->"Est. avg $avg  ·  ${metres(metres)} left\n${section.site.name}  ·  ${section.limitText}"
        Phase.EXIT->"Section ended  ·  Est. avg $avg"
    }
}

fun Brief.summary(offset:Double,now:Long):String=buildString {
    val sites=cameras?.filter{it>=offset}
    append(when {
        sites==null -> "Checking the offline camera map…"
        sites.isEmpty() -> "No camera sites matched in the NZ pack"
        else -> "${sites.size} mapped camera site${if(sites.size==1)"" else "s"} · First in ${metres(sites.first()-offset)}"
    })
    route.roadNotes?.let { notes->
        for(z in notes.sections.filter{it.end>=offset}) {
            append("\n\nAverage speed  ·  ${z.site.name}\n${metres(z.length)}  ·  ${z.limitText}")
        }
        val count=notes.signs.count{!it.camera && it.at>=offset}
        if(count>0)append("\n$count road advisories")
    }
    if(online) {
        val skies=forecast(now)
        append("\n\n")
        append(when {
            weatherAt==0L -> "Checking the forecast…"
            skies.isNullOrEmpty() -> "Forecast unavailable"
            else -> skies.joinToString("\n") {
                val where=when {
                    it.at<=offset -> "Start"
                    it.at>=route.length -> "Finish"
                    else -> metres(it.at-offset)
                }
                "$where · ${forecastTime(it.hour)}\n${it.line()}"
            }
        })
        val reports=traffic(now)
        append("\n\n")
        append(when {
            eventsAt==0L -> "Checking NZTA reports…"
            reports==null -> "NZTA feed unavailable"
            reports.isEmpty() -> "No nearby active reports returned by NZTA"
            else -> reports.take(5).joinToString("\n") { "NZTA · ${metres(it.at-offset)} · ${it.text}" }
        })
    }
}

class RidePanel(val host:MainActivity,val ride:Ride,val end:()->Unit):LinearLayout(host) {
    private val prefs=host.prefs
    private val trace=RideView(host,ride.route).apply{mode=prefs.getInt("mode",1)}
    private val glance=GlanceControl()
    private var auto=prefs.getBoolean("auto",true)
    private var dim=false
    private var testUntil=0L
    private fun dismissBlack(){
        testUntil=0L
        glance.reset()
        RideSession.publish()
    }
    private val restore=Runnable{dismissBlack()}
    private val black=host.stack().apply {
        setBackgroundColor(android.graphics.Color.BLACK)
        contentDescription="Restore ride map"
        setOnClickListener{dismissBlack()}
        gravity=Gravity.CENTER
    }
    private fun line(size:Int,weight:Float,lines:Int=1)=host.type("",size,android.graphics.Color.WHITE,true).apply{
        gravity=Gravity.CENTER;maxLines=lines
        ellipsize=android.text.TextUtils.TruncateAt.END
        setAutoSizeTextTypeUniformWithConfiguration(11,size,1,android.util.TypedValue.COMPLEX_UNIT_SP)
        black.put(this,-1,0,weight)
    }
    private val quietSpeed=line(84,3.1f)
    private val quietLimit=line(20,1f)
    private val quietTurn=line(40,1.65f)
    private val quietName=line(24,1.8f,2)
    private val quietAvg=line(19,1.6f,2)
    private val quietEta=line(18,1.2f)
    private val hint=line(13,.8f).apply { text="Tap to restore map" }
    private val zonePanel=host.type("",17,paper,true).apply{
        pad(10,8);background=host.surface(0xff123b3b.toInt(),12)
        visibility=GONE
    }
    private val heading=host.type("",12,frost,true).clipText().apply { letterSpacing=.08f }
    private val arrow=host.type("",43,night,true).apply{gravity=Gravity.CENTER;background=host.surface(orange,18)}
    private val distance=host.type("",38,paper,true).clipText()
    private val instruction=host.type("",22,paper,true).apply {
        maxLines=3;ellipsize=android.text.TextUtils.TruncateAt.END
        setAutoSizeTextTypeUniformWithConfiguration(14,23,1,android.util.TypedValue.COMPLEX_UNIT_SP)
    }
    private val following=host.type("",15,0xff92e2de.toInt(),true).apply{maxLines=2}
    private val weather=host.type("",14,frost,true).clipText()
    private val alert=host.type("",16,night,true).apply {
        pad(10,7);maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END
        background=host.surface(gold,12)
    }
    private val speed=host.type("",26,paper,true).clipText()
    private val limit=host.type("",16,night,true).apply{
        gravity=Gravity.CENTER
        background=host.surface(paper,32).apply{setStroke(host.u(4),0xffeb4137.toInt())}
        contentDescription="Mapped speed limit"
    }
    private val arrival=host.type("",17,paper,true).clipText().apply{gravity=Gravity.END}
    private val remaining=host.type("",14,frost,true).clipText().apply{gravity=Gravity.END}
    private val progress=ProgressBar(host,null,android.R.attr.progressBarStyleHorizontal).apply {
        max=1000;progressTintList=android.content.res.ColorStateList.valueOf(orange)
    }
    private val connect=host.cta("Route to start",shade=fire){ RideSession.connect?.invoke() }
    private val dimButton=host.type("",15,paper,true).apply {
        gravity=Gravity.CENTER;background=host.surface(panel,15)
        tap {
            android.app.AlertDialog.Builder(host).setTitle("Ride display")
                .setItems(arrayOf("Auto dim · Black screen","Stay lit","Preview black screen")){_,choice->
                    if(choice==2){
                        testUntil=SystemClock.elapsedRealtime()+12000
                        removeCallbacks(restore);postDelayed(restore,12000)
                    }else {
                        auto=choice==0
                        prefs.edit().putBoolean("auto",auto).apply()
                    }
                    RideSession.publish()
                }.show()
        }
    }
    private val mode=host.type("",15,paper,true).apply {
        gravity=Gravity.CENTER;background=host.surface(panel,15)
        tap {
            when {
                trace.mode==0->{trace.mode=prefs.getInt("mode",1).coerceIn(1,5);trace.high=false}
                !trace.high->trace.high=true
                else->trace.mode=0
            }
            updateButtons()
        }
    }
    private val ending=host.type("End ride",15,orange,true).apply {
        gravity=Gravity.CENTER;background=host.surface(panel,15);tap(end)
    }
    private fun updateButtons() {
        dimButton.text=if(auto)"Auto dim" else "Stay lit"
        dimButton.setTextColor(if(auto)orange else frost)
        mode.text=if(trace.mode==0)"Chase" else if(trace.high)"2D view" else "Aerial"
    }
    private val header=host.stack().apply {
        put(host.stack(true).apply {
            put(arrow,64,64)
            put(host.stack().apply { put(heading);put(distance,top=2) },0,-2,1f,left=13)
        })
        put(instruction,h=64,top=4)
        put(following,top=3)
        put(zonePanel,top=5)
        put(alert,top=5)
        put(connect,top=5)
        put(weather,top=7)
    }
    private val footer=host.stack().apply {
        put(progress,h=6)
        put(host.stack(true).apply {
            put(limit,45,45)
            put(host.stack().apply {put(speed);put(host.type("KM/H",11,frost,true))},0,-2,.85f,left=10)
            put(host.stack().apply {put(arrival);put(remaining,top=3)},0,-2,2f)
        },top=6)
        put(host.stack(true).apply {
            put(dimButton,0,49,1.1f);put(mode,0,49,1f,left=7);put(ending,0,49,1f,left=7)
        },top=9)
    }
    private val map=FrameLayout(host).apply {
        background=host.surface(panel,20);clipToOutline=true
        layer(trace,Gravity.CENTER,-1,-1)

    }
    private val dash=host.stack()
    private val scroll=ScrollView(host).apply{addView(dash);isVerticalScrollBarEnabled=false}
    private var wide:Boolean?=null
    init { setBackgroundColor(night);pad(0,9);updateButtons() }
    override fun onMeasure(w:Int,h:Int) {
        val side=MeasureSpec.getSize(w)>MeasureSpec.getSize(h) && MeasureSpec.getSize(w)>=host.u(540)
        if(wide!=side) {
            wide=side
            removeAllViews()
            dash.removeAllViews()
            orientation=if(side)HORIZONTAL else VERTICAL
            if(side) {
                dash.put(header);dash.put(footer,top=10)
                put(scroll,0,-1,1.1f);put(map,0,-1,1f,left=12)
            } else {
                dash.put(header)
                put(scroll)
                put(map,-1,0,1f,top=5)
                put(footer,top=7)
            }
        }
        if(dim) {
            if(black.parent==null)put(black,-1,-1)
            for(i in 0 until childCount)getChildAt(i).visibility=if(getChildAt(i)===black)VISIBLE else GONE
            super.onMeasure(w,h)
            return
        }
        if(!side) {
            val maxHeader=(MeasureSpec.getSize(h)-paddingTop-paddingBottom-host.u(173)).coerceAtLeast(host.u(100))
            val measure=MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(w),MeasureSpec.EXACTLY)
            scroll.measure(measure,MeasureSpec.makeMeasureSpec(maxHeader,MeasureSpec.AT_MOST))
            scroll.layoutParams.height=scroll.measuredHeight
        }
        super.onMeasure(w,h)
    }
    fun bind(s:Guidance) {
        val now=System.currentTimeMillis()
        val live=s.cue!=null
        val nav=RideSession.navigator
        val b=RoadBrief.current?.takeIf{it.route===ride.route}
        val notes=ride.route.roadNotes
        val notices=if(live)notes?.upcoming(s.distance).orEmpty() else emptyList()
        val camera=if(live && notes==null)b?.camera(s.distance) else null
        val event=if(live)b?.event(s.distance,now) else null
        val warning=if(live)b?.warning(s.distance,now) else null
        val sky=b?.local(s.distance,now)
        val next=ride.route.limit(s.distance)?.takeIf{live}
        val z=s.zone
        val second=s.afterTurn()
        following.visibility=if(second!=null)VISIBLE else GONE
        following.text=if(second!=null)"Then ${metres(second.at-s.cue!!.at)} · ${second.text}" else ""
        val zoneText=z?.label()
        zonePanel.visibility=if(z==null)GONE else VISIBLE
        zonePanel.text=zoneText
        zonePanel.setTextColor(if(z!=null && z.section.site.limit>0 && (z.average ?: 0.0)>z.section.site.limit)gold else paper)
        val cautions=listOfNotNull(
            camera?.let{"Mapped camera · ${metres(it-s.distance)}"},
            event?.let{"NZTA · ${metres(it.at-s.distance)} · ${it.text}"}
        )+notices.sortedByDescending{it.camera || it.kind=="rail"}.take(2).map{"${it.title} · ${metres(it.at-s.distance)}"}+listOfNotNull(warning?.warning)
        alert.visibility=if(cautions.isEmpty())GONE else VISIBLE
        alert.text=cautions.joinToString("\n")
        val clock=SystemClock.elapsedRealtime()
        val wakeZone=z!=null && (z.phase!=Phase.INSIDE || z.metres<400 || z.section.length-z.metres<250)
        val dark=clock<testUntil || glance.dim(clock,auto,s,cautions.isNotEmpty() || wakeZone)
        if(dim!=dark) {
            dim=dark
            host.window.attributes=host.window.attributes.apply { screenBrightness=if(dim).12f else -1f }
            host.rideBackground(dim)
            setBackgroundColor(if(dim)android.graphics.Color.BLACK else night)
            trace.sleep(dim)
            black.visibility=if(dim)VISIBLE else GONE
            for(i in 0 until childCount)if(getChildAt(i)!==black)getChildAt(i).visibility=if(dim)GONE else VISIBLE
            requestLayout()
        }
        updateButtons()
        if(!dim)trace.live(if(live)s.distance else null,s.speed)
        heading.text=when {
            !live -> "GUIDANCE PAUSED"
            s.left<=8 -> "DESTINATION"
            ride.route.track -> "TRACK REMAINING"
            else -> "NEXT MANOEUVRE"
        }
        distance.text=when {
            !live -> if(s.status.contains("GPS") || s.status.contains("Location"))"GPS" else "Off route"
            s.left<=8 -> "Arriving"
            s.ahead<=5 -> "Now"
            else -> metres(s.ahead)
        }
        arrow.text=when {
            !live -> "…"
            s.left<=8 -> "✓"
            ride.route.track -> "↑"
            else -> when(s.cue?.type){
                9 -> "↗"
                10,11 -> "→"
                14,15 -> "←"
                16 -> "↖"
                12,13 -> "↶"
                26,27 -> "↻"
                4,5,6 -> "⚑"
                else -> "↑"
            }
        }
        instruction.text=when {
            !live -> s.status
            ride.route.track && s.left>8 -> "Follow GPX track"
            else -> s.cue?.text
        }
        val canJoin=!live && nav?.canConnect==true
        connect.visibility=if(canJoin)VISIBLE else GONE
        if(canJoin){
            val title=if(s.distance==0.0)"Route to start" else "Replan remaining stops"
            (connect.getChildAt(0) as TextView).text=title
            connect.contentDescription=title
        }
        weather.text=when {
            sky!=null -> "Forecast · ${sky.line()}"
            b?.online!=true -> "Offline map  ·  ${ride.title}"
            b.weatherAt==0L -> "Checking forecast…"
            else -> "Forecast unavailable"
        }
        speed.text=s.speed?.toString() ?: "—"
        speed.setTextColor(if(next!=null && (s.speed ?: 0)>next)gold else paper)
        limit.visibility=if(next!=null)VISIBLE else GONE
        limit.text=next?.toString()
        val seconds=(ride.route.eta(ride.route.length)-ride.route.eta(s.distance)).roundToLong()
        arrival.text=if(live && seconds>0) "ETA "+Instant.ofEpochMilli(now).plusSeconds(seconds)
            .atZone(ZoneId.of("Pacific/Auckland")).format(DateTimeFormatter.ofPattern("HH:mm")) else ride.title
        remaining.text=metres(s.left)+" left"+if(live && seconds>0)"  ·  ${ceil(seconds/60.0).toInt()} min" else ""
        if(dim) {
            quietSpeed.text="${speed.text} km/h"
            quietLimit.text=next?.let{"Mapped limit  $it km/h"} ?: "Check posted limit"
            quietTurn.text="${arrow.text}   ${distance.text}"
            quietName.text=instruction.text
            quietAvg.visibility=if(zoneText==null)GONE else VISIBLE
            quietAvg.text=zoneText
            quietEta.text="${arrival.text}   ·   ${remaining.text}"
        }
        progress.progress=(s.distance*1000/ride.route.length).roundToInt()
    }
}
