package nz.motonz

import kotlin.math.*

object Maps {
    @Volatile var atlas:Atlas?=null
    fun calculate(from:Geo,to:Geo,o:Options,via:List<Stop> = emptyList()):Route =
        if(o.offline) requireNotNull(atlas).route(from,to,o,via)
        else Routing.fetch(from,to,o,via)

    // Generate candidates locally. A failed candidate must never trigger a network request.
    fun loop(from:Geo,km:Int,bearing:Int,o:Options):Route {
        require(km in 20..300)
        val map=requireNotNull(atlas)
        val goal=km*1000.0
        val places=map.towns.filter { it.geo.distance(from) in goal*.065..goal*.48 }
        val snapped=mutableMapOf<Stop,Stop?>()
        fun anchor(angle:Int,r:Double,other:Stop?=null):Stop? {
            val theta=Math.toRadians(angle.toDouble())
            val target=Point(sin(theta)*r,-cos(theta)*r).geo(from)
            val ranked=places.asSequence().filter {
                it.geo.distance(target)<r*.82 && (other==null || it.geo.distance(other.geo)>r*.50)
            }.sortedBy { it.geo.distance(target) }.take(12)
            for(place in ranked) {
                if(place !in snapped) snapped[place]=try {
                    place.copy(geo=map.roadPoint(place.geo,o))
                } catch (_:IllegalArgumentException){null}
                snapped[place]?.let { return it }
            }
            return null
        }
        var best:Route?=null
        var score=Double.POSITIVE_INFINITY
        var radius=goal*.234
        val tried=mutableSetOf<Pair<Geo,Geo>>()
        val begin=System.nanoTime()
        val directions=if(km>=150)listOf(0,44,-44,0,17,-17,31,-31,8,-8,43,-43)
            else listOf(0,0,17,-17,31,-31,8,-8,43,-43,23,-23)
        for((i,shift) in directions.withIndex()){
            if(Thread.currentThread().isInterrupted)throw InterruptedException()
            if(i>0 && System.nanoTime()-begin>9_000_000_000L)break
            // Try one side of the requested heading if water or a dense city blocks a wide sweep.
            val coastal=abs(shift)==44
            val spread=if(coastal)35 else if(i%3==0)32 else if(i%3==1)25 else 41
            val a=anchor(bearing+shift-spread,when(shift){44->goal*.165;-44->goal*.20;else->radius}) ?: continue
            val b=anchor(bearing+shift+spread,when(shift){44->goal*.20;-44->goal*.165;else->radius},a) ?: continue
            if(!tried.add(a.geo to b.geo))continue
            val deadline=min(begin+12_000_000_000L,System.nanoTime()+2_500_000_000L)
            fun attempt(stops:List<Stop>):Route? = try {
                map.routeWithin(from,from,o.copy(offline=true),stops,deadline)
            } catch (_:IllegalStateException){null}
              catch (_:IllegalArgumentException){null}
            var route=attempt(listOf(a,b)) ?: run {
                if(!coastal)radius=max(radius*.89,goal*.155)
                null
            } ?: continue
            if(coastal && route.length<goal*.90){
                val extra=anchor(bearing+shift*3,goal*.125)
                if(extra!=null) {
                    val longer=attempt(if(shift>0)listOf(a,b,extra) else listOf(extra,a,b))
                    if(longer!=null && abs(longer.length-goal)<abs(route.length-goal) &&
                        longer.repeatedFraction()<.20)route=longer
                }
            }
            val ratio=route.length/goal
            if(!coastal)radius=(radius/ratio).coerceIn(goal*.135,goal*.29)
            if(ratio !in .76..1.24 || route.end.distance(route.origin)>3)continue
            val repeat=route.repeatedFraction()
            if(repeat>.24)continue
            val penalty=abs(ratio-1)+repeat*.65+abs(shift)*.001
            if(penalty<score){best=route;score=penalty}
            if(score<.105)break
        }
        return checkNotNull(best) { "No suitable loop in this direction" }
    }
}

// Count repeated road segments in either direction, weighted by distance.
fun Route.repeatedFraction():Double {
    val visited=HashSet<Pair<Point,Point>>()
    var repeat=0.0
    for(i in 1..points.lastIndex){
        val a=points[i-1]
        val b=points[i]
        val edge=if(a.x<b.x || (a.x==b.x && a.y<b.y))a to b else b to a
        if(!visited.add(edge))repeat+=metres[i]-metres[i-1]
    }
    return repeat/length
}
fun Atlas.roadPoint(g:Geo,o:Options):Geo {
    val candidate=g.tiles(600.0).asSequence().flatMap { cell(it).roads.asSequence() }
        .filter { it.flags and 3 != 0 && (!o.sealed || it.flags and 4==0) && it.kind !in listOf(0,5,13) }
        .flatMap { it.points.asSequence() }.minByOrNull { it.distance(g) } ?: throw IllegalArgumentException("No road")
    require(candidate.distance(g)<600)
    return candidate
}

fun Route.fuelGap(bike:Bike,remaining:Int,offset:Double=0.0):Double? {
    var reach=offset+bike.plan(length-offset,remaining).usableKm*1000.0
    for(s in stages) {
        if(s.end<=offset)continue
        if(s.end>reach)return reach
        if(s.stop.grade==bike.grade)reach=s.end+(bike.rangeKm-bike.reserveKm)*1000.0
    }
    return null
}
fun Route.stationChoices(stations:List<Station>,bike:Bike,km:Int,at:Double):List<Pair<Station,Double>> {
    val reach=fuelGap(bike,km,at) ?: return emptyList()
    val last=stages.lastOrNull { it.end<=reach && it.end>at && it.stop.grade==bike.grade }?.end ?: at
    val target=last+(reach-last)*0.85
    return stations.asSequence().filter { bike.grade in it.grades }
        .mapNotNull { station ->
            val (d,side)=nearest(station.geo,last)
            if(side>3000 || d<=last+50 || d+side>reach) null else Triple(station,d,abs(d-target)+side*4)
        }.sortedBy { it.third }.take(10).map { it.first to it.second }.toList()
}
fun Ride.insertFuel(bike:Bike,km:Int,at:Double,choice:Pair<Station,Double>):Ride {
    val (station,d)=choice
    require(bike.grade in station.grades)
    val via=route.stages.dropLast(1).filter {it.end>at+4}
    val insert=via.count {it.end<d}
    val stops=via.map { it.stop }.toMutableList()
    stops.add(insert,Stop(station.geo,station.title,bike.grade))
    val changed=Maps.calculate(route.geo(at),route.end,options,stops)
    val stop=changed.stages[insert]
    val gap=changed.fuelGap(bike,km)
    require(gap==null || gap>=stop.end)
    return Ride(title,changed,options=options)
}

// Offline planning only. Check the routed detour against the reserve after
// every change. A failed search leaves the caller's route untouched.
fun Atlas.withRefills(original:Ride,bike:Bike,km:Int,offset:Double,available:List<Station> = stations):Ride {
    require(original.options.offline && !original.route.track && km in (bike.reserveKm+1)..bike.rangeKm)
    val deadline=System.nanoTime()+18_000_000_000L
    var trip=original
    var from=offset
    val visited=mutableSetOf<Geo>()
    while(true) {
        if(Thread.currentThread().isInterrupted)throw InterruptedException()
        val r=trip.route
        val gap=r.fuelGap(bike,km,from) ?: return trip
        val via=r.stages.dropLast(1).filter{it.end>from+4}
        require(via.size<15 && System.nanoTime()<deadline)
        val eligible=available.filter{it.geo !in visited && it.geo.distance(r.geo(from))<gap-from+3500}
        val choices=r.stationChoices(eligible,bike,km,from)
        var next:Ride?=null
        for((station,at) in choices.take(5)){
            if(System.nanoTime()>=deadline)break
            val atIndex=via.count{it.end<at}
            val stops=via.map{it.stop}.toMutableList()
            stops.add(atIndex,Stop(station.geo,station.title,bike.grade))
            val rebuilt=try {
                routeWithin(r.geo(from),r.end,trip.options,stops,deadline)
            } catch(_:IllegalArgumentException){ continue } catch(_:IllegalStateException){continue}
            val stop=rebuilt.stages[atIndex]
            if(stop.stop.geo.distance(station.geo)>80 || stop.stop.grade!=bike.grade)continue
            val missing=rebuilt.fuelGap(bike,km)
            if(missing!=null && (missing<stop.end || missing<=gap-from+50))continue
            next=Ride(original.title,rebuilt,options=original.options)
            visited.add(station.geo)
            break
        }
        trip=checkNotNull(next){"No verified refill sequence found"}
        from=.0
    }
}
