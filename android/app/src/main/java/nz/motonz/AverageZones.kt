package nz.motonz

import kotlin.math.*

// NZ Transport Agency, Average speed camera information (October 2026).
// Detection points, not pole locations. A listing does not establish enforcement.
// Zero speed means mixed limits. Zero distance means no consistent survey distance
// was available for that pair. Never substitute a straight-line distance.
data class Corridor(val name:String,val limit:Int,val metres:Double,val a:Geo,val b:Geo)
private fun pair(name:String,limit:Int,m:Number,a:Double,b:Double,c:Double,d:Double)=
    Corridor(name,limit,m.toDouble(),Geo(a,b),Geo(c,d))

val nzCorridors=listOf(
    pair("Kaitaia–Awaroa Rd A–B",0,0,-35.129266,173.250308,-35.154492,173.230805),
    pair("Kaitaia–Awaroa Rd C–D",0,0,-35.160727,173.211722,-35.171628,173.159826),
    pair("Kahikatea Flat Rd",80,6719.75,-36.640449,174.56368,-36.643284,174.630991),
    pair("Pine Valley Rd",80,2884.07,-36.632863,174.617711,-36.625896,174.648477),
    pair("Glenbrook Rd West",80,2711,-37.174995,174.788905,-37.188850,174.766417),
    pair("Glenbrook Rd East",80,6566,-37.167035,174.809910,-37.143145,174.874993),
    pair("East Coast Rd",80,3045,-36.675320,174.686719,-36.693997,174.707689),
    pair("Whitford Rd",60,4179.11,-36.922722,174.933333,-36.944883,174.959249),
    pair("Matakana Rd",80,4889,-36.381615,174.662691,-36.367671,174.707154),
    pair("SH2 Matatā",100,12490.40,-37.835069,176.598276,-37.878361,176.727478),
    pair("SH5 Tumunui",100,18441.59,-38.180347,176.250107,-38.303780,176.368684),
    pair("SH2 Pōkeno–Mangatāwhiri",90,6783.08,-37.227051,175.025594,-37.216642,175.094803),
    pair("SH26 Hamilton–Morrinsville",100,14672,-37.672783,175.480668,-37.779990,175.396820),
    pair("SH2 Te Hauke–Pakipaki",100,12718,-39.700150,176.793465,-39.776213,176.686639),
    pair("SH1 Hunterville–Bulls",0,30865,-40.168537,175.391248,-39.954857,175.561941),
    pair("SH1 Sanson–Foxton",100,27412,-40.226727,175.418006,-40.451241,175.294572),
    pair("SH2 Upper Hutt",0,4083,-41.106998,175.098010,-41.090378,175.138224),
    pair("SH8 Tekapo–Twizel A–B",100,0,-44.000900,170.440569,-44.184029,170.309850),
    pair("SH8 Tekapo–Twizel C–D",100,0,-44.193461,170.121531,-44.238260,170.116404),
    pair("SH1 Allanton–Waihola",0,16653,-45.923585,170.254716,-46.020909,170.098582),
    pair("SH6 Kingston–Five Rivers",0,45742,-45.339624,168.722512,-45.619053,168.4616423)
)
data class Section(val site:Corridor,val start:Double,val end:Double) {
    val span get()=end-start
    val length get()=site.metres.takeIf{it>0} ?: span
    val limitText get()=if(site.limit>0)"${site.limit} km/h" else "Mixed limits"
}
data class SectionMap(val sections:List<Section>,val isolated:List<Double>)
fun Route.sectionMap(sites:List<Corridor> = nzCorridors):SectionMap {
    val hits=ArrayList<Section>()
    val isolated=ArrayList<Double>()
    for(site in sites) {
        val gates=(cameraSites(listOf(site.a)).map{it to true}+cameraSites(listOf(site.b)).map{it to false}).sortedBy{it.first}
        val used=mutableSetOf<Double>()
        for((a,b) in gates.zipWithNext()){
            val d=b.first-a.first
            if(a.second==b.second || a.first in used || d<100)continue
            val valid=if(site.metres>0)abs(d-site.metres)<=max(50.0,site.metres*.04)
                else d in site.a.distance(site.b)*.97..site.a.distance(site.b)*1.30
            if(!valid || cues.any{it.at>a.first+20 && it.at<b.first-20 && it.type in 12..13})continue
            hits.add(Section(site,a.first,b.first))
            used.add(a.first);used.add(b.first)
        }
        isolated.addAll(gates.map{it.first}.filter{it !in used})
    }
    return SectionMap(hits.sortedBy{it.start},isolated.sorted())
}

enum class Phase { APPROACH, INSIDE, EXIT }
data class ZoneReadout(val section:Section,val phase:Phase,val metres:Double,val average:Double?,val timed:Boolean)

// Monotonic fix timestamps include stopped time. Interpolate each gate crossing
// independently so a slow or irregular GPS cadence does not bias the result.
class ZoneClock {
    private var route:Route?=null
    private var previous:Double?=null
    private var stamp=-1L
    private var active:Section?=null
    private var entered:Double?=null
    private var finished:ZoneReadout?=null
    private var until=0L
    private var high=0.0
    fun reset(){
        route=null;previous=null;stamp=-1;active=null;entered=null;finished=null;until=0;high=0.0
    }
    fun fix(r:Route,zones:List<Section>,d:Double,time:Long):ZoneReadout? {
        if(route!==r || time-stamp>6000 || time<stamp || d<high-32.0)reset()
        route=r
        val old=previous
        val last=stamp
        if(old!=null && time>last && d-old>(time-last)*.064+35) {
            reset()
            return fix(r,zones,d,time)
        }
        previous=d;stamp=time;high=max(d,high)
        fun crossed(gate:Double):Double? {
            if(old==null || time<=last || old>=gate || d<gate)return null
            return last+(time-last)*(gate-old)/(d-old)
        }
        val cur=active
        if(cur!=null && d>=cur.end){
            val elapsed=(crossed(cur.end) ?: time.toDouble())-(entered ?: time.toDouble())
            val avg=if(entered!=null && elapsed>=3000)cur.length*3600/elapsed else null
            finished=ZoneReadout(cur,Phase.EXIT,0.0,avg,avg!=null)
            until=time+8000
            active=null;entered=null
        }
        if(active==null){
            val zone=zones.firstOrNull{d>=it.start && d<it.end}
            if(zone!=null) {
                active=zone;entered=crossed(zone.start)
                finished=null
            }
        }
        active?.let { z->
            val covered=(d-z.start).coerceIn(0.0,z.span)*z.length/z.span
            val ms=time-(entered ?: time.toDouble())
            val avg=if(ms>=3000 && covered>=25)covered*3600/ms else null
            return ZoneReadout(z,Phase.INSIDE,z.length-covered,avg,entered!=null)
        }
        if(time<until && finished!=null)return finished
        return zones.firstOrNull{it.start-d in 0.0..750.0}?.let{
            ZoneReadout(it,Phase.APPROACH,it.start-d,null,false)
        }
    }
}

fun Atlas.glenbrookDemo():Route {
    val trip=route(Geo(-37.174698,174.793139),Geo(-37.191716,174.760594),
        Options(false,false,true,offline=true),emptyList())
    trip.roadNotes=trip.notes(signIndex)
    check(trip.roadNotes!!.sections.isNotEmpty())
    return trip
}
