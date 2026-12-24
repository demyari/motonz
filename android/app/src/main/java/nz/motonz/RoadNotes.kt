package nz.motonz

import kotlin.math.*
import java.io.InputStream

data class Sign(val geo:Geo,val kind:String,val value:Int=0,val bearing:Int=-1)
data class Note(val at:Double,val kind:String,val value:Int=0) {
    val camera get()=kind in listOf("spot","speed","red","gate")
    val range get()=when(kind) {
        "stop","give_way"->160
        "rail","school","grounds"->300
        "limit"->250
        else->if(camera)550 else 210
    }
    val title get()=when(kind) {
        "stop"->"Stop sign"
        "give_way"->"Give way"
        "rail"->"Rail crossing"
        "school"->"School zone · Check signs"
        "grounds"->"School nearby · Check signs"
        "limit"->"Limit changes to $value km/h"
        "advice"->"Advisory $value km/h"
        "bend"->"Sharp bend"
        "red"->"Red light camera"
        "spot"->"Speed camera"
        "gate"->"Average speed camera"
        else->"Mapped camera"
    }
}
class RoadNotes(val signs:List<Note>,val sections:List<Section>) {
    val markers=(signs.filter{it.camera}.map{it.at to it.title}+
        sections.flatMap{ listOf(it.start to "Average starts",it.end to "Average ends") }).sortedBy{it.first}
    fun marker(d:Double)=markers.firstOrNull{it.first-d in 7.0..430.0}
    fun upcoming(d:Double):List<Note> {
        val i=signs.binarySearchBy(d){it.at}.let{if(it>=0)it else -it-1}
        val out=ArrayList<Note>()
        for(j in i..signs.lastIndex){
            val n=signs[j]
            if(n.at-d>550)break
            if(n.at-d<=n.range)out.add(n)
        }
        return out
    }
}

// Keep sign lookup proportional to route length, including on imported tracks.
// Query only nearby grid squares, then project onto the actual line in metres.
class SignIndex(val sites:List<Sign>){
    private fun cell(x:Double)=floor(x*250).toInt()
    private fun key(x:Int,y:Int)=x.toLong()*1000000+y
    private val cells=sites.groupBy {key(cell(it.geo.lat),cell(it.geo.lon))}
    companion object {
        fun read(input:InputStream):SignIndex=SignIndex(input.bufferedReader().useLines{lines->
            lines.map{line->
                val p=line.split('\t')
                Sign(Geo(p[0].toDouble(),p[1].toDouble()),p[2],p[3].toInt(),p[4].toInt())
            }.toList()
        })
    }
    fun match(route:Route):List<Note> = with(route) {
        val list=ArrayList<Note>()
        var g=origin
        for(i in 1..points.lastIndex){
            val a=points[i-1];val b=points[i]
            val h=b.geo(origin)
            val dy=b.y-a.y;val dx=b.x-a.x
            val den=dx*dx+dy*dy
            val prev=g;g=h
            if(den<.00001 || den>2500.0*2500.0)continue
            for(x in cell(min(prev.lat,h.lat)-.0005)..cell(max(prev.lat,h.lat)+.0005))
                for(y in cell(min(prev.lon,h.lon)-.0008)..cell(max(prev.lon,h.lon)+.0008)){
                    val local=cells[key(x,y)] ?: continue
                    for(s in local) {
                        val q=s.geo.relativeTo(origin)
                        val f=(((q.x-a.x)*dx+(q.y-a.y)*dy)/den).coerceIn(0.0,1.0)
                        val lateral=hypot(q.x-a.x-f*dx,q.y-a.y-f*dy)
                        val tol=when(s.kind){
                            "spot","red","speed"->40.0
                            "rail","advice","school","bend"->13.0
                            "grounds"->46.0
                            else->5.0
                        }
                        if(lateral>tol)continue
                        if(s.bearing>=0 && abs(angleDiff(atan2(dx,-dy),Math.toRadians(s.bearing.toDouble())))>1.08)continue
                        val d=metres[i-1]+(metres[i]-metres[i-1])*f
                        // Only keep the closest projected point for each encounter.
                        if(f==1.0 && i<points.lastIndex){
                            val c=points[i+1]
                            if((q.x-b.x)*(c.x-b.x)+(q.y-b.y)*(c.y-b.y)>0)continue
                        }
                        if(f==0.0 && i>1)continue
                        list.add(Note(d,s.kind,s.value))
                    }
                }
        }
        list
    }
}
fun Route.notes(index:SignIndex):RoadNotes {
    val map=sectionMap()
    val entries=ArrayList(index.match(this))
    val gates=map.isolated+map.sections.flatMap{listOf(it.start,it.end)}
    val official=entries.filter{it.kind=="red" || it.kind=="spot"}
    entries.removeAll { n-> n.kind=="speed" && (gates.any{abs(it-n.at)<115} || official.any{abs(it.at-n.at)<90}) }
    entries.addAll(map.isolated.map{Note(it,"gate")})
    var prev=0
    for(v in limits){
        if(v.speed in 1..110 && v.speed!=prev && prev in 1..110 && v.at>10)
            entries.add(Note(v.at,"limit",v.speed))
        prev=v.speed
    }
    var lastBend=-500.0
    var cueIndex=0
    for(d in 30 until length.toInt()-30 step 10) {
        if(d-lastBend<170 || (limit(d.toDouble()) ?: 0)<60)continue
        while(cueIndex<cues.size && cues[cueIndex].at<d-65)cueIndex++
        if(cueIndex<cues.size && cues[cueIndex].at<=d+65)continue
        if(abs(angleDiff(heading(d+17.0,13.0),heading(d-17.0,13.0)))>0.90) {
            entries.add(Note(d.toDouble(),"bend"));lastBend=d.toDouble()
        }
    }
    val recent=mutableMapOf<String,Double>()
    val found=entries.sortedBy{it.at}.filter { n->
        val k=n.kind+n.value
        val gap=when(n.kind){"school","grounds"->450;"bend"->160;"stop","give_way"->20;else->65}
        val keep=n.at-(recent[k] ?: -1000.0)>gap
        if(keep)recent[k]=n.at
        keep
    }
    return RoadNotes(found,map.sections)
}
