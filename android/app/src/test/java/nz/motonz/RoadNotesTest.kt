package nz.motonz

import java.io.File
import org.junit.Test
import org.junit.Assert.*
import kotlin.math.abs

class RoadNotesTest {
    private val here=Geo(-37.18,174.98)
    private fun straight(n:Double=1600.0,limits:List<Limit> = emptyList()):Route {
        val pts=listOf(Point(.0,.0),Point(n,.0))
        return Route("",here,pts.last().geo(here),pts,doubleArrayOf(.0,n),listOf(Cue(n,"Finish",4)),limits=limits)
    }
    private val r=straight()
    private val site=Corridor("Test",80,200.0,r.geo(200.0),r.geo(400.0))
    private val zones=listOf(Section(site,200.0,400.0))
    @Test fun matchBothDirectionsAndRejectWrongLength(){
        val a=r.sectionMap(listOf(site))
        assertEquals(1,a.sections.size)
        assertEquals(200.0,a.sections.single().start,.01)
        assertEquals(a.sections.single().start,r.sectionMap(listOf(site.copy(a=site.b,b=site.a))).sections.single().start,.01)
        assertTrue(r.sectionMap(listOf(site.copy(metres=400.0))).sections.isEmpty())
        val half=r.sectionMap(listOf(site.copy(b=Geo(-37.8,175.5))))
        assertTrue(half.sections.isEmpty())
        assertEquals(1,half.isolated.size)
    }
    @Test fun interpolateBothGatesAndHoldFinal(){
        val t=ZoneClock()
        assertEquals(Phase.APPROACH,t.fix(r,zones,190.0,1000)!!.phase)
        assertTrue(t.fix(r,zones,210.0,2000)!!.timed)
        assertEquals(72.0,t.fix(r,zones,300.0,6500)!!.average!!,.001)
        t.fix(r,zones,380.0,10500)
        val result=t.fix(r,zones,420.0,12500)!!
        assertEquals(Phase.EXIT,result.phase)
        assertEquals(72.0,result.average!!,.001)
        assertEquals(result,t.fix(r,zones,500.0,16000))
        assertNull(t.fix(r,zones,530.0,21000))
    }
    @Test fun stationaryTimeCounts(){
        val t=ZoneClock()
        t.fix(r,zones,180.0,0);t.fix(r,zones,220.0,2000)
        assertEquals(72.0,t.fix(r,zones,300.0,6000)!!.average!!,.01)
        assertEquals(36.0,t.fix(r,zones,300.0,11000)!!.average!!,.01)
    }
    @Test fun neverInventEntryAfterLossOrReplan(){
        val t=ZoneClock()
        assertFalse(t.fix(r,zones,230.0,2000)!!.timed)
        assertNull(t.fix(r,zones,300.0,6000)!!.average)
        t.reset()
        t.fix(r,zones,175.0,1000)
        assertTrue(t.fix(r,zones,225.0,3000)!!.timed)
        assertFalse(t.fix(r,zones,300.0,10000)!!.timed)
        assertNull(t.fix(straight(),zones,340.0,13000)!!.average)
    }
    @Test fun mappedSignsRespectDirectionAndDistance(){
        val markers=SignIndex(listOf(Sign(r.geo(200.0),"stop",0,90),Sign(r.geo(500.0),"give_way",0,270),
            Sign(Point(250.0,30.0).geo(here),"rail"),Sign(r.geo(780.0),"advice",45),Sign(r.geo(800.0),"rail")))
        val book=r.notes(markers)
        assertEquals(listOf("stop","advice","rail"),book.signs.map{it.kind})
        assertTrue(book.upcoming(0.0).isEmpty())
        assertEquals("stop",book.upcoming(100.0).single().kind)
        assertTrue(book.upcoming(700.0).first().title.contains("45"))
    }
    @Test fun cameraDuplicatesAndSigns(){
        val road=straight(limits=listOf(Limit(0.0,80),Limit(550.0,60)))
        val book=road.notes(SignIndex(listOf(Sign(r.geo(400.0),"spot"),Sign(r.geo(420.0),"speed"),
            Sign(r.geo(980.0),"school"),Sign(r.geo(1250.0),"grounds"))))
        assertEquals(1,book.markers.size)
        assertEquals(60,book.upcoming(330.0).first{it.kind=="limit"}.value)
        assertTrue(book.upcoming(900.0).any{it.kind=="school"})
    }
    @Test fun bendAwayFromJunction(){
        val route=Route("",here,Point(400.0,400.0).geo(here),listOf(Point(.0,.0),Point(400.0,.0),Point(400.0,400.0)),
            doubleArrayOf(.0,400.0,800.0),listOf(Cue(800.0,"Finish",4)),limits=listOf(Limit(.0,80)))
        assertEquals("bend",route.notes(SignIndex(emptyList())).signs.single().kind)
    }
    @Test fun navigatorClearsOnGpsLoss(){
        r.roadNotes=RoadNotes(emptyList(),zones)
        val nav=Navigator(Ride("Clock",r),0.0,false)
        for(i in 0..12)nav.update(NavFix(r.geo(i*20.0),1000L*i,4f,72),1000L*i)
        assertTrue(nav.state.zone!!.timed)
        nav.pause("GPS")
        assertNull(nav.state.zone)
        nav.update(NavFix(r.geo(250.0),13000,4f,72),13000)
        assertFalse(nav.state.zone!!.timed)
    }
    @Test fun shippedNZPackAndActualGlenbrookRoad(){
        Atlas(File("src/main/assets/nz.zip")).use{ atlas->
            val idx=atlas.signIndex
            val counts=idx.sites.groupingBy{it.kind}.eachCount()
            println("NZ signs $counts")
            for(k in listOf("stop","give_way","rail","grounds","school","speed","advice","spot","red")) assertTrue(k,(counts[k]?:0)>0)
            assertEquals(21,nzCorridors.size)
            for(z in nzCorridors){
                assertTrue(z.a.distance(z.b)>2000)
                if(z.metres>0) assertTrue(z.name,z.a.distance(z.b)<z.metres*1.02)
            }
            assertEquals("Glenbrook Rd West",atlas.glenbrookDemo().roadNotes!!.sections.single().site.name)
            val test=nzCorridors.first{it.name=="Glenbrook Rd West"}
            val road=atlas.route(test.a,test.b,Options(false,false,true,offline=true),emptyList())
            val book=road.notes(idx)
            println("Glenbrook ${road.length} ${book.sections} ${book.signs.size} advisories")
            assertTrue(road.length.toString(),abs(road.length-2711)<105)
            assertEquals(test,book.sections.single().site)
        }
    }
}
