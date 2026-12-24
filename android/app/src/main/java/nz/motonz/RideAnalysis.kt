package nz.motonz

import kotlin.math.*

// Compare tracks in a shared local metric grid. A sample next to a cell
// boundary must not make two copies of the same road appear different.
class UsedRoads(private val origin:Geo) {
    private val marks=HashSet<Long>()
    private fun key(x:Int,y:Int)=x.toLong().shl(32) xor (y.toLong() and 0xffffffffL)
    private fun xy(g:Geo):Pair<Int,Int>{
        val p=g.relativeTo(origin)
        return floor(p.x/48).toInt() to floor(p.y/48).toInt()
    }
    fun contains(g:Geo):Boolean {
        val (x,y)=xy(g)
        return key(x,y) in marks
    }
    fun include(r:Route) {
        val step=max(32.0,r.length/18000)
        var d=0.0
        while(d<r.length){
            val (x,y)=xy(r.geo(d))
            for(i in -1..1)for(j in -1..1)marks.add(key(x+i,y+j))
            d+=step
        }
    }
    fun different(r:Route):Double{
        val n=(r.length/55).toInt().coerceIn(20,6000)
        return (0 until n).count{!contains(r.geo((it+.5)*r.length/n))}.toDouble()/n
    }
}
data class RideProfile(val ride:Ride,val heights:List<Int?>,val turns:DoubleArray,
    val climb:Int?,val twistStart:Double?,val spread:Int,val bends:Int,val minutes:Int) {
    val route get()=ride.route
    val notes get()=route.roadNotes
    val high get()=heights.filterNotNull().maxOrNull()
    fun height(at:Double)=heights[(at/route.length*heights.lastIndex).roundToInt().coerceIn(0,heights.lastIndex)]
}

fun Ride.profile(map:Atlas?,spread:Int=0):RideProfile {
    val r=route
    if(map!=null && r.roadNotes==null)r.roadNotes=r.notes(map.signIndex)
    val n=(r.length/50).roundToInt().coerceIn(70,6000)
    val heights=List(n+1){map?.elevation(r.geo(r.length*it/n))?.roundToInt()}
    val gain=if(heights.any{it==null})null else {
        var last=heights.first()!!
        var sum=0
        for(v in heights.filterNotNull())if(abs(v-last)>=6){sum+=max(0,v-last);last=v}
        sum
    }
    val delta=r.length/n
    val turns=DoubleArray(n+1)
    val width=(2000/delta).roundToInt().coerceIn(1,n)
    var cue=0
    var score=.0
    var best=.0
    var start:Double?=null
    for(i in 0..n){
        val d=i*delta
        while(cue<r.cues.size && r.cues[cue].at<d-65)cue++
        val nearTurn=cue<r.cues.size && r.cues[cue].at<=d+65
        if(!nearTurn && d>=30 && d<r.length-30){
            val change=abs(angleDiff(r.heading(d+16,16.0),r.heading(d-16,16.0)))
            turns[i]=((change-.11)/.85).coerceIn(0.0,1.0)
        }
        score+=turns[i]
        if(i>=width)score-=turns[i-width]
        if(score>best && i>=width-1 && score>.7){best=score;start=(i-width+1)*delta}
    }
    val eta=r.eta(r.length)
    return RideProfile(this,heights,turns,gain,start,spread,r.bendCount(),ceil(eta/60).toInt())
}

// Keep every real stop, including grade-specific fuel stops. The penalty
// applies only to route choice, never to reported travel time or distance.
fun Atlas.compare(original:Ride,emit:(RideProfile)->Unit){
    val r=original.route
    val base=original.profile(this)
    emit(base)
    if(r.track || !original.options.offline || r.length<800 || r.stages.isEmpty())return
    val via=r.stages.dropLast(1).map{it.stop}
    val used=UsedRoads(r.origin)
    used.include(r)
    val before=UsedRoads(r.origin).apply{include(r)}
    val deadline=System.nanoTime()+14_000_000_000L
    val candidates=if(original.options.style==Style.DIRECT)listOf(Style.TWISTY,Style.SCENIC,Style.TECHNICAL)
        else listOf(Style.DIRECT,Style.TWISTY,Style.SCENIC)
    var found=1
    for((i,mode) in candidates.withIndex()){
        if(Thread.currentThread().isInterrupted || System.nanoTime()>=deadline || found==3)break
        val opt=original.options.copy(style=mode,bends=mode.ordinal>=2)
        val route=try {
            routeWithin(r.origin,r.end,opt,via,min(deadline,System.nanoTime()+6_000_000_000L),
                if(mode==Style.DIRECT && i==0)null else used)
        }catch(_:IllegalArgumentException){continue}catch(_:IllegalStateException){continue}
        if(route.length>r.length*1.8 || route.origin.distance(r.origin)>60 || route.end.distance(r.end)>60)continue
        if(route.stages.dropLast(1).map{it.stop.grade}!=via.map{it.grade})continue
        if(route.stages.dropLast(1).zip(via).any{(a,b)->a.stop.geo.distance(b.geo)>65})continue
        if(used.different(route)<.08 || route.repeatedFraction()>max(.20,r.repeatedFraction()+.05))continue
        val ride=Ride(original.title,route,options=opt)
        emit(ride.profile(this,(before.different(route)*100).roundToInt()))
        used.include(route);found++
    }
}
