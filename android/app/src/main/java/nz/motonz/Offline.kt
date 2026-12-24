package nz.motonz

import java.util.PriorityQueue
import org.json.*
import kotlin.math.*

private data class Snap(val road:Road,val i:Int,val t:Double,val at:Geo) {
    fun split():Pair<List<Road>,List<Road>> {
        val first=road.copy(b=-1,points=road.points.take(i)+at)
        val last=road.copy(a=-2,points=listOf(at)+road.points.drop(i))
        val exits=mutableListOf<Road>()
        val entries=mutableListOf<Road>()
        if(road.flags and 1!=0){ exits.add(last); entries.add(first) }
        if(road.flags and 2!=0){ exits.add(first.reverse()); entries.add(last.reverse()) }
        return exits to entries
    }
}
fun Atlas.nearestRoad(q:Geo,o:Options,radius:Double)=snap(q,o,radius,true).at
private fun Atlas.snap(q:Geo,o:Options,radius:Double=95.0,place:Boolean=false):Snap {
    var error=radius
    var best:Snap?=null
    for(key in q.tiles(error)) for(r in cell(key).roads) {
        if(place && r.kind in listOf(0,5))continue
        if(r.flags and 3==0 || o.sealed && r.flags and 4!=0)continue
        var a=r.points.first().relativeTo(q)
        for(i in 1..r.points.lastIndex) {
            val b=r.points[i].relativeTo(q)
            val x=b.x-a.x
            val y=b.y-a.y
            val t=(-(a.x*x+a.y*y)/max(0.00001,x*x+y*y)).coerceIn(0.0,1.0)
            val p=Point(a.x+x*t,a.y+y*t)
            val d=hypot(p.x,p.y)
            if(d<error){ error=d; best=Snap(r,i,t,p.geo(q)) }
            a=b
        }
    }
    return requireNotNull(best) { "No mapped road nearby" }
}

private class Step(val road:Road,val total:Double,val rank:Double,val previous:Step?)
private data class Key(val node:Long,val road:Long)
fun Atlas.path(start:Geo,end:Geo,o:Options,deadline:Long=Long.MAX_VALUE,used:UsedRoads?=null):List<Road> {
    val s=snap(start,o)
    val e=snap(end,o)
    require(s.at.distance(start)<35)
    if(s.road==e.road) {
        val forward=s.i+s.t<e.i+e.t
        if(s.road.flags and (if(forward) 1 else 2)!=0) {
            val line=listOf(s.at)+s.road.points.subList(min(s.i,e.i),max(s.i,e.i)).let { if(forward)it else it.reversed() }+e.at
            return listOf(s.road.copy(points=line))
        }
    }
    val queue=PriorityQueue<Step>(compareBy { it.rank })
    val seen=HashMap<Key,Double>()
    val entries=e.split().second
    fun push(r:Road,prev:Step?) {
        val reuse=if(used!=null && r.length>12 && used.contains(r.points[r.points.size/2]))1.72 else 1.0
        val cost=(prev?.total ?: 0.0)+r.cost(o)*reuse
        val key=Key(r.b,r.id)
        if((seen[key] ?: Double.MAX_VALUE)<=cost)return
        seen[key]=cost
        queue.add(Step(r,cost,cost+r.points.last().distance(e.at)*1.65,prev))
    }
    s.split().first.forEach { push(it,null) }
    while(queue.isNotEmpty() && seen.size<95000) {
        if(Thread.currentThread().isInterrupted)throw InterruptedException()
        check(System.nanoTime()<deadline) { "Search budget exhausted" }
        val p=queue.remove()
        val r=p.road
        if(p.total!=seen[Key(r.b,r.id)])continue
        if(r.b<0) return generateSequence(p){it.previous}.map { it.road }.toList().asReversed()
        for(t in entries) if(t.a==r.b && allowed(r,t)) push(t,p)
        for(t in cell(r.points.last().tile()).edges[r.b].orEmpty()) {
            if(o.sealed && t.flags and 4!=0)continue
            if(allowed(r,t))push(t,p)
        }
    }
    error("No local route within search limit")
}
fun encodeLine(line:List<Geo>):String=buildString {
    var y=0
    var x=0
    fun delta(value:Int) {
        var n=(value shl 1) xor (value shr 31)
        while(n>=32) { append(((n and 31)+95).toChar()); n=n ushr 5 }
        append((n+63).toChar())
    }
    for(p in line) {
        val a=(p.lat*1e6).roundToInt()
        val b=(p.lon*1e6).roundToInt()
        delta(a-y); delta(b-x); y=a; x=b
    }
}
fun leg(roads:List<Road>):JSONObject {
    val line=mutableListOf(roads.first().points.first())
    val turns=JSONArray()
    val limits=JSONArray()
    var time=0.0
    fun cue(text:String,type:Int) {
        turns.put(JSONObject().put("instruction",text).put("type",type).put("begin_shape_index",line.lastIndex))
    }
    cue("Start",1)
    var prev:Road?=null
    for(r in roads) {
        if(r.length<0.05) continue
        val before=prev
        if(before!=null) {
            val at=line.last()
            val a=line.asReversed().firstOrNull { it.distance(at)>4 }?.relativeTo(at)
            val b=(r.points.firstOrNull {it.distance(at)>4} ?: r.points.last()).relativeTo(at)
            val angle=if(a==null) 0.0 else Math.toDegrees(atan2(a.y*b.x-a.x*b.y,-a.x*b.x-a.y*b.y))
            val circle=r.flags and 8!=0
            val afterCircle=before.flags and 8!=0
            val dest=if(r.name.isBlank()) "" else " onto "+r.name
            when {
                circle && !afterCircle -> cue("Enter the roundabout",26)
                afterCircle && !circle -> cue("Exit the roundabout$dest",27)
                !circle && before.id!=r.id && abs(angle)>32 -> if(angle>0)cue("Turn right$dest",10) else cue("Turn left$dest",15)
                !circle && before.name!=r.name && r.name.isNotBlank() -> cue("Continue$dest",8)
            }
        }
        if(before?.limit!=r.limit)limits.put(JSONArray().put(line.lastIndex).put(r.limit))
        time+=r.length*3.6/(if(r.limit>0) r.limit*0.78 else if(r.kind<=4)65.0 else 35.0)
        line.addAll(r.points.drop(1))
        prev=r
    }
    cue("Arrive at destination",4)
    return JSONObject().put("shape",encodeLine(line)).put("maneuvers",turns).put("limits",limits)
        .put("summary",JSONObject().put("time",time))
}
