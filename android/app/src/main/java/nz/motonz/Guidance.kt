package nz.motonz

import kotlin.math.roundToInt

data class NavFix(val here: Geo, val time: Long, val accuracy: Float, val speed: Int?)
data class Guidance(
    val ride: Ride, val distance: Double, val cue: Cue? = null,
    val speed: Int? = null, val status: String = "Waiting for GPS", val zone:ZoneReadout?=null
) {
    val ahead get() = ((cue?.at ?: distance) - distance).coerceAtLeast(0.0)
    val left get() = ride.route.length - distance
}

// Repeated fixes, a minimum observation time and a cooldown protect against GPS jumps.
class DetourGate {
    private var began = -1L
    private var misses = 0
    private var next = 0L
    private var serial = 0L
    private var pending: Long? = null
    fun reset() {
        began = -1L
        misses = 0
        pending = null
    }
    fun miss(now: Long): Long? {
        if (began < 0) began = now
        misses++
        if (misses < 3 || now - began < 5000 || pending != null || now < next) return null
        next = now + 45000
        return (++serial).also { pending = it }
    }
    fun accept(token: Long): Boolean {
        if (pending != token) return false
        pending = null
        return true
    }
}

class Announcer {
    private var last = ""
    fun reset() { last = "" }
    fun prompt(state: Guidance): String? {
        val cue = state.cue ?: return null
        val mps=(state.speed ?: 0)/3.6
        if (state.distance > cue.at + 4 || state.ahead > maxOf(300.0,mps*17)) return null
        val near = state.ahead <= maxOf(50.0,mps*4)
        val key = "${state.ride.id}:${cue.at}:$near"
        if (last == key || !near && last == "${state.ride.id}:${cue.at}:true") return null
        last = key
        val follow=state.afterTurn()?.takeIf{it.at-cue.at<=150}
        val then=if(follow==null || !near)"" else ". Then in ${(follow.at-cue.at).roundToInt()} metres, ${follow.text}"
        return if (near) cue.text+then else "In ${state.ahead.roundToInt()} metres. " + cue.text
    }
}

class Navigator(initial: Ride, at: Double, private val automatic: Boolean) {
    private val timer=ZoneClock()
    private var progress = Progress(initial.route, at)
    var acquired=false
        private set
    var approaching=false
        private set
    val canConnect get() = !acquired && !approaching && latest!=null && !state.ride.route.track
    private val resumeAt=at

    fun approachFrom(now:Long):Geo? {
        val fix=latest ?: return null
        if(acquired || approaching || state.ride.route.track || !reliable(now-fix.time,fix.accuracy))return null
        approaching=true
        gate.reset()
        state=state.copy(status="Connecting to your route…")
        return fix.here
    }

    fun approached(connected:Route?,now:Long):Boolean {
        if(!approaching)return false
        approaching=false
        val fix=latest ?: return false
        if(acquired || !reliable(now-fix.time,fix.accuracy))return false
        val at=connected?.match(fix.here.relativeTo(connected.origin),0.0,150.0)
        if(connected==null || at==null || connected.end.distance(state.ride.route.end)>100) {
            state=state.copy(status="No connection found · Try closer to a mapped road")
            return false
        }
        progress=Progress(connected,at)
        acquired=true
        val changed=Ride(state.ride.title,connected,options=state.ride.options)
        state=Guidance(changed,at,connected.next(at),fix.speed,"Connected")
        return true
    }
    private val gate = DetourGate()
    private var latest: NavFix? = null
    private var lastTime = -1L
    var state = Guidance(initial,at)
        private set

    fun pause(reason: String) {
        timer.reset()
        latest = null
        gate.reset()
        progress.interrupt()
        state = Guidance(state.ride,progress.distance,status=reason)
    }

    fun update(fix: NavFix, now: Long): Long? {
        if (fix.time <= lastTime) return null
        if (lastTime >= 0 && fix.time - lastTime > 6000) pause("Reacquiring GPS")
        lastTime = fix.time
        if (!reliable(now - fix.time,fix.accuracy)) {
            pause("Waiting for accurate GPS")
            return null
        }
        latest = fix
        val point=fix.here.relativeTo(progress.route.origin)
        if(!acquired && resumeAt>0) {
            progress.route.match(point,resumeAt,1200.0)?.let { progress=Progress(progress.route,it) }
        }
        val cue = progress.update(point,fix.time)
        if (cue == null) {
            timer.reset()
            val token = if (automatic && !approaching) gate.miss(fix.time) else null
            state = Guidance(state.ride,progress.distance,status=when {
                approaching -> "Connecting to your route…"
                !acquired && !automatic -> {
                    val metres=fix.here.distance(progress.route.geo(resumeAt)).roundToInt()
                    val gap=if(metres<1000)"$metres m" else "${metres/1000} km"
                    "$gap from " + if(resumeAt>0)"resume point" else "route start"
                }
                token != null -> "Finding another route…"
                automatic -> "Off route · Guidance paused"
                else -> "Off route · Stop to replan"
            })
            return token
        }
        gate.reset()
        acquired=true
        approaching=false
        val zone=timer.fix(progress.route,progress.route.roadNotes?.sections.orEmpty(),progress.distance,fix.time)
        state = Guidance(state.ride,progress.distance,cue,fix.speed,"On route",zone)
        return null
    }

    fun replace(token: Long, route: Route?, now: Long): Boolean {
        if (!gate.accept(token)) return false
        val fix = latest ?: return false
        if (!reliable(now - fix.time,fix.accuracy)) {
            pause("Waiting for accurate GPS")
            return false
        }
        val target = state.ride.route.end
        val close = route?.end?.relativeTo(target)?.let { kotlin.math.hypot(it.x,it.y) < 100 } == true
        val matched = if (close)
            route.match(fix.here.relativeTo(route.origin),0.0,1000.0) else null
        if (matched == null || route == null) {
            state = state.copy(status = "Reroute unavailable · Guidance paused")
            return false
        }
        val ride = Ride(state.ride.title,route,options=state.ride.options)
        acquired=true
        progress = Progress(route,matched)
        gate.reset()
        state = Guidance(ride,matched,route.next(matched),fix.speed,"Route updated")
        return true
    }
}

class Alerts(val enabled:(String)->Boolean={true}) {
    private val spoken=mutableSetOf<String>()
    private var lastAlert=-60000L
    fun next(s:Guidance,b:Brief?,wall:Long,elapsed:Long):String? {
        if(b==null || b.route!==s.ride.route || s.cue==null || s.ahead<=110 || elapsed-lastAlert<9000)return null
        fun once(key:String,text:String):String? {
            if(!spoken.add(s.ride.id+key))return null
            lastAlert=elapsed
            return text
        }
        if(enabled("cameras"))s.zone?.let { z->
            val msg=when(z.phase){
                Phase.APPROACH->"Average speed section ahead."
                Phase.INSIDE->"In an average speed section. Check posted limits."
                Phase.EXIT->"End of average speed section."
            }
            once("zone${z.section.start}-${z.phase}",msg)?.let{return it}
        }
        val notes=b.route.roadNotes
        for(n in notes?.upcoming(s.distance).orEmpty()) {
            if(!enabled(n.group()))continue
            once("sign${n.at}-${n.kind}","${n.title} ahead.")?.let{return it}
        }
        if(notes==null && enabled("cameras"))b.camera(s.distance)?.let { d->
            once("camera$d","Mapped speed camera nearby.")?.let{return it}
        }
        if(!enabled("events"))return null
        b.event(s.distance,wall)?.let { e->
            once("road${e.at}","Road event reported nearby. Check signs.")?.let{return it}
        }
        b.warning(s.distance,wall)?.let { w->
            val msg=if((w.gust ?: 0)>=60)"Forecast wind gusts of ${w.gust} kilometres per hour nearby." else "High chance of rain nearby."
            once("weather${w.at}:${w.hour}",msg)?.let{return it}
        }
        return null
    }
}

class GlanceControl {
    private var quietSince:Long?=null
    private var dark=false
    fun reset(){quietSince=null;dark=false}
    fun dim(now:Long,enabled:Boolean,s:Guidance,alert:Boolean):Boolean {
        if(!enabled || alert || s.cue==null || s.ride.route.track || s.ahead<=650 || (s.speed ?: 0)<8) {
            quietSince=null
            dark=false
        } else if(s.ahead>=850) {
            if(quietSince==null)quietSince=now
            if(now-checkNotNull(quietSince)>=18000)dark=true
        } else if(!dark)quietSince=null
        return dark
    }
}
