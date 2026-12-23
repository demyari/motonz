package nz.motonz

import kotlin.math.*
import org.json.*

fun Geo.distance(other: Geo) = relativeTo(other).let { hypot(it.x,it.y) }
fun Point.geo(base: Geo): Geo {
    val lat = base.lat - y / 111195
    return Geo(lat, base.lon + x / (111195 * cos(Math.toRadians((lat+base.lat)/2))))
}
fun Route.geo(m: Double) = point(m).geo(origin)
data class Stop(val geo: Geo, val title: String, val grade: Int = 0)
data class Stage(val end: Double, val seconds: Double, val stop: Stop)
data class Limit(val at: Double, val speed: Int)
enum class Style(val title: String) { DIRECT("Direct"), SCENIC("Scenic"), TWISTY("Twisty"), TECHNICAL("Technical") }
fun Route.remaining(at: Double) = stages.dropLast(1).filter { it.end > at + 4 }.map { it.stop }
fun Route.eta(at: Double): Double {
    var prev = 0.0
    var total = 0.0
    for (s in stages) {
        total += s.seconds*((at-prev)/(s.end-prev)).coerceIn(0.0,1.0)
        prev=s.end
    }
    return total
}
fun Route.limit(at: Double): Int? {
    val hit = limits.binarySearchBy(at) { it.at }
    return limits.getOrNull(if (hit<0) -hit-2 else hit)?.speed?.takeIf { it in 1..110 }
}
fun Route.nearest(g: Geo, start: Double=0.0): Pair<Double,Double> {
    val q=g.relativeTo(origin)
    var best = Double.POSITIVE_INFINITY
    var where = start
    for (i in 1..points.lastIndex) {
        if (metres[i]<start) continue
        val a=points[i-1]
        val dx=points[i].x-a.x
        val dy=points[i].y-a.y
        val length=metres[i]-metres[i-1]
        if (length<=0) continue
        val minT=((start-metres[i-1])/length).coerceIn(0.0,1.0)
        val t=(((q.x-a.x)*dx+(q.y-a.y)*dy)/(dx*dx+dy*dy)).coerceIn(minT,1.0)
        val error=(a.x+dx*t-q.x).pow(2)+(a.y+dy*t-q.y).pow(2)
        if(error<best) { where=metres[i-1]+length*t; best=error }
    }
    return where to sqrt(best)
}

fun joinLegs(json: String, legs: JSONArray, stops: JSONArray?,track:Boolean=false): Route {
    require(legs.length() in 1..32)
    val points=ArrayList<Point>()
    val m=ArrayList<Double>()
    val turns=ArrayList<Cue>()
    val stages=ArrayList<Stage>()
    val limits=ArrayList<Limit>()
    var base:Geo?=null
    for(i in 0 until legs.length()) {
        val leg=legs.getJSONObject(i)
        val piece=Route.parseLeg(json,leg)
        if (base==null) base=piece.origin
        val start=m.lastOrNull() ?: 0.0
        if(i>0) require(stages.last().stop.geo.distance(piece.origin)<15)
        for(j in (if(i==0) 0 else 1)..piece.points.lastIndex) {
            points.add(piece.points[j].geo(piece.origin).relativeTo(base))
            m.add(start+piece.metres[j])
        }
        val meta=stops?.optJSONObject(i)
        val title=meta?.optString("title") ?: "Stop ${i+1}"
        val grade=meta?.optInt("grade") ?: 0
        val stop=Stop(piece.end,title,grade)
        val seconds=leg.optJSONObject("summary")?.optDouble("time",0.0) ?: 0.0
        require(seconds.isFinite() && seconds>=0)
        stages.add(Stage(m.last(),seconds,stop))
        for(cue in piece.cues.dropLast(1)) turns.add(cue.copy(at=cue.at+start))
        val arrival=if(i==legs.length()-1) piece.cues.last().text
            else if(grade>0) "Fuel stop · $title · $grade RON" else "Via $title"
        turns.add(Cue(m.last(),arrival,piece.cues.last().type))
        val speeds=leg.optJSONArray("limits")
        for(j in 0 until (speeds?.length() ?: 0)) {
            val item=speeds!!.getJSONArray(j)
            limits.add(Limit(start+piece.metres[item.getInt(0)],item.getInt(1)))
        }
    }
    return Route(json,requireNotNull(base),stages.last().stop.geo,points,m.toDoubleArray(),turns,stages,limits,track)
}
fun taggedTrip(trip:JSONObject,via:List<Stop>):Route {
    require(trip.getJSONArray("legs").length()==via.size+1)
    val data=JSONArray()
    via.forEach { data.put(JSONObject().put("title",it.title).put("grade",it.grade)) }
    return Route.parse(JSONObject().put("trip",trip).put("stops",data).toString()).also { route ->
        via.forEachIndexed { i,s -> require(s.geo.distance(route.stages[i].stop.geo)<if(s.grade>0) 65 else 250) }
    }
}

fun Route.bendCount():Int {
    var total=0
    var at=60.0
    while(at<length-60) {
        val a=point(at-60)
        val b=point(at)
        val c=point(at+60)
        val diff=atan2(c.y-b.y,c.x-b.x)-atan2(b.y-a.y,b.x-a.x)
        if(cos(diff)<0.88)total++
        at+=60
    }
    return total
}

// Keep the planned route intact, including fuel grades and featured roads.
fun Route.withApproach(approach:Route):Route {
    require(!track && !approach.track && approach.end.distance(origin)<15)
    val legs=JSONArray()
    for(r in listOf(approach,this)) {
        val source=JSONObject(r.source).getJSONObject("trip").getJSONArray("legs")
        for(i in 0 until source.length()) legs.put(source.getJSONObject(i))
    }
    val via=approach.remaining(0.0)+Stop(origin,"Route start")+stages.dropLast(1).map{it.stop}
    return taggedTrip(JSONObject().put("status",0).put("legs",legs),via)
}
