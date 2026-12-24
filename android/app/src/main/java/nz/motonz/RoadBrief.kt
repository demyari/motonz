package nz.motonz

import org.json.*
import kotlin.math.*
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

data class Outlook(val at:Double,val temp:Int?,val rain:Int?,val gust:Int?,val hour:Long) {
    fun line()=listOfNotNull(temp?.let{"$it°C"},rain?.let{"Rain $it%"},gust?.let{"Gusts $it km/h"}).joinToString("  ·  ")
    val warning get()=when {
        (gust ?: 0)>=60 -> "Forecast gusts $gust km/h"
        (rain ?: 0)>=70 -> "Rain chance $rain%"
        else -> null
    }
}

fun readOutlook(hourly:JSONObject,target:Long,d:Double):Outlook? {
    val times=hourly.getJSONArray("time")
    val i=(0 until times.length()).minByOrNull { abs(times.getLong(it)-target) } ?: return null
    if(abs(times.getLong(i)-target)>3600)return null
    fun n(key:String,range:IntRange)=hourly.optJSONArray(key)?.optDouble(i,Double.NaN)
        ?.takeIf { it.isFinite() }?.roundToInt()?.takeIf { it in range }
    return Outlook(d,n("temperature_2m",-80..65),n("precipitation_probability",0..100),
        n("wind_gusts_10m",0..500),times.getLong(i)).takeIf { it.line().isNotEmpty() }
}

data class Brief(val route:Route,val start:Double,val online:Boolean,
    val cameras:List<Double>?=null,val weather:List<Outlook>?=null,val events:List<Event>?=null,
    val weatherAt:Long=0,val eventsAt:Long=0) {
    fun forecast(now:Long)=weather?.takeIf { online && now-weatherAt in 0..1800000 }
    fun traffic(now:Long)=events?.takeIf { online && now-eventsAt in 0..900000 }?.filter { it.expires>now }
    fun camera(d:Double)=cameras?.firstOrNull { it-d in 0.0..550.0 }
    fun event(d:Double,now:Long)=traffic(now)?.firstOrNull { it.at-d in 0.0..900.0 }
    fun local(d:Double,now:Long)=forecast(now)?.minByOrNull{abs(it.at-d)}
    fun warning(d:Double,now:Long):Outlook? {
        val here=local(d,now)
        return here?.takeIf { it.warning!=null } ?: forecast(now)?.firstOrNull {
            it.at-d in 0.0..7000.0 && it.warning!=null
        }
    }
}

// One copy per route, shared by its overview and foreground service. Replies from
// a dismissed route cannot update a new ride. All state changes run on main.
object RoadBrief {
    private val pool=Executors.newFixedThreadPool(3)
    private val main=Handler(Looper.getMainLooper())
    private var serial=0
    private var cameraPending=false
    private var weatherDue=0L
    private var trafficDue=0L
    var current:Brief?=null
        private set
    var observer:(()->Unit)?=null
    fun clear() { serial++; current=null; observer=null }
    fun check(route:Route,at:Double,online:Boolean) {
        val old=current
        if(old==null || old.route!==route || old.online!=online || at+1000<old.start) {
            serial++
            current=Brief(route,at,online)
            cameraPending=false
            weatherDue=0
            trafficDue=0
        }
        val ticket=serial
        val now=System.currentTimeMillis()
        fun apply(update:(Brief)->Brief) {
            main.post {
                if(ticket==serial) {
                    current=current?.let(update)
                    observer?.invoke()
                }
            }
        }
        val atlas=Maps.atlas
        if(current?.cameras==null && !cameraPending && atlas!=null) {
            cameraPending=true
            pool.execute {
                val notes=route.roadNotes ?: route.notes(atlas.signIndex)
                route.roadNotes=notes
                apply { it.copy(cameras=notes.signs.filter{n->n.camera}.map{n->n.at}) }
            }
        }
        if(!online)return
        if(now>=weatherDue){
            weatherDue=now+900000
            pool.execute {
                val rows=runCatching { route.outlook(at,now/1000) }.getOrNull()
                apply {
                    if(rows==null)weatherDue=now+120000
                    if(rows==null && it.forecast(now)!=null)it else it.copy(weather=rows,weatherAt=now)
                }
            }
        }
        if(now>=trafficDue){
            trafficDue=now+600000
            pool.execute {
                val events=runCatching { Traffic.refresh(route,at) }.getOrNull()
                apply {
                    if(events==null)trafficDue=now+120000
                    if(events==null && it.traffic(now)!=null)it else it.copy(events=events,eventsAt=now)
                }
            }
        }
    }
}

// Keep both passes on an out-and-back ride, merging adjacent projections.
fun Route.cameraSites(sites:List<Geo>):List<Double> {
    val result=mutableListOf<Double>()
    for(g in sites) {
        if(g.distance(origin)>length+100)continue
        val q=g.relativeTo(origin)
        var last=Double.NEGATIVE_INFINITY
        var best=40.0
        for(i in 1..points.lastIndex) {
            val a=points[i-1];val b=points[i]
            val x=b.x-a.x;val y=b.y-a.y
            val t=(((q.x-a.x)*x+(q.y-a.y)*y)/max(1e-8,x*x+y*y)).coerceIn(0.0,1.0)
            val pos=metres[i-1]+t*(metres[i]-metres[i-1])
            val side=hypot(q.x-a.x-t*x,q.y-a.y-t*y)
            if(side>=40)continue
            if(pos-last>150) {
                result.add(pos)
                best=side
            } else if(side<best) {
                result[result.lastIndex]=pos
                best=side
            }
            last=pos
        }
    }
    return result.sorted().fold(mutableListOf<Double>()){acc,d->
        if(acc.isEmpty() || d-acc.last()>70)acc.add(d)
        acc
    }
}
