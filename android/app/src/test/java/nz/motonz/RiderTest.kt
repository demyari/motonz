package nz.motonz
import java.io.File
import org.junit.Test
import org.junit.Assert.*

class RiderTest {
    private val a=Geo(-37.2,174.9)
    private val points=listOf(Point(0.0,0.0),Point(1500.0,0.0))
    private val mock=Route("",a,points.last().geo(a),points,doubleArrayOf(0.0,1500.0),
        listOf(Cue(550.0,"Turn left",15),Cue(630.0,"Turn right",10),Cue(1500.0,"Finish",4)))
    private val ride=Ride("Test",mock)
    @Test fun distinctRoads(){
        val used=UsedRoads(a)
        used.include(mock)
        assertEquals(.0,used.different(mock),.0)
        val far=Route("",Geo(-37.22,a.lon),a,points,mock.metres,mock.cues)
        assertEquals(1.0,used.different(far),.0)
    }
    @Test fun earlierAndChainedInstructions(){
        val state=Guidance(ride,110.0,mock.cues.first(),100)
        assertNull(Announcer().prompt(state.copy(speed=30)))
        val voice=Announcer()
        assertTrue(voice.prompt(state)!!.contains("440"))
        val prompt=voice.prompt(state.copy(distance=470.0))!!
        assertTrue(prompt.contains("Turn right") && prompt.contains("80"))
        assertNull(voice.prompt(state.copy(distance=510.0)))
        assertNull(state.copy(cue=mock.cues.last()).afterTurn())
    }
    @Test fun voicePreferencesLeaveVisuals(){
        val note=Note(180.0,"spot")
        mock.roadNotes=RoadNotes(listOf(note),emptyList())
        val state=Guidance(ride,10.0,mock.cues.first(),60)
        val b=Brief(mock,0.0,false)
        assertNull(Alerts{it!="cameras"}.next(state,b,0,0))
        assertTrue(Alerts().next(state,b,0,0)!!.contains("camera"))
        assertEquals(note,mock.roadNotes!!.upcoming(10.0).single())
    }
    @Test fun debriefDoesNotCountLostSamples(){
        val report=RideReport(0,89)
        report.dim(true,1000)
        for(i in listOf(0,5000,10000,45000))report.accept(NavFix(a,i.toLong(),6f,72))
        report.dim(false,11000)
        val s=report.describe(45000,86)
        assertTrue(s,s.contains("0.2 km"))
        assertTrue(s.contains("1 interruptions") && s.contains("0m 10s"))
        assertFalse(s.contains("174.9"))
    }
    @Test fun actualRideComparisons(){
        Atlas(File("src/main/assets/nz.zip")).use{atlas->
            val r=Route.parse(atlas.data("ride0")!!.bufferedReader().use{it.readText()})
            val list=mutableListOf<RideProfile>()
            atlas.compare(Ride("Hūnua",r,options=Options(true,true,true,Style.TWISTY,true))){list.add(it)}
            println("HUNUA profiles "+list.map{listOf(it.ride.options.style,it.minutes,it.bends,it.climb,it.spread,it.twistStart)})
            assertTrue(list.isNotEmpty())
            assertNotNull(list.first().high)
            assertNotNull(list.first().twistStart)
            for(item in list.drop(1)){
                assertTrue(item.spread>=8)
                assertEquals(r.stages.dropLast(1).map{it.stop.title},item.route.stages.dropLast(1).map{it.stop.title})
            }
        }
    }
    @Test fun routeRefillAndWrongGrade(){
        Atlas(File("src/main/assets/nz.zip")).use{atlas->
            val trip=atlas.glenbrookDemo()
            val initial=Ride("Refuel",trip,options=Options(false,false,true,offline=true))
            val bike=Bike("Roadster",160,10,95,initial.options)
            val fuel=Station(trip.geo(1400.0),"Test fuel",setOf(95),"")
            val change=atlas.withRefills(initial,bike,12,0.0,listOf(fuel))
            assertNull(change.route.fuelGap(bike,12))
            assertEquals(95,change.route.stages.first().stop.grade)
            assertThrows(IllegalStateException::class.java){atlas.withRefills(initial,bike,12,0.0,listOf(fuel.copy(grades=setOf(91))))}
        }
    }
}
