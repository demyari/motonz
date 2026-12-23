package nz.motonz

import java.io.File
import org.json.*
import org.junit.Assert.*
import org.junit.Test

class RideIntegrationTest {
    private val a=Geo(-37.2,174.9)
    private val b=Geo(-37.2,174.92)
    private val c=Geo(-37.2,174.94)
    private fun legFrom(p:Geo,q:Geo)=leg(listOf(Road(2,3,60,"Rural road",10,11,12,listOf(p,q))))
    private fun segment(p:Geo,q:Geo)=taggedTrip(JSONObject().put("status",0).put("legs",JSONArray().put(legFrom(p,q))),emptyList())
    private val route=segment(a,b)
    private val ride=Ride("Test",route)
    private val live=Guidance(ride,0.0,route.next(0.0),68)

    @Test fun approachPreservesStopsAndSavedRide(){
        val start=Geo(-37.21,174.9)
        val planned=taggedTrip(JSONObject().put("status",0).put("legs",JSONArray().put(legFrom(a,b)).put(legFrom(b,c))),listOf(Stop(b,"Fuel",95)))
        val original=Ride("Favourite",planned)
        val nav=Navigator(original,0.0,false)
        nav.update(NavFix(start,1000,6f,0),1000)
        assertNull(nav.state.cue)
        assertTrue(nav.state.status.contains("from route start"))
        assertEquals(start,nav.approachFrom(1000))
        assertNull(nav.approachFrom(1000))
        val trip=planned.withApproach(segment(start,a))
        assertTrue(nav.approached(trip,1200))
        assertNotEquals(original.id,nav.state.ride.id)
        assertTrue(nav.acquired)
        assertEquals(95,trip.stages[1].stop.grade)
        assertEquals(3,Route.parse(trip.source).stages.size)
        assertTrue(trip.end.distance(c)<1)
    }
    @Test fun staleApproachCannotStartGuidance(){
        val nav=Navigator(ride,0.0,false)
        nav.update(NavFix(c,1000,6f,0),1000)
        assertEquals(c,nav.approachFrom(1000))
        nav.pause("Lost GPS")
        assertFalse(nav.approached(route.withApproach(segment(c,a)),9000))
        assertNull(nav.state.cue)
    }
    @Test fun resumeCanAcquireFurtherDownTheRoad(){
        val nav=Navigator(ride,220.0,false)
        nav.update(NavFix(route.geo(870.0),1000,5f,25),1000)
        assertTrue(nav.acquired)
        assertEquals(870.0,nav.state.distance,1.0)
    }
    @Test fun camerasOnBothLegsButNotAdjacentRoad(){
        val trip=taggedTrip(JSONObject().put("status",0).put("legs",JSONArray().put(legFrom(a,b)).put(legFrom(b,a))),listOf(Stop(b,"Turn")))
        val matches=trip.cameraSites(listOf(route.geo(400.0),route.geo(405.0),Geo(-37.201,174.91)))
        assertEquals(2,matches.size)
        assertEquals(400.0,matches.first(),1.0)
        assertEquals(trip.length-405.0,matches.last(),1.0)
    }
    @Test fun alertsAreForwardOnlyAndSpokenOnce(){
        val voice=Alerts()
        val b=Brief(route,0.0,false,cameras=listOf(520.0))
        assertNull(voice.next(live.copy(cue=null),b,0,0))
        assertNull(voice.next(live.copy(cue=Cue(45.0,"Turn",10)),b,0,0))
        assertTrue(voice.next(live,b,0,0)!!.contains("camera"))
        assertNull(voice.next(live,b,0,10000))
        assertNull(b.camera(530.0))
        assertNull(voice.next(live,b.copy(route=segment(a,c)),0,15000))
    }
    @Test fun warningExpiresAndNeverLeaksWhenOffline(){
        val sky=readOutlook(JSONObject("""{"time":[100,3700],"temperature_2m":[10,11],"precipitation_probability":[0,null],"wind_gusts_10m":[20,72]}"""),3620,400.0)!!
        assertTrue(sky.warning!!.contains("72"))
        assertFalse(sky.line().contains("Rain"))
        val b=Brief(route,0.0,true,weather=listOf(sky),events=listOf(Event(750.0,"Works",2000000)),weatherAt=100,eventsAt=100)
        assertNotNull(b.warning(0.0,300))
        assertNotNull(b.event(0.0,300))
        assertNull(b.event(0.0,900101))
        assertNull(b.warning(0.0,1800101))
        assertNull(b.copy(online=false).warning(0.0,300))
        assertTrue(Alerts().next(live,b.copy(events=emptyList()),300,800)!!.contains("wind"))
    }
    @Test fun dimHasDelayAndAlwaysWakes(){
        val control=GlanceControl()
        assertFalse(control.dim(0,true,live,false))
        assertFalse(control.dim(17000,true,live,false))
        assertTrue(control.dim(18000,true,live,false))
        assertFalse(control.dim(19000,true,live,true))
        assertFalse(control.dim(20000,true,live,false))
        assertTrue(control.dim(40000,true,live,false))
        assertFalse(control.dim(41000,true,live.copy(distance=route.length-600),false))
        assertFalse(control.dim(42000,true,live.copy(cue=null),false))
        assertFalse(control.dim(62000,true,live.copy(speed=0),false))
        assertFalse(control.dim(80000,false,live,false))
    }
    @Test fun connectRamaramaToFeaturedHunuaRide(){
        Atlas(File("src/main/assets/nz.zip")).use { atlas->
            val planned=Route.parse(atlas.data("ride0")!!.bufferedReader().use{it.readText()})
            val opts=Options(false,false,true,offline=true)
            val start=atlas.routePlace(atlas.lookup("Ramarama",a).first(),opts)
            val approach=atlas.route(start,planned.origin,opts,emptyList())
            val joined=planned.withApproach(approach)
            assertEquals(approach.length+planned.length,joined.length,1.0)
            assertEquals(planned.end,joined.end)
            assertTrue(joined.cues.size>planned.cues.size)
        }
    }
}
