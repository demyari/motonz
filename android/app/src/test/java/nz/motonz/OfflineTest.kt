package nz.motonz

import java.io.*
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.*
import org.junit.*
import org.junit.Assert.*
import org.json.*

class OfflineTest {
    private val a=Geo(-37.2,174.90)
    private val b=Geo(-37.2,174.91)
    private val c=Geo(-37.19,174.91)
    private fun road(p:Geo,q:Geo,id:Long)=Road(2,3,60,"Road $id",id,id,id+1,listOf(p,q))
    private fun route(g:Int=95):Route {
        val legs=JSONArray().put(leg(listOf(road(a,b,1)))).put(leg(listOf(road(b,c,2))))
        return taggedTrip(JSONObject().put("status",0).put("legs",legs),listOf(Stop(b,"Fill",g)))
    }
    private val bike=Bike("Test",4,2,95,Options(false,false,true))
    @Test fun onlyCorrectGradeExtendsRange(){
        assertNull(route().fuelGap(bike,3))
        assertEquals(1000.0,route(91).fuelGap(bike,3)!!,0.01)
        assertEquals(0.0,route().fuelGap(bike,2)!!,0.01)
    }
    @Test fun unknownAndWrongGradesAreExcluded(){
        val good=Station(b,"95",setOf(95),"")
        val others=listOf(good.copy(grades=setOf(91)),good.copy(grades=emptySet()))
        assertEquals(listOf(good),route(0).stationChoices(others+good,bike,3,0.0).map{it.first})
        assertThrows(IllegalArgumentException::class.java){ Ride("Test",route()).insertFuel(bike,3,0.0,others.first() to 900.0) }
    }
    @Test fun leftAndRightTurns(){
        fun turn(dest:Geo)=Route.parseLeg("",leg(listOf(road(a,b,1),road(b,dest,2)))).cues.first().type
        assertEquals(15,turn(c))
        assertEquals(10,turn(Geo(-37.21,b.lon)))
    }
    @Test fun stopAndLimitsSurviveRoundTrip(){
        val r=Route.parse(route().source)
        assertEquals(95,r.stages.first().stop.grade)
        assertEquals(60,r.limit(10.0))
        assertTrue(r.eta(r.length)>0)
        assertTrue(r.remaining(r.length).isEmpty())
        assertEquals(0.0,r.repeatedFraction(),0.001)
    }
    @Test fun duplicatedRoadIsDetected(){
        val r=Route.parseLeg("",leg(listOf(road(a,b,1),road(b,a,2))))
        assertEquals(0.5,r.repeatedFraction(),0.001)
    }
    @Test fun gpxIsATrackWithoutInventedTurns(){
        val text=StringWriter().also {Ride("A & B",route()).writeGpx(it)}.toString()
        assertTrue(text.contains("A &amp; B"))
        val imported=importGpx(text.byteInputStream()).route
        assertTrue(imported.track)
        assertEquals(1,imported.cues.size)
        assertEquals(route().length,imported.length,1.0)
        assertThrows(IllegalArgumentException::class.java){importGpx(text.replace("</trkseg>","</trkseg><trkseg/>").byteInputStream())}
    }
    @Test fun forecastHasTimeWindow(){
        val data=JSONObject("""{"time":[0,3600],"temperature_2m":[12,18],"precipitation_probability":[34,77],"wind_gusts_10m":[21,30]}""")
        assertTrue(forecastRow(data,3500).contains("77%"))
        assertEquals("Outside forecast",forecastRow(data,7300))
    }
    @Test fun onlyActiveEventsNearRoute(){
        fun event(x:Double,end:Long,status:String)=JSONObject("""{"geometry":{"coordinates":[$x,-37.2],"type":"Point"},"properties":{"eventDescription":"Work","endDate":$end,"status":"$status"}}""")
        val events=JSONArray().put(event(174.907,8000,"Active")).put(event(174.905,1,"Active"))
            .put(event(175.9,8000,"Active")).put(event(174.901,8000,"Closed"))
        val found=route().roadEvents(JSONObject().put("features",events).toString(),0.0,500)
        assertEquals(1,found.size)
        assertEquals("Work",found.single().text)
    }
    @Test fun modelVariantsHaveDistinctGeometry(){
        val models=(1..5).map{ Motorcycle(it).mesh }
        assertTrue(models.all{it.size>1000})
        assertEquals(5,models.map {m-> m.map{it.a}}.distinct().size)
    }
    @Test fun mapInstallationAndFailedReplacement(){
        val dir=Files.createTempDirectory("maps").toFile()
        try {
            val raw=ByteArrayOutputStream()
            ZipOutputStream(raw).use { z ->
                z.putNextEntry(ZipEntry("index.json"))
                z.write("""{"version":1,"date":"test","places":[[-37200000,174900000,"Test"]],"cameras":[],"fuel":[],"rules":[]}""".toByteArray())
            }
            val bytes=raw.toByteArray()
            val hash=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it)}
            Pack.open(dir,hash){bytes.inputStream()}.use{assertEquals("Test",it.towns.single().title)}
            assertThrows(IllegalStateException::class.java){Pack.open(dir,"0".repeat(64)){bytes.inputStream()}}
            Pack.open(dir,hash){error("Should reuse installed map")}.use{assertEquals("test",it.date)}
            assertEquals(1,dir.listFiles()!!.size)
        }finally{dir.deleteRecursively()}
    }
}
